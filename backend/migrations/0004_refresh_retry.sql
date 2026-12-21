-- 0004 — a phone on a bad network can lose the answer to /v1/auth/refresh and retry with its previous token.
-- The previous token stays valid until the new tokens are used for the first time (see src/lib/sessions.ts).
-- Additive only.
ALTER TABLE sessions ADD COLUMN prev_refresh_hash TEXT;
ALTER TABLE sessions ADD COLUMN rotated_at INTEGER;
