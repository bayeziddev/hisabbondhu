-- 0006 — one app for shop, personal and (later) mess books. Additive only: every existing book stays a shop.
--   kind    what the book is for; decides which screens and words the app shows
--   config  the owner's own lists as JSON (custom categories, family members …); NULL = defaults
--   member  personal books: who an income/expense was for ('self', 'spouse', … or a name the user typed)
ALTER TABLE businesses ADD COLUMN kind TEXT NOT NULL DEFAULT 'shop' CHECK (kind IN ('shop', 'personal', 'mess'));
ALTER TABLE businesses ADD COLUMN config TEXT;
ALTER TABLE transactions ADD COLUMN member TEXT;
