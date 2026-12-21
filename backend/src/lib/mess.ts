import { fail, now } from './http';
import { normalizeCode } from './referral';

export const MAX_MEMBERS = 50;
/** Wrong or right, this many codes per account and hour: nobody can find a mess by guessing. */
export const JOIN_TRIES = 10;
/** Shown instead of the name of a member whose account is deleted. */
export const FORMER_MEMBER = 'প্রাক্তন সদস্য';

const DAY = 24 * 3600_000;
const DHAKA = 6 * 3600_000;

/** Days since 1970 on a clock in Bangladesh. */
export const dhakaDay = (at: number) => Math.floor((at + DHAKA) / DAY);

/** Hour of the evening before (0–24) until which members change their own meals. */
export function cutoffHour(config: string | null): number {
  try {
    const h = (JSON.parse(config ?? '{}') as { mess?: { cutoff?: unknown } }).mess?.cutoff;
    return typeof h === 'number' && h >= 0 && h <= 24 ? h : 22;
  } catch {
    return 22;
  }
}

/** The first day a member can still change. */
export function firstOpenDay(at: number, cutoff: number): number {
  const hour = ((at + DHAKA) % DAY) / 3600_000;
  return dhakaDay(at) + (hour < cutoff ? 1 : 2);
}

export const joinUrl = (code: string, pkg: string) =>
  `https://play.google.com/store/apps/details?id=${pkg}&referrer=${encodeURIComponent(`mess=${code}`)}`;

export { normalizeCode };

export type Membership = { role: string; party_id: string | null };

/** The caller's place in a mess. Anything else — another kind of book, not a member — looks like it does not exist. */
export async function requireMess(db: D1Database, businessId: string, userId: string, roles?: string[]): Promise<Membership & { config: string | null; name: string }> {
  const row = await db
    .prepare(`SELECT m.role, m.party_id, b.config, b.name FROM business_members m JOIN businesses b ON b.id = m.business_id
              WHERE m.business_id = ? AND m.user_id = ? AND b.kind = 'mess'`)
    .bind(businessId, userId)
    .first<Membership & { config: string | null; name: string }>();
  if (!row) fail(404, 'business_not_found');
  if (roles && !roles.includes(row.role)) fail(403, 'forbidden');
  return row;
}

/** Next place in the pull order of a table; for use inside a write, next to `business_id`. */
export const nextSeq = (table: 'parties' | 'transactions' | 'meals') =>
  `(SELECT COALESCE(MAX(s.server_seq), 0) + 1 FROM ${table} s WHERE s.business_id = ?1)`;

/** The member is no longer in the mess: the days stop counting, the past stays. */
export function markLeft(db: D1Database, businessId: string, partyId: string, userId: string | null): D1PreparedStatement {
  const t = now();
  return db.prepare(`UPDATE parties SET extra = json_set(COALESCE(extra, '{}'), '$.left', COALESCE(json_extract(extra, '$.left'), ?3)),
                       user_id = COALESCE(?4, user_id), updated_at = MAX(updated_at + 1, ?5), server_seq = ${nextSeq('parties')}
                     WHERE business_id = ?1 AND id = ?2`)
    .bind(businessId, partyId, dhakaDay(t), userId, t);
}

/** An account is being deleted: in the messes it was in, its numbers stay but nobody can tell whose they were. */
export function forgetMember(db: D1Database, userId: string): D1PreparedStatement {
  const t = now();
  return db.prepare(`UPDATE parties SET name = ?2, phone = NULL, address = NULL, note = NULL, user_id = NULL,
                       extra = json_object('left', COALESCE(json_extract(extra, '$.left'), ?3), 'joined', json_extract(extra, '$.joined'),
                                           'rent', COALESCE(json_extract(extra, '$.rent'), 0)),
                       updated_at = MAX(updated_at + 1, ?4),
                       server_seq = (SELECT MAX(s.server_seq) + 1 FROM parties s WHERE s.business_id = parties.business_id)
                     WHERE user_id = ?1
                        OR (business_id, id) IN (SELECT business_id, party_id FROM business_members WHERE user_id = ?1 AND party_id IS NOT NULL)`)
    .bind(userId, FORMER_MEMBER, dhakaDay(t), t);
}
