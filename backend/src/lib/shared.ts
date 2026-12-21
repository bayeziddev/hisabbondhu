/** Codes tried per account and hour, right or wrong: nobody finds a ledger by guessing. */
export const JOIN_TRIES = 10;
export const CODE_DAYS = 7;
/** Ledgers one account can look at. */
export const MAX_SHARED = 50;
/** Newest entries sent; the balance always counts all of them. */
export const MAX_ENTRIES = 500;

/** What an entry `t` adds to what the party owes the book. Same rule as RECV_DELTA in the app's LedgerDao. */
export const RECV_DELTA = `(CASE t.type
  WHEN 'SALE' THEN t.total_paisa - t.paid_paisa
  WHEN 'PAYMENT_IN' THEN -t.paid_paisa
  WHEN 'PAYMENT_OUT' THEN t.paid_paisa
  WHEN 'SALE_RETURN' THEN t.paid_paisa - t.total_paisa
  WHEN 'PURCHASE' THEN t.paid_paisa - t.total_paisa
  WHEN 'PURCHASE_RETURN' THEN t.total_paisa - t.paid_paisa
  ELSE 0 END)`;

/** What the party `p` owes the book; below zero the book owes them. */
export const PARTY_OPENING = `(CASE WHEN p.type = 'CUSTOMER' THEN p.opening_balance_paisa ELSE -p.opening_balance_paisa END)`;
export const PARTY_BALANCE = `(${PARTY_OPENING}
  + COALESCE((SELECT SUM(${RECV_DELTA}) FROM transactions t WHERE t.business_id = p.business_id AND t.party_id = p.id), 0))`;

export const khataUrl = (code: string, pkg: string) =>
  `https://play.google.com/store/apps/details?id=${pkg}&referrer=${encodeURIComponent(`khata=${code}`)}`;
