// End-to-end test against a running Worker (local `wrangler dev` with OTP_DEV_MODE=true).
// Usage: API=http://127.0.0.1:8787 node scripts/e2e.mjs
const API = process.env.API || 'http://127.0.0.1:8787';
const rnd = () => String(Math.floor(Math.random() * 1e9));
const email = `owner${rnd()}@example.com`;
const ADMIN = process.env.ADMIN_TOKEN || 'local-admin-token-0123456789abcdef';
let failures = 0;

// The phones of a mess come from their own addresses; without it the limit per address stops this test.
let ip = null;
async function call(method, path, body, token) {
  const res = await fetch(API + path, {
    method,
    headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}), ...(ip ? { 'cf-connecting-ip': ip } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  let json = null;
  try { json = await res.json(); } catch {}
  return { status: res.status, json };
}
function check(name, cond, extra) {
  console.log(`${cond ? '✓' : '✗'} ${name}` + (cond ? '' : ` ${JSON.stringify(extra)}`));
  if (!cond) failures++;
}
const uuid = () => crypto.randomUUID();
const t0 = Date.now();

const health = await call('GET', '/v1/health');
check('health', health.status === 200 && health.json.db === true, health);

const bad = await call('POST', '/v1/auth/request-otp', { email: 'not-an-email' });
check('invalid email rejected', bad.status === 422 && bad.json.error === 'invalid_email', bad);

const otp = await call('POST', '/v1/auth/request-otp', { email: email.toUpperCase() });
check('request otp', otp.status === 200 && /^\d{6}$/.test(otp.json.dev_code), otp);
const again = await call('POST', '/v1/auth/request-otp', { email });
check('resend throttled', again.status === 429, again);

const wrong = await call('POST', '/v1/auth/verify-otp', { email, code: otp.json.dev_code === '000000' ? '111111' : '000000', device_id: 'dev-e2e-0001' });
check('wrong code rejected', wrong.status === 400 && wrong.json.error === 'invalid_code', wrong);

const ver = await call('POST', '/v1/auth/verify-otp', { email, code: otp.json.dev_code, device_id: 'dev-e2e-0001', device_name: 'e2e' });
check('verify otp creates account', ver.status === 200 && ver.json.access_token && ver.json.new_user === true && ver.json.user.email === email, ver);
check('new account needs profile', ver.json.user?.profile_complete === false, ver.json.user);
const reuse = await call('POST', '/v1/auth/verify-otp', { email, code: otp.json.dev_code });
check('otp single-use', reuse.status === 400, reuse);
let token = ver.json.access_token;
let refresh = ver.json.refresh_token;

// Google Play reviewer account: fixed code, no email sent, never throttled per address.
const REVIEW_EMAIL = process.env.REVIEW_EMAIL || 'play.review@example.com';
const REVIEW_OTP = process.env.REVIEW_OTP || '246810';
const r1req = await call('POST', '/v1/auth/request-otp', { email: REVIEW_EMAIL });
check('review: request code', r1req.status === 200, r1req);
const r2req = await call('POST', '/v1/auth/request-otp', { email: REVIEW_EMAIL });
check('review: second reviewer not throttled', r2req.status === 200, r2req);
const rWrong = await call('POST', '/v1/auth/verify-otp', { email: REVIEW_EMAIL, code: REVIEW_OTP === '000000' ? '111111' : '000000' });
check('review: wrong code rejected', rWrong.status === 400 && rWrong.json.error === 'invalid_code', rWrong);
const rv1 = await call('POST', '/v1/auth/verify-otp', { email: REVIEW_EMAIL, code: REVIEW_OTP, device_name: 'reviewer 1' });
check('review: fixed code signs in', rv1.status === 200 && !!rv1.json.access_token && rv1.json.user.email === REVIEW_EMAIL, rv1);
const rv2 = await call('POST', '/v1/auth/verify-otp', { email: REVIEW_EMAIL, code: REVIEW_OTP, device_name: 'reviewer 2' });
check('review: second reviewer signs in', rv2.status === 200 && !!rv2.json.access_token && rv2.json.new_user === false, rv2);

check('auth required', (await call('GET', '/v1/account')).status === 401);

const badProfile = await call('PUT', '/v1/account/profile', { name: 'Rahim', phone: '123' }, token);
check('profile rejects bad phone', badProfile.status === 422 && badProfile.json.error === 'invalid_phone', badProfile);
const prof = await call('PUT', '/v1/account/profile', { name: 'রহিম উদ্দিন', phone: '01712345678', marketing_opt_in: true }, token);
check('profile saved', prof.status === 200 && prof.json.user.profile_complete === true && prof.json.user.phone === '+8801712345678' && prof.json.user.phone_verified === false, prof);
const potp = await call('POST', '/v1/account/phone/request-otp', null, token);
check('phone OTP (system ready)', potp.status === 200 && /^\d{6}$/.test(potp.json.dev_code), potp);
const pver = await call('POST', '/v1/account/phone/verify', { code: potp.json.dev_code }, token);
check('phone verified', pver.status === 200 && pver.json.user.phone_verified === true, pver);

const bizId = uuid();
const link = await call('POST', '/v1/businesses/link', { id: bizId, name: 'করিম স্টোর', updated_at: t0 }, token);
check('link creates business', link.status === 201 && link.json.id === bizId, link);
const link2 = await call('POST', '/v1/businesses/link', { id: uuid(), name: 'other', updated_at: t0 }, token);
check('link returns existing business', link2.status === 200 && link2.json.id === bizId, link2);

const partyId = uuid();
const txId = uuid();
const party = { id: partyId, type: 'CUSTOMER', name: 'করিম ভাই', phone: '01811111111', opening_balance_paisa: 0, created_at: t0, updated_at: t0, deleted: false, device_id: 'dev-e2e-0001' };
const sale = { id: txId, type: 'SALE', party_id: partyId, total_paisa: 125000, paid_paisa: 75000, method: 'CASH', occurred_at: t0, created_at: t0, device_id: 'dev-e2e-0001' };
const bogus = { id: uuid(), type: 'SALE', total_paisa: 100, paid_paisa: 999, occurred_at: t0, created_at: t0, device_id: 'dev-e2e-0001' };
const push = await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'dev-e2e-0001', parties: [party], transactions: [sale, bogus] }, token);
check('push accepted + invalid row rejected', push.status === 200 && push.json.accepted.transactions === 1 && push.json.rejected.length === 1, push);

const pushAgain = await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'dev-e2e-0001', transactions: [sale] }, token);
check('push is idempotent', pushAgain.status === 200, pushAgain);

// Older edit must not overwrite newer (last-write-wins)
await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'dev-e2e-0002', parties: [{ ...party, name: 'Newer', updated_at: t0 + 10 }] }, token);
await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'dev-e2e-0003', parties: [{ ...party, name: 'Older', updated_at: t0 + 5 }] }, token);

const pull = await call('POST', `/v1/businesses/${bizId}/sync/pull`, { cursors: {}, limit: 500 }, token);
check('pull returns data', pull.status === 200 && pull.json.transactions.length === 1 && pull.json.parties.length === 1, pull);
check('no duplicate transaction', pull.json.transactions.filter((t) => t.id === txId).length === 1, pull.json.transactions);
check('last-write-wins', pull.json.parties[0]?.name === 'Newer', pull.json.parties);
check('booleans mapped', pull.json.parties[0]?.deleted === false, pull.json.parties[0]);
check('business profile in pull', pull.json.business?.name === 'করিম স্টোর', pull.json.business);

const pull2 = await call('POST', `/v1/businesses/${bizId}/sync/pull`, { cursors: pull.json.cursors }, token);
check('cursor pull returns nothing new', pull2.json.transactions.length === 0 && pull2.json.parties.length === 0, pull2.json);

// Several products sold together share a memo_id; each stays its own row. Older apps send no memo_id.
const memoId = uuid();
const memoLine = () => ({ ...sale, id: uuid(), memo_id: memoId });
await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'dev-e2e-0001', transactions: [memoLine(), memoLine()] }, token);
const pull3 = await call('POST', `/v1/businesses/${bizId}/sync/pull`, { cursors: pull2.json.cursors }, token);
check('memo: products sold together keep their memo_id', pull3.json.transactions.length === 2 && pull3.json.transactions.every((t) => t.memo_id === memoId), pull3.json);
check('memo: single entries have none', pull.json.transactions[0]?.memo_id === null, pull.json.transactions[0]);

// Personal book: kind, own lists and "who was it for" survive, also when an older app edits the profile.
check('book kind: older app creates a shop', link.json.kind === 'shop' && link.json.config === null, link.json);
const cfg = JSON.stringify({ expense: [{ name: 'ছাদ বাগান', icon: 'home' }] });
const profile = { id: bizId, name: 'করিম স্টোর', opening_cash_paisa: 500 };
const toPersonal = await call('PUT', `/v1/businesses/${bizId}`, { ...profile, kind: 'personal', config: cfg, updated_at: t0 + 100 }, token);
check('book kind: changed to personal with own lists', toPersonal.status === 200 && toPersonal.json.kind === 'personal' && toPersonal.json.config === cfg, toPersonal);
const oldEdit = await call('PUT', `/v1/businesses/${bizId}`, { ...profile, opening_cash_paisa: 700, updated_at: t0 + 200 }, token);
check('book kind: edit from an older app keeps kind and lists', oldEdit.json.opening_cash_paisa === 700 && oldEdit.json.kind === 'personal' && oldEdit.json.config === cfg, oldEdit);
const badKind = await call('PUT', `/v1/businesses/${bizId}`, { ...profile, kind: 'bank', updated_at: t0 + 300 }, token);
check('book kind: unknown kind rejected', badKind.status === 422, badKind);
const spent = { id: uuid(), type: 'EXPENSE', total_paisa: 5000, paid_paisa: 5000, category: 'ছাদ বাগান', member: 'spouse', occurred_at: t0, created_at: t0, device_id: 'dev-e2e-0001' };
await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'dev-e2e-0001', transactions: [spent] }, token);
const pull4 = await call('POST', `/v1/businesses/${bizId}/sync/pull`, { cursors: pull3.json.cursors }, token);
check('member: who an expense was for is synced', pull4.json.transactions[0]?.member === 'spouse' && pull4.json.transactions[0]?.category === 'ছাদ বাগান', pull4.json);
check('member: empty for other entries', pull.json.transactions[0]?.member === null, pull.json.transactions[0]);
check('book kind: sent to the phone on pull', pull4.json.business?.kind === 'personal' && pull4.json.business?.config === cfg, pull4.json.business);

// Tenant isolation: a second user must not see business 1
const email2 = `other${rnd()}@example.com`;
const o2 = await call('POST', '/v1/auth/request-otp', { email: email2 });
const v2 = await call('POST', '/v1/auth/verify-otp', { email: email2, code: o2.json.dev_code });
const spy = await call('POST', `/v1/businesses/${bizId}/sync/pull`, { cursors: {} }, v2.json.access_token);
check('tenant isolation (pull)', spy.status === 404, spy);
const spyPush = await call('POST', `/v1/businesses/${bizId}/sync/push`, { device_id: 'evil-device-01', parties: [] }, v2.json.access_token);
check('tenant isolation (push)', spyPush.status === 404, spyPush);
const hijack = await call('POST', '/v1/businesses/link', { id: bizId, name: 'hijack', updated_at: t0 }, v2.json.access_token);
check('cannot claim another business id', hijack.status === 201 && hijack.json.id !== bizId, hijack);

// Several books in one account
const own2 = uuid();
const second = await call('POST', '/v1/businesses', { id: own2, name: 'নিজের খরচ', kind: 'personal', updated_at: t0 }, token);
check('second book created', second.status === 201 && second.json.id === own2 && second.json.kind === 'personal', second);
const secondAgain = await call('POST', '/v1/businesses', { id: own2, name: 'x', updated_at: t0 }, token);
check('second book: sending it again changes nothing', secondAgain.status === 200 && secondAgain.json.name === 'নিজের খরচ', secondAgain);
const mine = await call('GET', '/v1/businesses', null, token);
check('both books listed, the first one first', mine.json.businesses.length === 2 && mine.json.businesses[0].id === bizId, mine);
const stolen = await call('POST', '/v1/businesses', { id: own2, name: 'steal', updated_at: t0 }, v2.json.access_token);
check('second book: cannot claim another account\'s id', stolen.status === 201 && stolen.json.id !== own2, stolen);
await call('POST', `/v1/businesses/${own2}/sync/push`, { device_id: 'dev-e2e-0001', transactions: [{ ...sale, id: uuid(), party_id: null }] }, token);
check('second book: entries stay apart', (await call('POST', `/v1/businesses/${bizId}/sync/pull`, { cursors: pull4.json.cursors }, token)).json.transactions.length === 0);
const spyDel = await call('DELETE', `/v1/businesses/${own2}`, null, v2.json.access_token);
check('only the owner deletes a book', spyDel.status === 404, spyDel);
const delBook = await call('DELETE', `/v1/businesses/${own2}`, null, token);
const gone = await call('POST', `/v1/businesses/${own2}/sync/pull`, { cursors: {} }, token);
check('one book deleted', delBook.status === 200 && gone.status === 404 && gone.json.error === 'business_not_found', { delBook, gone });
const delLast = await call('DELETE', `/v1/businesses/${bizId}`, null, token);
check('the last book is not deleted', delLast.status === 409 && delLast.json.error === 'last_book', delLast);
let made = 1;
while (made < 12 && (await call('POST', '/v1/businesses', { id: uuid(), name: `b${made}`, updated_at: t0 }, token)).status === 201) made++;
check('at most 10 books', made === 10, made);

// Referral: code → friend applies → friend becomes active → inviter rewarded → points redeemed for Pro.
// The local Worker runs with REFERRAL_MIN_AGE_HOURS=0 and REFERRAL_REDEEM_ENABLED=true.
async function signup(prefix, deviceId) {
  const em = `${prefix}${rnd()}@example.com`;
  const o = await call('POST', '/v1/auth/request-otp', { email: em });
  const v = await call('POST', '/v1/auth/verify-otp', { email: em, code: o.json.dev_code, device_id: deviceId, device_name: prefix });
  return v.json.access_token;
}
const inviter = await signup('inviter', 'dev-ref-inviter');
const friend = await signup('friend', 'dev-ref-friend');
const refA = await call('GET', '/v1/referral', null, inviter);
const myCode = refA.json?.code;
check('referral: code created', refA.status === 200 && /^[A-HJ-NP-Z2-9]{6}$/.test(myCode) && refA.json.points === 0 && refA.json.can_apply === true, refA);
check('referral: share link has code', refA.json?.share_url?.endsWith(`referrer=ref%3D${myCode}`), refA.json?.share_url);
check('referral: same code next time', (await call('GET', '/v1/referral', null, inviter)).json.code === myCode);
const own = await call('POST', '/v1/referral/apply', { code: myCode }, inviter);
check('referral: own code rejected', own.status === 422 && own.json.error === 'own_code', own);
const badCode = await call('POST', '/v1/referral/apply', { code: 'AB' }, friend);
check('referral: malformed code rejected', badCode.status === 422 && badCode.json.error === 'invalid_code', badCode);
const unknown = await call('POST', '/v1/referral/apply', { code: myCode === 'ZZZZZZ' ? 'YYYYYY' : 'ZZZZZZ' }, friend);
check('referral: unknown code', unknown.status === 404 && unknown.json.error === 'code_not_found', unknown);
const typed = `${myCode.slice(0, 3).toLowerCase()}-${myCode.slice(3).toLowerCase()}`;
const applied = await call('POST', '/v1/referral/apply', { code: typed }, friend);
check('referral: friend applies code (+welcome points)', applied.status === 200 && applied.json.points === 50 && applied.json.applied_status === 'pending' && applied.json.can_apply === false, applied);
const twice = await call('POST', '/v1/referral/apply', { code: myCode }, friend);
check('referral: only one code per account', twice.status === 409 && twice.json.error === 'already_applied', twice);
const friendCode = (await call('GET', '/v1/referral', null, friend)).json.code;
const mutual = await call('POST', '/v1/referral/apply', { code: friendCode }, inviter);
check('referral: no inviting back', mutual.status === 422 && mutual.json.error === 'mutual_referral', mutual);
const sameDevice = await signup('twin', 'dev-ref-inviter');
const twin = await call('POST', '/v1/referral/apply', { code: myCode }, sameDevice);
check('referral: second account on the same phone rejected', twin.status === 422 && twin.json.error === 'own_code', twin);

const fBiz = uuid();
await call('POST', '/v1/businesses/link', { id: fBiz, name: 'বন্ধুর দোকান', updated_at: t0 }, friend);
const txN = (n) => Array.from({ length: n }, () => ({ id: uuid(), type: 'SALE', total_paisa: 5000, paid_paisa: 5000, method: 'CASH', occurred_at: t0, created_at: t0, device_id: 'dev-ref-friend' }));
await call('POST', `/v1/businesses/${fBiz}/sync/push`, { device_id: 'dev-ref-friend', transactions: [...txN(3), ...txN(3).map((t) => ({ ...t, memo_id: fBiz }))] }, friend); // 4 entries: one memo counts once
const notYet = await call('GET', '/v1/referral', null, inviter);
check('referral: no reward before the friend is active', notYet.json.points === 0 && notYet.json.stats.pending === 1, notYet.json);
await call('POST', `/v1/businesses/${fBiz}/sync/push`, { device_id: 'dev-ref-friend', transactions: txN(1) }, friend);
const rewarded = await call('GET', '/v1/referral', null, inviter);
check('referral: inviter rewarded after 5 entries', rewarded.json.points === 100 && rewarded.json.stats.qualified === 1 && rewarded.json.stats.pending === 0, rewarded.json);
check('referral: reward paid once', (await call('GET', '/v1/referral', null, inviter)).json.points === 100);

const tooMuch = await call('POST', '/v1/referral/redeem', { option: 'pro_365' }, inviter);
check('redeem: not enough points', tooMuch.status === 422 && tooMuch.json.error === 'not_enough_points', tooMuch);
const redeemed = await call('POST', '/v1/referral/redeem', { option: 'pro_30' }, inviter);
const days = redeemed.json ? (redeemed.json.pro_until - Date.now()) / 86400000 : 0;
check('redeem: 100 points = 30 days Pro', redeemed.status === 200 && redeemed.json.points === 0 && redeemed.json.pro_active === true && days > 29.9 && days <= 30, redeemed.json);
const again2 = await call('POST', '/v1/referral/redeem', { option: 'pro_30' }, inviter);
check('redeem: balance cannot go negative', again2.status === 422 && again2.json.error === 'not_enough_points', again2);
const friendRedeem = await call('POST', '/v1/referral/redeem', { option: 'pro_30' }, friend);
check('redeem: welcome points alone are not enough', friendRedeem.status === 422, friendRedeem);
const badOption = await call('POST', '/v1/referral/redeem', { option: 'pro_forever' }, inviter);
check('redeem: unknown option', badOption.status === 422 && badOption.json.error === 'invalid_option', badOption);
const delFriend = await call('DELETE', '/v1/account', null, friend);
check('referral: deleting the invited account works', delFriend.status === 200, delFriend);

{
// Shared mess: code → request → the manager approves → everybody reads the same book, only the manager writes it.
const boss = await signup('manager', 'dev-mess-boss');
const rahim = await signup('rahim', 'dev-mess-rahim');
const stranger = await signup('stranger', 'dev-mess-other');
await call('PUT', '/v1/account/profile', { name: 'রহিম', phone: '01812345678' }, rahim);
ip = '192.0.2.8';
const mess = uuid(), bossParty = uuid(), listed = uuid();
const party = (id, name, extra = {}) => ({ id, type: 'CUSTOMER', name, phone: '01911111111', extra: JSON.stringify({ joined: 20000, ...extra }), created_at: t0, updated_at: t0, device_id: 'dev-mess-boss' });
const messBook = { id: mess, name: 'সবুজ মেস', kind: 'mess', owner_party: bossParty, updated_at: t0 };
const madeMess = await call('POST', '/v1/businesses/link', messBook, boss);
check('mess: created', madeMess.status === 201 && madeMess.json.kind === 'mess', madeMess);
const shopAfter = await call('POST', '/v1/businesses/link', { id: uuid(), name: 'নিজের খরচ', kind: 'personal', updated_at: t0 }, boss);
check('mess: another book is never merged into it', shopAfter.status === 201 && shopAfter.json.id !== mess, shopAfter);
const push = (body, tk) => call('POST', `/v1/businesses/${mess}/sync/push`, { device_id: 'dev-mess-boss', ...body }, tk);
const pullMess = (tk, cursors = {}) => call('POST', `/v1/businesses/${mess}/sync/pull`, { cursors }, tk);
const today = Math.floor((Date.now() + 6 * 3600e3) / 86400e3);
const bazar = { id: uuid(), type: 'EXPENSE', total_paisa: 50000, paid_paisa: 50000, category: 'bazar', split: 'meal', occurred_at: t0, created_at: t0, device_id: 'dev-mess-boss' };
const pushed1 = await push({ parties: [party(bossParty, 'ম্যানেজার', { phonePrivate: true }), party(listed, 'করিম')], transactions: [bazar],
  meals: [{ party_id: listed, day: today, slots: '1000,0,500', guests: '0,2,0', updated_at: t0, device_id: 'dev-mess-boss' },
    { party_id: listed, day: today, slots: '7', guests: '0', updated_at: t0, device_id: 'dev-mess-boss' }] }, boss);
check('mess: manager writes members, bazar, meals', pushed1.json.accepted?.parties === 2 && pushed1.json.accepted.meals === 1 && pushed1.json.rejected[0]?.id === `${listed}:${today}`, pushed1);
check('mess: strangers see nothing', (await call('GET', `/v1/mess/${mess}`, null, rahim)).status === 404);
const code1 = await call('PUT', `/v1/mess/${mess}/code`, { open: true }, boss);
const code = await call('PUT', `/v1/mess/${mess}/code`, { open: true }, boss);
check('mess: code and link', /^[A-Z2-9]{6}$/.test(code.json?.code) && code.json.share_url.endsWith(`referrer=mess%3D${code.json.code}`), code);
check('mess: old code stops working', (await call('POST', '/v1/mess/join', { code: code1.json.code }, rahim)).json.error === 'code_not_found');
const join = await call('POST', '/v1/mess/join', { code: code.json.code.toLowerCase() }, rahim);
check('mess: asking shows only the name', join.status === 200 && join.json.name === 'সবুজ মেস' && Object.keys(join.json).length === 1, join);
check('mess: no access before approval', (await pullMess(rahim)).status === 404);
const waiting = await call('GET', '/v1/mess/requests', null, rahim);
check('mess: my request is listed', waiting.json.requests?.length === 1 && waiting.json.requests[0].name === 'সবুজ মেস', waiting);
await call('POST', '/v1/mess/join', { code: code.json.code }, stranger);
const seenBoss = await call('GET', `/v1/mess/${mess}`, null, boss);
const reqOf = (name) => seenBoss.json.requests.find((r) => r.name === name)?.id;
check('mess: manager sees who asks', seenBoss.json.requests.length === 2 && !!reqOf('রহিম') && seenBoss.json.party_id === bossParty, seenBoss);
check('mess: nobody approves themselves', (await call('POST', `/v1/mess/requests/${reqOf('রহিম')}/approve`, {}, rahim)).status === 404);
const ok1 = await call('POST', `/v1/mess/requests/${reqOf('রহিম')}/approve`, { party_id: listed }, boss);
check('mess: matched to the listed member', ok1.status === 200 && ok1.json.party_id === listed, ok1);
const taken = await call('POST', `/v1/mess/requests/${reqOf(null)}/approve`, { party_id: listed }, boss);
check('mess: one account per member', taken.status === 409 && taken.json.error === 'member_taken', taken);
const ok2 = await call('POST', `/v1/mess/requests/${reqOf(null)}/approve`, {}, boss);
const other = ok2.json?.party_id;
check('mess: approved as a new member', ok2.status === 200 && !!other, ok2);
const book = await pullMess(rahim);
check('mess: a member reads the whole mess', book.json.parties?.length === 3 && book.json.transactions.length === 1 && book.json.transactions[0].author === bossParty
  && book.json.transactions[0].split === 'meal' && book.json.meals[0]?.slots === '1000,0,500' && book.json.role === 'viewer' && book.json.party_id === listed, book.json);
check('mess: a private number is only for the manager', book.json.parties.find((p) => p.id === bossParty).phone === null && book.json.parties.find((p) => p.id === listed).phone === '01911111111', book.json.parties);
check('mess: a member cannot write the book', (await push({ transactions: [{ ...bazar, id: uuid() }] }, rahim)).status === 403);
await call('PUT', `/v1/mess/${mess}/me`, { phone_private: true }, rahim);
const hid = await pullMess(stranger), hidBoss = await pullMess(boss), hidMe = await pullMess(rahim);
const phoneIn = (r) => r.json.parties.find((p) => p.id === listed).phone;
check('mess: number hidden from members, not from the manager or oneself', phoneIn(hid) === null && phoneIn(hidBoss) && phoneIn(hidMe), [phoneIn(hid), phoneIn(hidBoss), phoneIn(hidMe)]);
check('mess: phones fetch the changed member again', (await pullMess(boss, book.json.cursors)).json.parties.length === 1);
const eat = (day) => call('POST', `/v1/mess/${mess}/meals`, { device_id: 'dev-mess-rahim', meals: [{ day, slots: '0,0,0', guests: '0,0,0' }] }, rahim);
const off = await eat(today + 3);
const late = await eat(today);
check('mess: own meals off, but not after the cutoff', off.status === 200 && late.status === 422 && late.json.error === 'too_late', { off, late });
check('mess: own meal reaches everyone', (await pullMess(boss)).json.meals.some((m) => m.party_id === listed && m.day === today + 3 && m.slots === '0,0,0' && m.author === listed));
const prop = { id: uuid(), kind: 'bazar', total_paisa: 30000, occurred_at: t0, device_id: 'dev-mess-rahim', note: 'মাছ' };
const dep = { id: uuid(), kind: 'deposit', total_paisa: 100000, method: 'BKASH', occurred_at: t0, device_id: 'dev-mess-rahim' };
await call('POST', `/v1/mess/${mess}/proposals`, prop, rahim);
await call('POST', `/v1/mess/${mess}/proposals`, dep, rahim);
check('mess: other members do not see a proposal', (await call('GET', `/v1/mess/${mess}`, null, stranger)).json.proposals.length === 0);
check('mess: members cannot approve', (await call('POST', `/v1/mess/${mess}/proposals/${dep.id}/approve`, {}, rahim)).status === 403);
for (const p of [prop, dep, dep]) await call('POST', `/v1/mess/${mess}/proposals/${p.id}/approve`, {}, boss);
const led = (await pullMess(boss)).json.transactions;
const gotDep = led.filter((x) => x.id === dep.id), gotBazar = led.find((x) => x.id === prop.id);
check('mess: approved entries are in the ledger once', gotDep.length === 1 && gotDep[0].type === 'PAYMENT_IN' && gotDep[0].party_id === listed && gotDep[0].method === 'BKASH'
  && gotBazar?.member === listed && gotBazar.split === 'meal' && gotBazar.author === listed && (await call('GET', `/v1/mess/${mess}`, null, boss)).json.proposals.length === 0, led);
await call('PUT', `/v1/mess/${mess}/members/${other}`, { role: 'cashier' }, boss);
const mine = { ...bazar, id: uuid() };
const undo = (x) => ({ ...x, id: uuid(), total_paisa: -x.total_paisa, paid_paisa: -x.paid_paisa, reversal_of: x.id });
await push({ transactions: [mine] }, stranger);
const asst = await push({ parties: [party(uuid(), 'x')], transactions: [undo(bazar), undo(mine)] }, stranger);
check('mess: the assistant writes money, not members or others\' entries', asst.json.accepted?.transactions === 1 && asst.json.accepted.parties === 0 && asst.json.rejected.length === 2, asst);
check('mess: the manager cannot just leave', (await call('DELETE', `/v1/mess/${mess}/members/${bossParty}`, null, boss)).json.error === 'manager_must_transfer');
check('mess: a member cannot remove others', (await call('DELETE', `/v1/mess/${mess}/members/${other}`, null, rahim)).status === 403);
await call('PUT', `/v1/mess/${mess}/members/${listed}`, { role: 'owner' }, boss);
check('mess: handed over', (await pullMess(rahim)).json.role === 'owner' && (await pullMess(boss)).json.role === 'viewer' && (await push({}, boss)).status === 403);
const reported = await call('POST', `/v1/mess/${mess}/report`, { message: 'খারাপ কথা লিখেছে' }, boss);
check('mess: report goes to the support inbox', reported.status === 200 && (await call('GET', '/v1/admin/support', null, ADMIN)).json.messages[0].source === 'mess_report', reported);
await call('DELETE', `/v1/mess/${mess}/members/${other}`, null, rahim);
check('mess: removed members lose access at once', (await pullMess(stranger)).status === 404);
await call('DELETE', '/v1/account', null, stranger);
await call('DELETE', '/v1/account', null, boss);
const left = (await pullMess(rahim)).json.parties;
check('mess: deleted accounts become former members', [other, bossParty].every((id) => left.find((p) => p.id === id).name === 'প্রাক্তন সদস্য' && left.find((p) => p.id === id).phone === null && JSON.parse(left.find((p) => p.id === id).extra).left === today), left);
const exp2 = await call('GET', '/v1/account/export', null, rahim);
check('mess: in the export of its manager', exp2.json.data?.some((d) => d.business.id === mess && d.meals.length === 2), exp2.json?.data?.length);
await call('DELETE', '/v1/account', null, rahim);
const guess = await signup('guesser', 'dev-mess-guess');
let lastTry;
for (let i = 0; i < 11; i++) lastTry = await call('POST', '/v1/mess/join', { code: 'ZZZZZZ' }, guess);
check('mess: guessing codes is stopped', lastTry.status === 429 && lastTry.json.error === 'too_many_tries', lastTry);
ip = null;
}

{
// Connected ledger: the shop makes a code for one customer; the customer sees only their own account.
const shop = await signup('shop', 'dev-khata-shop');
const karim = await signup('karim', 'dev-khata-karim');
const other = await signup('other', 'dev-khata-other');
await call('PUT', '/v1/account/profile', { name: 'করিম', phone: '01812345679' }, karim);
ip = '192.0.2.9';
const book = uuid(), cust = uuid(), second = uuid(), item = uuid();
const dev = 'dev-khata-shop';
await call('POST', '/v1/businesses/link', { id: book, name: 'মা স্টোর', phone: '01711111111', updated_at: t0 }, shop);
const party = (id, name, opening) => ({ id, type: 'CUSTOMER', name, note: 'গোপন', opening_balance_paisa: opening, created_at: t0, updated_at: t0, device_id: dev });
const tx = (o) => ({ id: uuid(), party_id: cust, occurred_at: t0, created_at: t0, device_id: dev, ...o });
const wrongSale = tx({ type: 'SALE', total_paisa: 9900, paid_paisa: 0 });
const pushed = await call('POST', `/v1/businesses/${book}/sync/push`, { device_id: dev,
  parties: [party(cust, 'করিম (বাকি দেয় না)', 10000), party(second, 'সালাম', 777)],
  products: [{ id: item, name: 'চাল', unit: 'kg', sale_price_paisa: 6000, purchase_price_paisa: 5000, created_at: t0, updated_at: t0, device_id: dev }],
  transactions: [
    tx({ type: 'SALE', product_id: item, qty_milli: 5000, rate_paisa: 6000, unit_cost_paisa: 5000, total_paisa: 30000, paid_paisa: 5000, note: 'গোপন', occurred_at: t0 - 2 }),
    tx({ type: 'PAYMENT_IN', total_paisa: 12000, paid_paisa: 12000, occurred_at: t0 - 1 }),
    wrongSale, { ...wrongSale, id: uuid(), total_paisa: -9900, reversal_of: wrongSale.id },
    tx({ type: 'SALE', party_id: second, total_paisa: 55500, paid_paisa: 0 }),
  ] }, shop);
check('khata: shop has its book', pushed.json.accepted?.transactions === 5, pushed);
const at = `/v1/shared/party/${book}/${cust}`;
check('khata: not shared at first', (await call('GET', at, null, shop)).json.id === null);
check('khata: only the owner shares', (await call('PUT', at, {}, karim)).json.error === 'party_not_found');
const first = await call('PUT', at, {}, shop);
const made = await call('PUT', at, {}, shop);
check('khata: code and link', /^[A-Z2-9]{6}$/.test(made.json?.code) && made.json.share_url.endsWith(`referrer=khata%3D${made.json.code}`), made);
check('khata: old code stops working', (await call('POST', '/v1/shared/join', { code: first.json.code }, karim)).json.error === 'code_not_found');
check('khata: not my own', (await call('POST', '/v1/shared/join', { code: made.json.code }, shop)).json.error === 'own_ledger');
const joined = await call('POST', '/v1/shared/join', { code: made.json.code.toLowerCase() }, karim);
check('khata: customer agrees with the code', joined.status === 200 && joined.json.name === 'মা স্টোর', joined);
check('khata: a code works once', (await call('POST', '/v1/shared/join', { code: made.json.code }, other)).json.error === 'code_not_found');
const who = await call('GET', at, null, shop);
check('khata: the shop sees who', who.json.name === 'করিম' && who.json.code === null && who.json.joined_at > 0, who);
check('khata: no new code while connected', (await call('PUT', at, {}, shop)).json.error === 'already_shared');
const list = await call('GET', '/v1/shared', null, karim);
check('khata: balance with opening, payment and cancelled entry', list.json.ledgers?.length === 1 && list.json.ledgers[0].balance_paisa === 23000, list);
const mine = await call('GET', `/v1/shared/${joined.json.id}`, null, karim);
check('khata: own entries only', mine.json.entries?.length === 3 && mine.json.balance_paisa === 23000 && mine.json.entries.filter((e) => e.cancelled).length === 1
  && mine.json.entries[2].product === 'চাল' && mine.json.entries[2].delta_paisa === 25000, mine);
check('khata: notes, buying price and the shop\'s name for me stay private', !/গোপন|cost|rate|note|বাকি দেয়|সালাম/.test(JSON.stringify(mine.json)), mine);
check('khata: the lines add up to the balance', mine.json.opening_paisa + mine.json.entries.filter((e) => !e.cancelled).reduce((n, e) => n + e.delta_paisa, 0) === 23000, mine);
check('khata: nobody else reads it', (await call('GET', `/v1/shared/${joined.json.id}`, null, other)).status === 404 && (await call('GET', `/v1/shared/${joined.json.id}`, null, shop)).status === 404);
await call('DELETE', `/v1/shared/${joined.json.id}`, null, other);
check('khata: a stranger cannot end it', (await call('GET', '/v1/shared', null, karim)).json.ledgers.length === 1);
check('khata: in the export', (await call('GET', '/v1/account/export', null, karim)).json.connected_ledgers?.[0]?.book === 'মা স্টোর');
await call('DELETE', `/v1/shared/${joined.json.id}`, null, shop);
check('khata: ended by the shop', (await call('GET', `/v1/shared/${joined.json.id}`, null, karim)).status === 404 && (await call('GET', at, null, shop)).json.id === null);
const againCode = await call('PUT', at, {}, shop);
await call('POST', '/v1/shared/join', { code: againCode.json.code }, karim);
await call('DELETE', '/v1/account', null, karim);
const freed = await call('GET', at, null, shop);
check('khata: a deleted account sees nothing more', freed.json.id === null, freed);
const third = await call('PUT', at, {}, shop);
await call('POST', '/v1/shared/join', { code: third.json.code }, other);
await call('DELETE', '/v1/account', null, shop);
check('khata: gone with the shop', (await call('GET', '/v1/shared', null, other)).json.ledgers?.length === 0);
ip = null;
}

// Refresh rotation. The phone may lose the response on a bad network and retry with the token it still has:
// that must work until the new tokens are used, and must count as theft afterwards.
const r1 = await call('POST', '/v1/auth/refresh', { refresh_token: refresh });
check('refresh works', r1.status === 200 && r1.json.refresh_token !== refresh, r1);
const retry = await call('POST', '/v1/auth/refresh', { refresh_token: refresh });
check('refresh: retry after a lost response works', retry.status === 200 && retry.json.refresh_token !== r1.json.refresh_token, retry);
const usable = await call('GET', '/v1/account', null, retry.json.access_token);
check('refresh: tokens from the retry work', usable.status === 200, usable);
const parallel = await Promise.all([1, 2].map(() => call('POST', '/v1/auth/refresh', { refresh_token: retry.json.refresh_token })));
check('refresh: two requests at once do not end the session', parallel.every((r) => r.status === 200), parallel);
const seen = await Promise.all(parallel.map((r) => call('GET', '/v1/account', null, r.json?.access_token)));
check('refresh: session alive after two requests at once', seen.every((r) => r.status === 200), seen);
const replay = await call('POST', '/v1/auth/refresh', { refresh_token: retry.json.refresh_token });
check('old refresh token rejected once the new tokens are used', replay.status === 401, replay);
const afterReuse = await call('GET', '/v1/account', null, parallel[0].json?.access_token);
check('session revoked after reuse', afterReuse.status === 401, afterReuse);

// Fresh login for deletion test
await new Promise((r) => setTimeout(r, 10));
const contact = await call('POST', '/v1/public/contact', { name: 'Test', subject: 'Hello', message: 'This is a test message', source: 'e2e' });
check('contact form', contact.status === 200 && contact.json.ok, contact);

const leadsNoAuth = await call('GET', '/v1/admin/leads');
check('admin needs token', leadsNoAuth.status === 401 || leadsNoAuth.status === 404, leadsNoAuth);
const leads = await call('GET', '/v1/admin/leads', null, ADMIN);
check('admin leads list', leads.status === 200 && leads.json.leads.some((l) => l.email === email && l.shop_name === 'করিম স্টোর'), leads.json?.count);

const v2token = v2.json.access_token;
const usageBody = {
  app_version: '1.2.0', kind: 'shop', events: { active_day: 1, save_sale: 3 },
  crash: { app_version: '1.1.0', android: 34, trace: 'java.lang.IllegalStateException\n  at a.b.c(SourceFile:1)' },
};
const usageNoAuth = await call('POST', '/v1/usage', usageBody);
check('usage totals need a signed-in app', usageNoAuth.status === 401, usageNoAuth);
const usage = [await call('POST', '/v1/usage', usageBody, v2token), await call('POST', '/v1/usage', usageBody, v2token)];
check('usage totals accepted', usage.every((r) => r.status === 200 && r.json.ok), usage);
const usageTyped = await call('POST', '/v1/usage', { ...usageBody, events: { 'রহিম 500': 1 } }, v2token);
check('usage names cannot be free text', usageTyped.status === 422, usageTyped);
const report = await call('GET', '/v1/admin/usage?days=2', null, ADMIN);
check('usage report adds up', report.json?.events?.find((e) => e.name === 'save_sale' && e.kind === 'shop')?.count >= 6
  && report.json.crashes[0].count >= 2 && report.json.active_per_day.length === 1, report);
const exp = await call('GET', '/v1/account/export', null, v2token);
check('export works', exp.status === 200 && exp.json.format === 'hisabbondhu-export', exp);
const del = await call('DELETE', '/v1/account', null, v2token);
check('delete account', del.status === 200 && del.json.ok, del);
const afterDel = await call('GET', '/v1/account', null, v2token);
check('token dead after deletion', afterDel.status === 401, afterDel);

console.log(failures ? `\n${failures} check(s) failed` : '\nAll e2e checks passed');
process.exit(failures ? 1 : 0);
