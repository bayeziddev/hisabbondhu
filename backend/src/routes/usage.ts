import { Hono } from 'hono';
import type { AppEnv } from '../env';
import { requireAuth } from '../lib/auth';
import { sha256Hex } from '../lib/crypto';
import { now, readJson } from '../lib/http';
import { usageSchema } from '../lib/validate';

export const usageRoutes = new Hono<AppEnv>();

/**
 * Totals of used features and the last crash, about once a day per phone. Signing in is required only to keep
 * strangers out; who sent it is not stored anywhere.
 */
usageRoutes.post('/', requireAuth, async (c) => {
  const input = await readJson(c, usageSchema);
  const day = new Date(now()).toISOString().slice(0, 10);
  const db = c.env.DB;
  const statements = Object.entries(input.events).map(([name, count]) =>
    db.prepare(`INSERT INTO app_events (day, name, kind, app_version, count) VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (day, name, kind, app_version) DO UPDATE SET count = count + excluded.count`)
      .bind(day, name, input.kind, input.app_version, count));
  if (input.crash) {
    const { trace, app_version, android } = input.crash;
    statements.push(
      db.prepare(`INSERT INTO app_crashes (hash, app_version, trace, android, count, first_day, last_day) VALUES (?, ?, ?, ?, 1, ?, ?)
                  ON CONFLICT (hash, app_version) DO UPDATE SET count = count + 1, android = excluded.android, last_day = excluded.last_day`)
        .bind(await sha256Hex(trace), app_version, trace, android, day, day),
    );
  }
  if (statements.length) await db.batch(statements);
  return c.json({ ok: true });
});
