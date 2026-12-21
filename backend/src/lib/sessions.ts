import { safeEqual } from './crypto';

/** How long a phone may keep retrying with its previous refresh token after the server's answer was lost. */
export const REFRESH_RETRY_MS = 7 * 24 * 3600 * 1000;

export interface RefreshState {
  refresh_hash: string;
  prev_refresh_hash: string | null;
  rotated_at: number | null;
}

/**
 * current — the newest token.
 * retry   — the token before it, and nobody has used the new tokens yet: the phone never received them.
 * reused  — an old token after the new ones were used: probably stolen, the session must end.
 */
export function classifyRefresh(hash: string, s: RefreshState, now: number): 'current' | 'retry' | 'reused' {
  if (safeEqual(hash, s.refresh_hash)) return 'current';
  if (s.prev_refresh_hash && safeEqual(hash, s.prev_refresh_hash) && now - (s.rotated_at ?? 0) <= REFRESH_RETRY_MS) return 'retry';
  return 'reused';
}

/** true when an access token was issued by the latest rotation, i.e. the phone did receive the new tokens. */
export function provesDelivery(iatSeconds: number, s: Pick<RefreshState, 'prev_refresh_hash' | 'rotated_at'>): boolean {
  return s.prev_refresh_hash != null && s.rotated_at != null && iatSeconds >= Math.floor(s.rotated_at / 1000);
}
