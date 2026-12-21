// Google Play Developer API client for .github/workflows/play-release.yml (no dependencies).
//   check       read-only: opens an edit, reads the tracks, validates, deletes the edit. Publishes nothing.
//   internal    uploads the AAB and releases it to the internal testing track only.
//   production  promotes the version that is on the internal track to production (staged by PERCENT).
// API: https://developers.google.com/android-publisher/api-ref/rest/v3/edits
import { createSign } from 'node:crypto';
import { appendFileSync, readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

export const PACKAGE = 'com.hisabbondhu.myapp';
const API = 'https://androidpublisher.googleapis.com';
const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const SCOPE = 'https://www.googleapis.com/auth/androidpublisher';

export function parseServiceAccount(text) {
  if (!text?.trim()) throw new Error('Secret PLAY_SERVICE_ACCOUNT_JSON is missing (see docs/SECRETS.md, section 4).');
  let key;
  try { key = JSON.parse(text); } catch { throw new Error('PLAY_SERVICE_ACCOUNT_JSON is not valid JSON: paste the whole downloaded file.'); }
  if (key.type !== 'service_account' || !key.client_email || !key.private_key) {
    throw new Error('PLAY_SERVICE_ACCOUNT_JSON is not a service account key file.');
  }
  return key;
}

/** Release notes of one version from docs/play-store/release-notes.md ("# 1.1.0 …" section, <lang> blocks). */
export function releaseNotes(markdown, version) {
  const section = markdown.split(/^# /m).slice(1).find((s) => s.split(/\s/, 1)[0] === version);
  if (!section) throw new Error(`docs/play-store/release-notes.md has no "# ${version}" section.`);
  const notes = [...section.matchAll(/^<([A-Za-z-]+)>\n([\s\S]*?)\n<\/\1>/gm)].map(([, language, text]) => ({ language, text: text.trim() }));
  if (!notes.length) throw new Error(`No <language> release notes for ${version}.`);
  for (const n of notes) {
    const length = [...n.text].length;
    if (length > 500) throw new Error(`Release notes ${n.language} for ${version}: ${length} characters (Play allows 500).`);
  }
  return notes;
}

const codes = (release) => (release?.versionCodes ?? []).map(Number);
const highest = (releases) => Math.max(0, ...releases.flatMap(codes));

/** The production track after promoting `candidate`; throws when that would be unsafe. */
export function productionReleases(current, candidate, percent) {
  if (!Number.isInteger(percent) || percent < 1 || percent > 100) throw new Error('Percent must be a whole number from 1 to 100.');
  const code = highest([candidate]);
  if (current.some((r) => r.status === 'draft')) throw new Error('Production has a draft release. Finish or discard it in Play Console first.');
  const live = current.filter((r) => r.status === 'completed');
  if (code <= highest(live)) throw new Error(`versionCode ${code} is not newer than production (${highest(live)}).`);
  if (code < highest(current)) throw new Error(`Production already has a newer rollout (versionCode ${highest(current)}).`);
  const same = current.find((r) => codes(r).includes(code));
  if (same && percent / 100 < (same.userFraction ?? 0)) throw new Error(`Rollout is already at ${same.userFraction * 100}%; it cannot go down.`);
  const release = { name: candidate.name, versionCodes: candidate.versionCodes, releaseNotes: candidate.releaseNotes };
  if (percent === 100) return [{ ...release, status: 'completed' }];
  // The version everybody has now must stay listed next to a staged rollout.
  return [{ ...release, status: 'inProgress', userFraction: percent / 100 }, ...live];
}

export async function run({ mode, serviceAccount, version, aab, notesMarkdown, percent = 20, confirm }, fetchFn = fetch, log = console.log, wait = (ms) => new Promise((done) => { setTimeout(done, ms); })) {
  if (!['check', 'internal', 'production'].includes(mode)) throw new Error(`Unknown mode "${mode}".`);
  if (mode === 'production' && confirm !== 'PUBLISH') throw new Error('Production needs PUBLISH typed in the confirm box.');
  const notes = mode === 'internal' ? releaseNotes(notesMarkdown, version) : null;
  if (mode === 'internal' && !aab?.length) throw new Error('No AAB file to upload.');

  const b64 = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
  const now = Math.floor(Date.now() / 1000);
  const unsigned = `${b64({ alg: 'RS256', typ: 'JWT' })}.${b64({ iss: serviceAccount.client_email, scope: SCOPE, aud: TOKEN_URL, iat: now, exp: now + 3600 })}`;
  const signature = createSign('RSA-SHA256').update(unsigned).sign(serviceAccount.private_key, 'base64url');

  // Google sometimes answers 429/5xx for a moment. Uploads and commits are never repeated: they may have gone through.
  async function request(method, url, options = {}) {
    const repeatable = !/:commit|\/upload\//.test(url);
    for (let attempt = 1; ; attempt += 1) {
      try {
        return await requestOnce(method, url, options);
      } catch (e) {
        if (!repeatable || attempt === 4 || !(e.status === 429 || e.status >= 500)) throw e;
        log(`Google is busy (HTTP ${e.status}), trying again…`);
        await wait(5000 * 2 ** (attempt - 1));
      }
    }
  }

  async function requestOnce(method, url, { token, json, body, type }) {
    const res = await fetchFn(url, {
      method,
      headers: { ...(token && { authorization: `Bearer ${token}` }), ...((json || type) && { 'content-type': type ?? 'application/json' }) },
      body: json ? JSON.stringify(json) : body,
      signal: AbortSignal.timeout(300_000),
    });
    const text = await res.text();
    if (!res.ok) {
      let message = text;
      try { const e = JSON.parse(text); message = e.error?.message ?? e.error_description ?? text; } catch { /* plain text */ }
      throw Object.assign(new Error(`${method} ${new URL(url).pathname} → HTTP ${res.status}: ${message.slice(0, 1000)}`), { status: res.status });
    }
    return text ? JSON.parse(text) : {};
  }

  const { access_token: token } = await request('POST', TOKEN_URL, {
    type: 'application/x-www-form-urlencoded',
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${unsigned}.${signature}` }).toString(),
  });
  log('✅ Signed in to Google with the service account.');

  const edits = `/androidpublisher/v3/applications/${PACKAGE}/edits`;
  const edit = await request('POST', `${API}${edits}`, { token, json: {} });
  const base = `${API}${edits}/${edit.id}`;
  let committed = false;
  try {
    log(`✅ Play Console access works for ${PACKAGE}.`);
    const { tracks = [] } = await request('GET', `${base}/tracks`, { token });
    const releasesOf = (name) => tracks.find((t) => t.track === name)?.releases ?? [];
    for (const t of tracks) {
      for (const r of t.releases ?? []) {
        log(`• ${t.track}: ${r.name ?? '-'} (versionCode ${codes(r).join(', ') || '-'}) ${r.status}${r.userFraction ? ` ${r.userFraction * 100}%` : ''}`);
      }
    }

    if (mode === 'internal') {
      const bundle = await request('POST', `${API}/upload${edits}/${edit.id}/bundles?uploadType=media`, { token, body: aab, type: 'application/octet-stream' });
      log(`✅ Uploaded AAB, versionCode ${bundle.versionCode}.`);
      const release = { name: version, versionCodes: [String(bundle.versionCode)], status: 'completed', releaseNotes: notes };
      await request('PUT', `${base}/tracks/internal`, { token, json: { track: 'internal', releases: [release] } });
    }
    if (mode === 'production') {
      const tested = releasesOf('internal').filter((r) => r.status === 'completed');
      const candidate = tested.find((r) => highest([r]) === highest(tested));
      if (!candidate) throw new Error('Nothing is released on the internal track. Run "internal" and test it first.');
      if (candidate.name !== version) throw new Error(`The internal track has "${candidate.name}", not "${version}".`);
      const releases = productionReleases(releasesOf('production'), candidate, percent);
      await request('PUT', `${base}/tracks/production`, { token, json: { track: 'production', releases } });
    }

    await request('POST', `${base}:validate`, { token });
    log('✅ Google validated the edit.');
    if (mode === 'check') {
      log('Nothing was published (check only).');
      return;
    }
    // Default behaviour would cancel changes that Google is reviewing; stop instead.
    await request('POST', `${base}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW`, { token });
    committed = true;
    log(mode === 'internal' ? `🚀 ${version} is on the internal testing track.` : `🚀 ${version} sent to production at ${percent}% (Google may review it first).`);
  } finally {
    if (!committed) await request('DELETE', base, { token }).catch((e) => log(`Could not delete the unused edit (it expires by itself): ${e.message}`));
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const env = process.env;
  const lines = [];
  const log = (line) => { console.log(line); lines.push(line); };
  try {
    await run({
      mode: env.MODE,
      serviceAccount: parseServiceAccount(env.PLAY_SERVICE_ACCOUNT_JSON),
      version: (env.TAG ?? '').replace(/^v/, ''),
      aab: env.MODE === 'internal' ? readFileSync(env.AAB) : undefined,
      notesMarkdown: readFileSync('docs/play-store/release-notes.md', 'utf8'),
      percent: Number(env.PERCENT || 20),
      confirm: env.CONFIRM,
    }, fetch, log);
  } catch (e) {
    log(`❌ ${e.message}`);
    process.exitCode = 1;
  }
  if (env.GITHUB_STEP_SUMMARY) appendFileSync(env.GITHUB_STEP_SUMMARY, `### Google Play — ${env.MODE}\n\n${lines.join('\n\n')}\n`);
}
