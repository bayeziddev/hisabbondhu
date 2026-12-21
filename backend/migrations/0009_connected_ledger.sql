-- 0009 — connected ledger: the owner of a book lets one customer (party) see their own account in their own app.
-- Additive only. Both sides agree: the owner makes a code for one party, the other person enters it. Reading only.
CREATE TABLE ledger_shares (
  id          TEXT PRIMARY KEY,
  business_id TEXT NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
  party_id    TEXT NOT NULL,
  code        TEXT UNIQUE,               -- works once; NULL after it is used
  code_until  INTEGER,
  user_id     TEXT REFERENCES users(id) ON DELETE CASCADE, -- who sees it; NULL until the code is used
  created_at  INTEGER NOT NULL,
  joined_at   INTEGER,
  UNIQUE (business_id, party_id)
);
CREATE INDEX idx_ledger_shares_user ON ledger_shares(user_id);
-- The balance of one customer must not read every entry of the shop.
CREATE INDEX idx_tx_party ON transactions(business_id, party_id) WHERE party_id IS NOT NULL;
