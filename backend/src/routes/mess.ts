import { Hono } from 'hono';
import { z } from 'zod';
import type { AppEnv } from '../env';
import { audit, requireAuth } from '../lib/auth';
import { uuid } from '../lib/crypto';
import { clientIp, fail, now, readJson } from '../lib/http';
import {
  JOIN_TRIES, MAX_MEMBERS, cutoffHour, dhakaDay, firstOpenDay, joinUrl, markLeft, nextSeq, normalizeCode, requireMess,
} from '../lib/mess';
import { PLAY_PACKAGE, generateCode } from '../lib/referral';
import { mealFields, proposalSchema } from '../lib/validate';

/*
 * What a shared mess needs besides the normal sync: the code, join requests, roles, and the few things a member may
 * write. The manager writes everything else offline through /v1/businesses/:id/sync/push.
 */
export const messRoutes = new Hono<AppEnv>();
messRoutes.use('*', requireAuth);

const OWNER = ['owner'];

/** Ask to join. Nothing of the mess is shown before the manager agrees, only its name. */
messRoutes.post('/join', async (c) => {
  const body = await readJson(c, z.object({ code: z.string().max(20) }));
  const code = normalizeCode(body.code);
  if (!code) fail(422, 'invalid_code');
  const db = c.env.DB;
  const userId = c.get('userId');
  const t = now();
  const tries = await db.prepare(`SELECT COUNT(*) AS n FROM audit_logs WHERE user_id = ? AND action = 'mess_join' AND created_at > ?`)
    .bind(userId, t - 3600_000).first<{ n: number }>();
  if ((tries?.n ?? 0) >= JOIN_TRIES) fail(429, 'too_many_tries');
  await audit(db, 'mess_join', { userId, ip: clientIp(c) });

  const mess = await db.prepare(`SELECT b.id, b.name FROM mess_codes k JOIN businesses b ON b.id = k.business_id WHERE k.code = ? AND k.open = 1`)
    .bind(code).first<{ id: string; name: string }>();
  if (!mess) fail(404, 'code_not_found');
  if (await db.prepare('SELECT 1 FROM business_members WHERE business_id = ? AND user_id = ?').bind(mess.id, userId).first()) {
    fail(409, 'already_member');
  }
  await db.prepare(`INSERT INTO mess_requests (id, business_id, user_id, created_at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING`)
    .bind(uuid(), mess.id, userId, t).run();
  return c.json({ name: mess.name });
});

/** My requests the manager has not answered yet. */
messRoutes.get('/requests', async (c) => {
  const rows = await c.env.DB
    .prepare(`SELECT r.id, b.name, r.created_at FROM mess_requests r JOIN businesses b ON b.id = r.business_id WHERE r.user_id = ? ORDER BY r.created_at`)
    .bind(c.get('userId')).all();
  return c.json({ requests: rows.results });
});

/** Taken back by whoever asked, or refused by the manager. */
messRoutes.delete('/requests/:id', async (c) => {
  await c.env.DB
    .prepare(`DELETE FROM mess_requests WHERE id = ?1 AND (user_id = ?2 OR business_id IN (SELECT id FROM businesses WHERE owner_user_id = ?2))`)
    .bind(c.req.param('id'), c.get('userId')).run();
  return c.json({ ok: true });
});

messRoutes.post('/requests/:id/approve', async (c) => {
  // party_id: the member the manager had already listed; without it a new member is made.
  const { party_id } = await readJson(c, z.object({ party_id: z.string().max(64).nullish() }));
  const db = c.env.DB;
  const req = await db.prepare(`SELECT r.business_id, r.user_id, u.name, u.phone FROM mess_requests r JOIN users u ON u.id = r.user_id WHERE r.id = ?`)
    .bind(c.req.param('id')).first<{ business_id: string; user_id: string; name: string | null; phone: string | null }>();
  if (!req) fail(404, 'request_not_found');
  const mess = req.business_id;
  await requireMess(db, mess, c.get('userId'), OWNER);
  const count = await db.prepare('SELECT COUNT(*) AS n FROM business_members WHERE business_id = ?').bind(mess).first<{ n: number }>();
  if ((count?.n ?? 0) >= MAX_MEMBERS) fail(409, 'mess_full');

  const t = now();
  const party = party_id ?? uuid();
  const stmts: D1PreparedStatement[] = [];
  if (party_id) {
    const known = await db.prepare('SELECT 1 FROM parties WHERE business_id = ? AND id = ? AND deleted = 0').bind(mess, party_id).first();
    if (!known) fail(404, 'member_not_found');
    if (await db.prepare('SELECT 1 FROM business_members WHERE business_id = ? AND party_id = ?').bind(mess, party_id).first()) {
      fail(409, 'member_taken');
    }
  } else {
    stmts.push(db.prepare(`INSERT INTO parties (business_id, id, type, name, phone, opening_balance_paisa, extra, created_at, updated_at, deleted, device_id, server_seq)
                           VALUES (?1, ?2, 'CUSTOMER', ?3, ?4, 0, json_object('joined', ?5), ?6, ?6, 0, 'server', ${nextSeq('parties')})`)
      .bind(mess, party, req.name || '—', req.phone, dhakaDay(t), t));
  }
  stmts.push(
    db.prepare(`INSERT INTO business_members (business_id, user_id, role, party_id, created_at) VALUES (?, ?, 'viewer', ?, ?) ON CONFLICT DO NOTHING`)
      .bind(mess, req.user_id, party, t),
    db.prepare('DELETE FROM mess_requests WHERE id = ?').bind(c.req.param('id')),
  );
  await db.batch(stmts);
  await audit(db, 'mess_member_approved', { businessId: mess, userId: c.get('userId') });
  return c.json({ party_id: party });
});

/** Everything that is not in the synced book: the code, who has the app, and what waits for the manager. */
messRoutes.get('/:id', async (c) => {
  const id = c.req.param('id');
  const db = c.env.DB;
  const me = await requireMess(db, id, c.get('userId'));
  const manager = me.role === 'owner';
  const [code, members, requests, proposals] = await db.batch([
    db.prepare('SELECT code, open FROM mess_codes WHERE business_id = ?').bind(id),
    db.prepare('SELECT party_id, role FROM business_members WHERE business_id = ? ORDER BY created_at').bind(id),
    db.prepare(`SELECT r.id, u.name, u.phone, r.created_at FROM mess_requests r JOIN users u ON u.id = r.user_id
                WHERE r.business_id = ? AND ? ORDER BY r.created_at`).bind(id, manager ? 1 : 0),
    db.prepare(`SELECT id, party_id, kind, total_paisa, method, note, occurred_at, created_at FROM mess_proposals
                WHERE business_id = ?1 AND (?2 OR party_id = ?3) ORDER BY created_at`).bind(id, manager ? 1 : 0, me.party_id),
  ]);
  const k = code.results[0] as { code: string; open: number } | undefined;
  return c.json({
    role: me.role,
    party_id: me.party_id,
    code: manager && k?.open ? k.code : null,
    share_url: manager && k?.open ? joinUrl(k.code, PLAY_PACKAGE) : null,
    members: members.results,
    requests: requests.results,
    proposals: proposals.results,
  });
});

/** A new code (the old one stops working), or none. */
messRoutes.put('/:id/code', async (c) => {
  const id = c.req.param('id');
  const { open } = await readJson(c, z.object({ open: z.boolean() }));
  const db = c.env.DB;
  await requireMess(db, id, c.get('userId'), OWNER);
  if (!open) {
    await db.prepare('UPDATE mess_codes SET open = 0 WHERE business_id = ?').bind(id).run();
    return c.json({ code: null, share_url: null });
  }
  for (let i = 0; i < 5; i++) {
    const code = generateCode();
    const r = await db.prepare(`INSERT INTO mess_codes (business_id, code, open, created_at)
                                SELECT ?1, ?2, 1, ?3 WHERE NOT EXISTS (SELECT 1 FROM mess_codes WHERE code = ?2)
                                ON CONFLICT (business_id) DO UPDATE SET code = excluded.code, open = 1, created_at = excluded.created_at`)
      .bind(id, code, now()).run();
    if (r.meta.changes) return c.json({ code, share_url: joinUrl(code, PLAY_PACKAGE) });
  }
  fail(500, 'server_error');
});

/** What a member decides for themselves. */
messRoutes.put('/:id/me', async (c) => {
  const id = c.req.param('id');
  const { phone_private } = await readJson(c, z.object({ phone_private: z.boolean() }));
  const db = c.env.DB;
  const me = await requireMess(db, id, c.get('userId'));
  // The new updated_at makes every phone fetch the member again, so a number that is hidden now disappears there too.
  await db.prepare(`UPDATE parties SET extra = json_set(COALESCE(extra, '{}'), '$.phonePrivate', json(?3)),
                      updated_at = MAX(updated_at + 1, ?4), server_seq = ${nextSeq('parties')} WHERE business_id = ?1 AND id = ?2`)
    .bind(id, me.party_id, phone_private ? 'true' : 'false', now()).run();
  return c.json({ ok: true });
});

/** Assistant (cashier), member (viewer) — or the new manager (owner), who then has the whole book. */
messRoutes.put('/:id/members/:party', async (c) => {
  const id = c.req.param('id');
  const { role } = await readJson(c, z.object({ role: z.enum(['owner', 'cashier', 'viewer']) }));
  const db = c.env.DB;
  const userId = c.get('userId');
  await requireMess(db, id, userId, OWNER);
  const target = await db.prepare(`SELECT m.user_id, u.name, u.phone FROM business_members m JOIN users u ON u.id = m.user_id
                                   WHERE m.business_id = ? AND m.party_id = ?`)
    .bind(id, c.req.param('party')).first<{ user_id: string; name: string | null; phone: string | null }>();
  if (!target) fail(404, 'member_not_found');
  if (target.user_id === userId) fail(422, 'invalid_input', 'The manager cannot change their own role');
  const setRole = (user: string, r: string) =>
    db.prepare('UPDATE business_members SET role = ? WHERE business_id = ? AND user_id = ?').bind(r, id, user);
  if (role !== 'owner') {
    await setRole(target.user_id, role).run();
  } else {
    const t = now();
    await db.batch([
      setRole(userId, 'viewer'),
      setRole(target.user_id, 'owner'),
      db.prepare('UPDATE businesses SET owner_user_id = ?, owner_name = ?, phone = ?, updated_at = MAX(updated_at + 1, ?) WHERE id = ?')
        .bind(target.user_id, target.name ?? '', target.phone ?? '', t, id),
    ]);
    await audit(db, 'mess_manager_changed', { businessId: id, userId });
  }
  return c.json({ ok: true });
});

/** The manager removes a member, or a member leaves. Access ends at once; meals and money so far stay in the book. */
messRoutes.delete('/:id/members/:party', async (c) => {
  const id = c.req.param('id');
  const party = c.req.param('party');
  const db = c.env.DB;
  const userId = c.get('userId');
  const me = await requireMess(db, id, userId);
  if (me.role !== 'owner' && me.party_id !== party) fail(403, 'forbidden');
  if (me.role === 'owner' && me.party_id === party) fail(409, 'manager_must_transfer');
  const account = await db.prepare('SELECT user_id FROM business_members WHERE business_id = ? AND party_id = ?')
    .bind(id, party).first<{ user_id: string }>();
  await db.batch([
    markLeft(db, id, party, account?.user_id ?? null),
    db.prepare('DELETE FROM business_members WHERE business_id = ? AND party_id = ?').bind(id, party),
    db.prepare('DELETE FROM mess_proposals WHERE business_id = ? AND party_id = ?').bind(id, party),
  ]);
  await audit(db, 'mess_member_left', { businessId: id, userId });
  return c.json({ ok: true });
});

/** A member switches their own meals, up to the hour the manager has set for the day before. */
messRoutes.post('/:id/meals', async (c) => {
  const id = c.req.param('id');
  const body = await readJson(c, z.object({
    device_id: z.string().min(8).max(64),
    meals: z.array(z.object(mealFields)).min(1).max(62),
  }));
  const db = c.env.DB;
  const me = await requireMess(db, id, c.get('userId'));
  if (!me.party_id) fail(404, 'member_not_found');
  const t = now();
  const first = firstOpenDay(t, cutoffHour(me.config));
  if (body.meals.some((m) => m.day < first)) fail(422, 'too_late');
  await db.prepare(`INSERT INTO meals (business_id, party_id, day, slots, guests, author, updated_at, device_id, server_seq)
                    SELECT ?1, ?2, j.value->>'day', j.value->>'slots', j.value->>'guests', ?2, ?4, ?5, ${nextSeq('meals')} + j.key
                    FROM json_each(?3) AS j WHERE true
                    ON CONFLICT (business_id, party_id, day) DO UPDATE SET slots = excluded.slots, guests = excluded.guests,
                      author = excluded.author, updated_at = MAX(excluded.updated_at, meals.updated_at + 1),
                      device_id = excluded.device_id, server_seq = excluded.server_seq`)
    .bind(id, me.party_id, JSON.stringify(body.meals), t, body.device_id).run();
  return c.json({ ok: true });
});

/** A member's own deposit or bazar. It counts once the manager has agreed. */
messRoutes.post('/:id/proposals', async (c) => {
  const id = c.req.param('id');
  const p = await readJson(c, proposalSchema);
  const db = c.env.DB;
  const me = await requireMess(db, id, c.get('userId'));
  if (!me.party_id) fail(404, 'member_not_found');
  const waiting = await db.prepare('SELECT COUNT(*) AS n FROM mess_proposals WHERE business_id = ? AND party_id = ?')
    .bind(id, me.party_id).first<{ n: number }>();
  if ((waiting?.n ?? 0) >= 30) fail(429, 'too_many_proposals');
  await db.prepare(`INSERT INTO mess_proposals (id, business_id, party_id, kind, total_paisa, method, note, occurred_at, created_at, device_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING`)
    .bind(p.id, id, me.party_id, p.kind, p.total_paisa, p.method, p.note, p.occurred_at, now(), p.device_id).run();
  return c.json({ ok: true }, 201);
});

/** Agreed: it becomes a normal ledger entry with the same id, so agreeing twice writes it once. */
messRoutes.post('/:id/proposals/:pid/approve', async (c) => {
  const id = c.req.param('id');
  const pid = c.req.param('pid');
  const db = c.env.DB;
  await requireMess(db, id, c.get('userId'), OWNER);
  await db.batch([
    db.prepare(`INSERT INTO transactions (business_id, id, type, party_id, total_paisa, paid_paisa, method, category, member, split, note,
                  occurred_at, created_at, device_id, author, received_at, server_seq)
                SELECT business_id, id, CASE kind WHEN 'deposit' THEN 'PAYMENT_IN' ELSE 'EXPENSE' END,
                  CASE kind WHEN 'deposit' THEN party_id END, total_paisa, total_paisa, method,
                  CASE kind WHEN 'bazar' THEN 'bazar' END, CASE kind WHEN 'bazar' THEN party_id END, CASE kind WHEN 'bazar' THEN 'meal' END,
                  note, occurred_at, created_at, device_id, party_id, ?3, ${nextSeq('transactions')}
                FROM mess_proposals WHERE business_id = ?1 AND id = ?2
                ON CONFLICT (business_id, id) DO NOTHING`).bind(id, pid, now()),
    db.prepare('DELETE FROM mess_proposals WHERE business_id = ? AND id = ?').bind(id, pid),
  ]);
  return c.json({ ok: true });
});

/** Refused by the manager, or taken back by the member. */
messRoutes.delete('/:id/proposals/:pid', async (c) => {
  const id = c.req.param('id');
  const db = c.env.DB;
  const me = await requireMess(db, id, c.get('userId'));
  await db.prepare('DELETE FROM mess_proposals WHERE business_id = ?1 AND id = ?2 AND (?3 OR party_id = ?4)')
    .bind(id, c.req.param('pid'), me.role === 'owner' ? 1 : 0, me.party_id).run();
  return c.json({ ok: true });
});

/** Abuse in a shared book (Play's rule for content of other users). Goes to the support inbox. */
messRoutes.post('/:id/report', async (c) => {
  const id = c.req.param('id');
  const { message } = await readJson(c, z.object({ message: z.string().trim().min(5).max(2000) }));
  const db = c.env.DB;
  const userId = c.get('userId');
  const mess = await requireMess(db, id, userId);
  const t = now();
  const recent = await db.prepare(`SELECT COUNT(*) AS n FROM audit_logs WHERE user_id = ? AND action = 'mess_report' AND created_at > ?`)
    .bind(userId, t - 24 * 3600_000).first<{ n: number }>();
  if ((recent?.n ?? 0) >= 5) fail(429, 'too_many_tries');
  const user = await db.prepare('SELECT name, phone, email FROM users WHERE id = ?').bind(userId)
    .first<{ name: string | null; phone: string | null; email: string }>();
  await db.prepare(`INSERT INTO support_messages (id, name, phone, email, subject, message, source, ip, created_at) VALUES (?, ?, ?, ?, ?, ?, 'mess_report', ?, ?)`)
    .bind(uuid(), user?.name ?? '', user?.phone ?? null, user?.email ?? null, `Mess report: ${mess.name.slice(0, 80)} (${id})`, message, clientIp(c), t).run();
  await audit(db, 'mess_report', { businessId: id, userId });
  return c.json({ ok: true });
});
