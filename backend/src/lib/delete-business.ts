import type { Env } from '../env';
import { deleteBusinessFiles } from '../jobs';

export type Ctx = { waitUntil(p: Promise<unknown>): void };

/** Deletes books with all their rows, and runs [more] in the same transaction. */
export async function deleteBusinesses(env: Env, ids: string[], more: D1PreparedStatement[], ctx?: Ctx): Promise<void> {
  const db = env.DB;
  const tables = ['transactions', 'products', 'parties', 'business_members', 'audit_logs', 'meals', 'mess_codes', 'mess_requests', 'mess_proposals', 'ledger_shares'];
  const stmts = ids.flatMap((id) => [
    ...tables.map((table) => db.prepare(`DELETE FROM ${table} WHERE business_id = ?`).bind(id)),
    db.prepare('DELETE FROM businesses WHERE id = ?').bind(id),
  ]);
  await db.batch([...stmts, ...more]);

  // Backup files in R2 are removed in the background (queue if available, otherwise inline).
  for (const id of ids) {
    if (env.JOBS) await env.JOBS.send({ type: 'delete_business_files', businessId: id });
    else if (ctx) ctx.waitUntil(deleteBusinessFiles(env, id));
    else await deleteBusinessFiles(env, id);
  }
}
