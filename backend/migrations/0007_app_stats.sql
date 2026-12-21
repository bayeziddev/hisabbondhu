-- 0007 — how much each feature is used, and crash reports. Only totals: no user, account, business or device is stored.
CREATE TABLE app_events (
  day         TEXT NOT NULL,             -- UTC date the totals arrived, 2026-12-21
  name        TEXT NOT NULL,             -- active_day, screen_reports, save_sale …
  kind        TEXT NOT NULL,             -- shop / personal / mess
  app_version TEXT NOT NULL,
  count       INTEGER NOT NULL,
  PRIMARY KEY (day, name, kind, app_version)
) WITHOUT ROWID;

CREATE TABLE app_crashes (
  hash        TEXT NOT NULL,             -- SHA-256 of the trace: the same crash is one row
  app_version TEXT NOT NULL,
  trace       TEXT NOT NULL,             -- class names and line numbers only, no messages
  android     INTEGER NOT NULL,          -- API level of the latest report
  count       INTEGER NOT NULL,
  first_day   TEXT NOT NULL,
  last_day    TEXT NOT NULL,
  PRIMARY KEY (hash, app_version)
) WITHOUT ROWID;
