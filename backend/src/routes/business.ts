import { Hono } from 'hono';
import type { AppEnv } from '../env';
import { audit, requireAuth, requireMember } from '../lib/auth';
import { uuid } from '../lib/crypto';
import { clientIp, fail, now, readJson } from '../lib/http';
import { businessSchema, type BusinessInput } from '../lib/validate';
import { deleteBusinesses } from '../lib/delete-business';

export const businessRoutes = new Hono<AppEnv>();
businessRoutes.use('*', requireAuth);

/** Books one account can own (shop, personal …). */
export const MAX_BOOKS = 10;

type BizRow = {
  id: string; name: string; owner_name: string; phone: string; address: string;
  business_type: string; opening_cash_paisa: number;
  kind: string; config: string | null; updated_at: number;
};

export const BIZ_COLUMNS = 'id, name, owner_name, phone, address, business_type, opening_cash_paisa, kind, config, updated_at';

businessRoutes.get('/', async (c) => {
  const rows = await c.env.DB
    .prepare(`SELECT b.${BIZ_COLUMNS.split(', ').join(', b.')}, m.role, m.party_id FROM businesses b
              JOIN business_members m ON m.business_id = b.id WHERE m.user_id = ? ORDER BY (m.role = 'owner') DESC, (b.kind = 'mess'), b.created_at`)
    .bind(c.get('userId'))
    .all<BizRow & { role: string; party_id: string | null }>();
  return c.json({ businesses: rows.results });
});

/**
 * Called right after login. If the account already has a business, return it (the phone then merges
 * its offline data into that business). Otherwise create one using the phone's local business id.
 * Nothing is ever merged into a mess: other people share it.
 */
businessRoutes.post('/link', async (c) => {
  const input = await readJson(c, businessSchema);
  const userId = c.get('userId');
  const db = c.env.DB;

  const existing = await db
    .prepare(`SELECT b.${BIZ_COLUMNS.split(', ').join(', b.')} FROM businesses b
              WHERE b.owner_user_id = ?1 AND ((b.kind != 'mess' AND ?2 != 'mess') OR b.id = ?3) ORDER BY b.created_at LIMIT 1`)
    .bind(userId, input.kind ?? 'shop', input.id)
    .first<BizRow>();
  if (existing) return c.json(existing);

  return c.json(await createBusiness(db, userId, input, clientIp(c)), 201);
});

async function createBusiness(db: D1Database, userId: string, input: BusinessInput, ip: string): Promise<BizRow | null> {
  const t = now();
  // Never trust a client-chosen id that already exists (could belong to another account).
  const taken = await db.prepare('SELECT 1 FROM businesses WHERE id = ?').bind(input.id).first();
  const id = taken ? uuid() : input.id;
  await db.batch([
    db.prepare(`INSERT INTO businesses (id, owner_user_id, name, owner_name, phone, address, business_type, opening_cash_paisa, kind, config, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, userId, input.name, input.owner_name, input.phone, input.address, input.business_type, input.opening_cash_paisa,
        input.kind ?? 'shop', input.config, t, input.updated_at || t),
    db.prepare(`INSERT INTO business_members (business_id, user_id, role, party_id, created_at) VALUES (?, ?, 'owner', ?, ?)`)
      .bind(id, userId, input.kind === 'mess' ? input.owner_party : null, t),
  ]);
  await audit(db, 'business_created', { businessId: id, userId, ip });
  return db.prepare(`SELECT ${BIZ_COLUMNS} FROM businesses WHERE id = ?`).bind(id).first<BizRow>();
}

/** One more book for the account (`/link` only ever gives the first one). Sending the same id again returns the same book. */
businessRoutes.post('/', async (c) => {
  const input = await readJson(c, businessSchema);
  const userId = c.get('userId');
  const db = c.env.DB;
  const own = await db.prepare(`SELECT ${BIZ_COLUMNS} FROM businesses WHERE owner_user_id = ?`).bind(userId).all<BizRow>();
  const same = own.results.find((b) => b.id === input.id);
  if (same) return c.json(same);
  if (own.results.length >= MAX_BOOKS) fail(409, 'too_many_books', `An account can have ${MAX_BOOKS} books`);
  return c.json(await createBusiness(db, userId, input, clientIp(c)), 201);
});

/** Deletes one book with everything in it. The last book goes only with the account (DELETE /v1/account). */
businessRoutes.delete('/:id', async (c) => {
  const businessId = c.req.param('id');
  const userId = c.get('userId');
  const db = c.env.DB;
  await requireMember(db, businessId, userId, ['owner']);
  const own = await db.prepare('SELECT COUNT(*) AS n FROM businesses WHERE owner_user_id = ?').bind(userId).first<{ n: number }>();
  if ((own?.n ?? 0) <= 1) fail(409, 'last_book', 'Delete the account instead');
  await deleteBusinesses(c.env, [businessId], [], c.executionCtx);
  await audit(db, 'business_deleted', { userId, ip: clientIp(c) });
  return c.json({ ok: true });
});

businessRoutes.put('/:id', async (c) => {
  const businessId = c.req.param('id');
  await requireMember(c.env.DB, businessId, c.get('userId'), ['owner', 'manager']);
  const input = await readJson(c, businessSchema);
  if (input.id !== businessId) fail(422, 'invalid_input', 'id mismatch');
  // Last-write-wins on updated_at for the profile.
  await c.env.DB
    .prepare(`UPDATE businesses SET name = ?, owner_name = ?, phone = ?, address = ?, business_type = ?,
              opening_cash_paisa = ?, kind = COALESCE(?, kind), config = COALESCE(?, config), updated_at = ? WHERE id = ? AND updated_at < ?`)
    .bind(input.name, input.owner_name, input.phone, input.address, input.business_type,
      input.opening_cash_paisa, input.kind, input.config, input.updated_at, businessId, input.updated_at)
    .run();
  const row = await c.env.DB.prepare(`SELECT ${BIZ_COLUMNS} FROM businesses WHERE id = ?`).bind(businessId).first<BizRow>();
  return c.json(row);
});
