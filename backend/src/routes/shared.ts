import { Hono } from 'hono';
import { z } from 'zod';
import type { AppEnv } from '../env';
import { audit, requireAuth } from '../lib/auth';
import { uuid } from '../lib/crypto';
import { clientIp, fail, now, readJson } from '../lib/http';
import { CODE_DAYS, JOIN_TRIES, MAX_ENTRIES, MAX_SHARED, PARTY_BALANCE, PARTY_OPENING, RECV_DELTA, khataUrl } from '../lib/shared';
import { PLAY_PACKAGE, generateCode, normalizeCode } from '../lib/referral';

/*
 * Connected ledger: a customer sees what a shop has written about them, in their own app. Reading only.
 * Never sent to the customer: notes, the name the shop gave them, buying prices, other customers.
 */
export const sharedRoutes = new Hono<AppEnv>();
sharedRoutes.use('*', requireAuth);

const FROM_SHARED = `FROM ledger_shares s JOIN businesses b ON b.id = s.business_id
  JOIN parties p ON p.business_id = s.business_id AND p.id = s.party_id AND p.deleted = 0`;

/** The ledgers I can see. */
sharedRoutes.get('/', async (c) => {
  const rows = await c.env.DB
    .prepare(`SELECT s.id, b.name, b.phone, b.last_sync_at AS synced_at, ${PARTY_BALANCE} AS balance_paisa
              ${FROM_SHARED} WHERE s.user_id = ? ORDER BY s.joined_at`)
    .bind(c.get('userId')).all();
  return c.json({ ledgers: rows.results });
});

/** The customer agrees by entering the code. It works once, so the owner sees exactly who used it. */
sharedRoutes.post('/join', async (c) => {
  const body = await readJson(c, z.object({ code: z.string().max(20) }));
  const code = normalizeCode(body.code);
  if (!code) fail(422, 'invalid_code');
  const db = c.env.DB;
  const userId = c.get('userId');
  const t = now();
  const [tries, mine] = await db.batch<{ n: number }>([
    db.prepare(`SELECT COUNT(*) AS n FROM audit_logs WHERE user_id = ? AND action = 'share_join' AND created_at > ?`).bind(userId, t - 3600_000),
    db.prepare('SELECT COUNT(*) AS n FROM ledger_shares WHERE user_id = ?').bind(userId),
  ]);
  if (tries.results[0].n >= JOIN_TRIES) fail(429, 'too_many_tries');
  await audit(db, 'share_join', { userId, ip: clientIp(c) });
  if (mine.results[0].n >= MAX_SHARED) fail(409, 'too_many_shared');

  const share = await db.prepare(`SELECT s.id, b.name, b.owner_user_id ${FROM_SHARED} WHERE s.code = ? AND s.code_until > ? AND s.user_id IS NULL`)
    .bind(code, t).first<{ id: string; name: string; owner_user_id: string }>();
  if (!share) fail(404, 'code_not_found');
  if (share.owner_user_id === userId) fail(409, 'own_ledger');
  // The condition again: of two people with the same code only one gets in.
  const r = await db.prepare('UPDATE ledger_shares SET user_id = ?, joined_at = ?, code = NULL, code_until = NULL WHERE id = ? AND code = ? AND user_id IS NULL')
    .bind(userId, t, share.id, code).run();
  if (!r.meta.changes) fail(404, 'code_not_found');
  return c.json({ id: share.id, name: share.name });
});

/** Only the owner of a shop or personal book shares from it. A mess has its own way of sharing. */
async function requireOwnParty(db: D1Database, business: string, party: string, userId: string): Promise<void> {
  const row = await db.prepare(`SELECT 1 FROM parties p JOIN businesses b ON b.id = p.business_id
                                WHERE b.id = ? AND p.id = ? AND p.deleted = 0 AND b.owner_user_id = ? AND b.kind != 'mess'`)
    .bind(business, party, userId).first();
  if (!row) fail(404, 'party_not_found');
}

/** For the owner: is this customer connected, and who is it? */
sharedRoutes.get('/party/:business/:party', async (c) => {
  const { business, party } = c.req.param();
  const db = c.env.DB;
  await requireOwnParty(db, business, party, c.get('userId'));
  const s = await db.prepare(`SELECT s.id, s.code, s.code_until, s.joined_at, u.name, u.phone FROM ledger_shares s
                              LEFT JOIN users u ON u.id = s.user_id WHERE s.business_id = ? AND s.party_id = ?`)
    .bind(business, party)
    .first<{ id: string; code: string | null; code_until: number | null; joined_at: number | null; name: string | null; phone: string | null }>();
  const open = s?.code && (s.code_until ?? 0) > now() ? s.code : null;
  if (!s || (!open && !s.joined_at)) return c.json({ id: null });
  return c.json({ id: s.id, code: open, share_url: open && khataUrl(open, PLAY_PACKAGE), joined_at: s.joined_at, name: s.name, phone: s.phone });
});

/** A new code; an unused one before it stops working. */
sharedRoutes.put('/party/:business/:party', async (c) => {
  const { business, party } = c.req.param();
  const db = c.env.DB;
  await requireOwnParty(db, business, party, c.get('userId'));
  const t = now();
  for (let i = 0; i < 5; i++) {
    const code = generateCode();
    if (await db.prepare('SELECT 1 FROM ledger_shares WHERE code = ?').bind(code).first()) continue;
    const row = await db.prepare(`INSERT INTO ledger_shares (id, business_id, party_id, code, code_until, created_at) VALUES (?, ?, ?, ?, ?, ?)
                                  ON CONFLICT (business_id, party_id) DO UPDATE SET code = excluded.code, code_until = excluded.code_until
                                  WHERE ledger_shares.user_id IS NULL RETURNING id`)
      .bind(uuid(), business, party, code, t + CODE_DAYS * 24 * 3600_000, t).first<{ id: string }>();
    if (!row) fail(409, 'already_shared');
    return c.json({ id: row.id, code, share_url: khataUrl(code, PLAY_PACKAGE) });
  }
  fail(500, 'server_error');
});

/** My account in that book: the newest entries and the balance of all of them. A cancelled entry is one marked line, without its reversal. */
sharedRoutes.get('/:id', async (c) => {
  const db = c.env.DB;
  const args = [c.req.param('id'), c.get('userId')];
  const [head, entries] = await db.batch([
    db.prepare(`SELECT s.id, b.name, b.phone, b.last_sync_at AS synced_at, ${PARTY_BALANCE} AS balance_paisa, ${PARTY_OPENING} AS opening_paisa ${FROM_SHARED} WHERE s.id = ? AND s.user_id = ?`).bind(...args),
    db.prepare(`SELECT t.id, t.type, pr.name AS product, pr.unit, t.qty_milli, t.total_paisa, t.paid_paisa, ${RECV_DELTA} AS delta_paisa, t.occurred_at,
                  EXISTS (SELECT 1 FROM transactions r WHERE r.business_id = t.business_id AND r.reversal_of = t.id) AS cancelled
                ${FROM_SHARED} JOIN transactions t ON t.business_id = s.business_id AND t.party_id = s.party_id
                LEFT JOIN products pr ON pr.business_id = t.business_id AND pr.id = t.product_id
                WHERE s.id = ? AND s.user_id = ? AND t.reversal_of IS NULL ORDER BY t.occurred_at DESC, t.created_at DESC LIMIT ${MAX_ENTRIES}`).bind(...args),
  ]);
  if (!head.results[0]) fail(404, 'share_not_found');
  return c.json({ ...(head.results[0] as object), entries: (entries.results as { cancelled: number }[]).map((e) => ({ ...e, cancelled: !!e.cancelled })) });
});

/** Either side ends it, at any time. */
sharedRoutes.delete('/:id', async (c) => {
  await c.env.DB
    .prepare(`DELETE FROM ledger_shares WHERE id = ?1 AND (user_id = ?2 OR business_id IN (SELECT id FROM businesses WHERE owner_user_id = ?2))`)
    .bind(c.req.param('id'), c.get('userId')).run();
  return c.json({ ok: true });
});
