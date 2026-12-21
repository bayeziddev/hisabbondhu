-- 0005 — several products sold (or bought) together share one memo_id. NULL = a single entry.
-- Each product stays its own ledger row, so balances, stock and older app versions are unaffected. Additive only.
ALTER TABLE transactions ADD COLUMN memo_id TEXT;
