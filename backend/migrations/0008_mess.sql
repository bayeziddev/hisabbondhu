-- 0008 — shared mess books: members join with a code, the manager approves, everybody reads the whole mess.
-- Additive only. A mess is a row in businesses (kind = 'mess'); its members are parties.

-- The member (party) an account is in this book. Roles in a mess: owner = manager, cashier = assistant, viewer = member.
ALTER TABLE business_members ADD COLUMN party_id TEXT;

-- App-defined details as JSON: room, seat rent, days of joining and leaving, phonePrivate.
ALTER TABLE parties ADD COLUMN extra TEXT;
-- The account that was this member and has left; needed to remove the name when that account is deleted. Never sent to a phone.
ALTER TABLE parties ADD COLUMN user_id TEXT;

-- How an expense is shared: 'meal', 'equal', 'seat' or 'only:<party>,<party>'.
ALTER TABLE transactions ADD COLUMN split TEXT;
-- Which member wrote it (set by the server).
ALTER TABLE transactions ADD COLUMN author TEXT;

-- Only days that differ from "eats everything, no guests". Last write wins on updated_at.
CREATE TABLE meals (
  business_id TEXT NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
  party_id    TEXT NOT NULL,
  day         INTEGER NOT NULL,          -- days since 1970-01-01
  slots       TEXT NOT NULL,             -- share of each meal of the day in thousandths: '1000,0,500'
  guests      TEXT NOT NULL,             -- guests at each meal: '0,2,0'
  author      TEXT,
  updated_at  INTEGER NOT NULL,
  device_id   TEXT NOT NULL,
  server_seq  INTEGER NOT NULL,
  PRIMARY KEY (business_id, party_id, day)
) WITHOUT ROWID;
CREATE INDEX idx_meals_seq ON meals(business_id, server_seq);

CREATE TABLE mess_codes (
  business_id TEXT PRIMARY KEY REFERENCES businesses(id) ON DELETE CASCADE,
  code        TEXT NOT NULL UNIQUE,
  open        INTEGER NOT NULL DEFAULT 1,
  created_at  INTEGER NOT NULL
);

-- Waiting for the manager. The row goes when it is approved, refused or taken back.
CREATE TABLE mess_requests (
  id          TEXT PRIMARY KEY,
  business_id TEXT NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
  user_id     TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at  INTEGER NOT NULL,
  UNIQUE (business_id, user_id)
);
CREATE INDEX idx_mess_requests_user ON mess_requests(user_id);

-- A member's own deposit or bazar, waiting for the manager. Approved: it becomes a transaction with the same id.
CREATE TABLE mess_proposals (
  id          TEXT PRIMARY KEY,
  business_id TEXT NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
  party_id    TEXT NOT NULL,
  kind        TEXT NOT NULL CHECK (kind IN ('deposit', 'bazar')),
  total_paisa INTEGER NOT NULL,
  method      TEXT NOT NULL DEFAULT 'CASH',
  note        TEXT,
  occurred_at INTEGER NOT NULL,
  created_at  INTEGER NOT NULL,
  device_id   TEXT NOT NULL
);
CREATE INDEX idx_mess_proposals ON mess_proposals(business_id, created_at);
