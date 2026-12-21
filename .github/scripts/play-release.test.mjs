// node --test .github/scripts/play-release.test.mjs   (fake Google server; nothing leaves the machine)
import assert from 'node:assert/strict';
import { generateKeyPairSync } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { parseServiceAccount, productionReleases, releaseNotes, run } from './play-release.mjs';

const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const serviceAccount = { client_email: 'robot@example.test', private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }) };
const live = { name: '1.0.0', versionCodes: ['20'], status: 'completed' };
const tested = { name: '1.1.0', versionCodes: ['35'], status: 'completed', releaseNotes: [] };
const notesMarkdown = readFileSync(new URL('../../docs/play-store/release-notes.md', import.meta.url), 'utf8');

function google({ internal = [tested], production = [live], fail, busy, times = Infinity } = {}) {
  const calls = [];
  const fetchFn = async (url, init) => {
    const { pathname, search } = new URL(url);
    const name = `${init.method} ${pathname.split('/').slice(-1)[0]}${search}`;
    calls.push({ name, body: init.body });
    if (fail && name.includes(fail)) return new Response(JSON.stringify({ error: { message: 'refused' } }), { status: 403 });
    if (busy && name.includes(busy) && times-- > 0) return new Response('{"error":{"message":"unavailable"}}', { status: 503 });
    let out = {};
    if (pathname === '/token') out = { access_token: 't' };
    else if (name === 'POST edits') out = { id: 'E1' };
    else if (name === 'GET tracks') out = { tracks: [{ track: 'internal', releases: internal }, { track: 'production', releases: production }] };
    else if (name.startsWith('POST bundles')) out = { versionCode: 35 };
    return init.method === 'DELETE' ? new Response(null, { status: 204 }) : new Response(JSON.stringify(out));
  };
  return { calls, fetchFn, names: () => calls.map((c) => c.name) };
}
const go = (g, options) => run({ serviceAccount, version: '1.1.0', notesMarkdown, ...options }, g.fetchFn, () => {}, async () => {});

test('check changes nothing: no upload, no track update, no commit, edit deleted', async () => {
  const g = google();
  await go(g, { mode: 'check' });
  assert.deepEqual(g.names(), ['POST token', 'POST edits', 'GET tracks', 'POST E1:validate', 'DELETE E1']);
});

test('internal uploads the AAB and touches only the internal track', async () => {
  const g = google();
  await go(g, { mode: 'internal', aab: Buffer.from('aab') });
  assert.deepEqual(g.names(), ['POST token', 'POST edits', 'GET tracks', 'POST bundles?uploadType=media', 'PUT internal', 'POST E1:validate',
    'POST E1:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW']);
  const [release] = JSON.parse(g.calls[4].body).releases;
  assert.equal(release.versionCodes[0], '35');
  assert.deepEqual(release.releaseNotes.map((n) => n.language), ['bn-BD', 'en-US']);
});

test('production needs the confirm word and the version that was tested', async () => {
  const g = google();
  await assert.rejects(go(g, { mode: 'production', confirm: 'yes' }), /PUBLISH/);
  assert.equal(g.calls.length, 0);
  await assert.rejects(go(g, { mode: 'production', confirm: 'PUBLISH', version: '1.2.0' }), /not "1.2.0"/);
  assert.ok(!g.names().some((n) => n.includes('commit')));
  await assert.rejects(go(google({ internal: [] }), { mode: 'production', confirm: 'PUBLISH' }), /internal track/);
});

test('production rolls out in stages and keeps the current version for the rest', async () => {
  const g = google();
  await go(g, { mode: 'production', confirm: 'PUBLISH', percent: 20 });
  const { releases } = JSON.parse(g.calls.find((c) => c.name === 'PUT production').body);
  assert.deepEqual(releases.map((r) => [r.versionCodes[0], r.status, r.userFraction]), [['35', 'inProgress', 0.2], ['20', 'completed', undefined]]);
});

test('unsafe production changes are refused', () => {
  assert.deepEqual(productionReleases([live], tested, 100).map((r) => r.status), ['completed']);
  assert.throws(() => productionReleases([{ ...live, versionCodes: ['40'] }], tested, 20), /not newer/);
  assert.throws(() => productionReleases([{ ...live, status: 'draft' }], tested, 20), /draft/);
  assert.throws(() => productionReleases([{ ...tested, status: 'inProgress', userFraction: 0.5 }, live], tested, 20), /go down/);
  for (const p of [0, 101, NaN, 2.5]) assert.throws(() => productionReleases([live], tested, p), /Percent/);
});

test('a refusal from Google is shown and the edit is deleted', async () => {
  const g = google({ fail: ':validate' });
  await assert.rejects(go(g, { mode: 'internal', aab: Buffer.from('aab') }), /HTTP 403: refused/);
  assert.equal(g.names().at(-1), 'DELETE E1');
  assert.ok(!g.names().some((n) => n.includes('commit')));
});

test('release notes and key file are checked', () => {
  assert.throws(() => releaseNotes(notesMarkdown, '9.9.9'), /no "# 9.9.9"/);
  assert.throws(() => releaseNotes(`# 2.0.0\n<en-US>\n${'x'.repeat(501)}\n</en-US>`, '2.0.0'), /501/);
  assert.throws(() => parseServiceAccount(''), /missing/);
  assert.throws(() => parseServiceAccount('{"installed":{}}'), /not a service account/);
});

test('a busy Google (503) is tried again, but a commit or upload never is', async () => {
  const g = google({ busy: 'GET tracks', times: 2 });
  await go(g, { mode: 'check' });
  assert.equal(g.names().filter((n) => n === 'GET tracks').length, 3);
  const down = google({ busy: 'GET tracks' });
  await assert.rejects(go(down, { mode: 'check' }), /HTTP 503/);
  assert.equal(down.names().filter((n) => n === 'GET tracks').length, 4);
  for (const step of ['commit', 'bundles']) {
    const once = google({ busy: step });
    await assert.rejects(go(once, { mode: 'internal', aab: Buffer.from('aab') }), /HTTP 503/);
    assert.equal(once.names().filter((n) => n.includes(step)).length, 1);
  }
});
