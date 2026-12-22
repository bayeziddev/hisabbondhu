import { readFileSync } from 'node:fs';
import { RECV_DELTA } from '../src/lib/shared';
import { describe, expect, it } from 'vitest';
import { randomOtp, safeEqual, sha256Hex, signJwt, verifyJwt } from '../src/lib/crypto';
import { maskPhone, normalizeBdPhone } from '../src/lib/phone';
import { maskEmail, normalizeEmail } from '../src/lib/email';
import { businessSchema, contactSchema, partySchema, txSchema, usageSchema } from '../src/lib/validate';
import { CODE_RE, REFERRAL, generateCode, minAgeMs, normalizeCode, redeemEnabled, shareUrl } from '../src/lib/referral';
import { REFRESH_RETRY_MS, classifyRefresh, provesDelivery } from '../src/lib/sessions';
import type { Env } from '../src/env';

describe('usage totals', () => {
  const ok = { app_version: '1.2.0', kind: 'personal', events: { active_day: 1 } };
  it('accepts fixed names only, never typed text', () => {
    expect(usageSchema.safeParse(ok).success).toBe(true);
    expect(usageSchema.safeParse({ ...ok, events: {} }).success).toBe(true);
    for (const events of [{ 'Karim 01712345678': 1 }, { save_sale: 0 }, { save_sale: 1.5 }]) {
      expect(usageSchema.safeParse({ ...ok, events }).success).toBe(false);
    }
    const many = Object.fromEntries(Array.from({ length: 81 }, (_, i) => [`e_${'x'.repeat(i % 30)}_${'y'.repeat(Math.floor(i / 30) + 1)}`, 1]));
    expect(usageSchema.safeParse({ ...ok, events: many }).success).toBe(false);
  });
});

describe('phone', () => {
  it('normalises Bangladeshi numbers', () => {
    expect(normalizeBdPhone('01712345678')).toBe('+8801712345678');
    expect(normalizeBdPhone('+880 1712-345678')).toBe('+8801712345678');
    expect(normalizeBdPhone('০১৭১২৩৪৫৬৭৮')).toBe('+8801712345678');
    expect(normalizeBdPhone('01212345678')).toBeNull();
    expect(normalizeBdPhone(42)).toBeNull();
    expect(maskPhone('+8801712345678')).toBe('+88017•••••678');
  });
});

describe('email', () => {
  it('normalises and validates emails', () => {
    expect(normalizeEmail('  Shop.Owner@Gmail.COM ')).toBe('shop.owner@gmail.com');
    expect(normalizeEmail('no-at-sign')).toBeNull();
    expect(normalizeEmail('a@b')).toBeNull();
    expect(normalizeEmail('a b@c.com')).toBeNull();
    expect(normalizeEmail(5)).toBeNull();
    expect(maskEmail('karim@example.com')).toBe('ka•••@example.com');
  });
});

describe('crypto', () => {
  const secret = 'test-secret-that-is-long-enough-123456';
  it('signs and verifies JWT', async () => {
    const t = await signJwt('user-1', 'sess-1', secret, 60);
    const p = await verifyJwt(t, secret);
    expect(p?.sub).toBe('user-1');
    expect(p?.sid).toBe('sess-1');
  });
  it('rejects tampered, wrong-key and expired tokens', async () => {
    const t = await signJwt('user-1', 'sess-1', secret, 60);
    const [h, p, s] = t.split('.');
    const forged = JSON.parse(Buffer.from(p.replace(/-/g, '+').replace(/_/g, '/'), 'base64').toString());
    forged.sub = 'attacker';
    const fp = Buffer.from(JSON.stringify(forged)).toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    expect(await verifyJwt(`${h}.${fp}.${s}`, secret)).toBeNull();
    expect(await verifyJwt(t, 'another-secret-value-000000000000')).toBeNull();
    const old = await signJwt('u', 's', secret, 60, Date.now() - 3600_000);
    expect(await verifyJwt(old, secret)).toBeNull();
    expect(await verifyJwt('garbage', secret)).toBeNull();
  });
  it('makes 6-digit OTPs', () => {
    for (let i = 0; i < 200; i++) expect(randomOtp()).toMatch(/^\d{6}$/);
  });
  it('hashes and compares', async () => {
    const a = await sha256Hex('abc');
    expect(a).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
    expect(safeEqual(a, a)).toBe(true);
    expect(safeEqual(a, a.replace('b', 'c'))).toBe(false);
    expect(safeEqual('a', 'ab')).toBe(false);
  });
});

const base = {
  id: '3f2b6c1e-1111-4222-8333-944455556666',
  device_id: 'device-0001-abcd',
  occurred_at: 1_790_000_000_000,
  created_at: 1_790_000_000_000,
};

describe('ledger validation', () => {
  it('accepts a credit sale', () => {
    expect(txSchema.safeParse({ ...base, type: 'SALE', total_paisa: 125000, paid_paisa: 75000, party_id: 'party-0001-abcd' }).success).toBe(true);
  });
  it('rejects paid > total and non-positive totals', () => {
    expect(txSchema.safeParse({ ...base, type: 'SALE', total_paisa: 100, paid_paisa: 200 }).success).toBe(false);
    expect(txSchema.safeParse({ ...base, type: 'EXPENSE', total_paisa: 0, paid_paisa: 0 }).success).toBe(false);
  });
  it('requires a party for payments', () => {
    expect(txSchema.safeParse({ ...base, type: 'PAYMENT_IN', total_paisa: 100, paid_paisa: 100 }).success).toBe(false);
  });
  it('accepts reversal rows with negated amounts', () => {
    expect(txSchema.safeParse({
      ...base, type: 'SALE', total_paisa: -125000, paid_paisa: -75000, reversal_of: 'orig-0001-abcd',
    }).success).toBe(true);
  });
  it('accepts stock adjustments with zero money', () => {
    expect(txSchema.safeParse({ ...base, type: 'STOCK_ADJUST', total_paisa: 0, paid_paisa: 0, product_id: 'prod-0001-abcd', qty_milli: -2000 }).success).toBe(true);
  });
  it('rejects unknown types and SQL-ish ids', () => {
    expect(txSchema.safeParse({ ...base, type: 'DROP', total_paisa: 1, paid_paisa: 1 }).success).toBe(false);
    expect(txSchema.safeParse({ ...base, id: "x'; DROP TABLE users; --", type: 'SALE', total_paisa: 1, paid_paisa: 1 }).success).toBe(false);
  });
  it('keeps who a personal expense was for', () => {
    const spent = { ...base, type: 'EXPENSE', total_paisa: 50000, paid_paisa: 50000, category: 'ছাদ বাগান', member: 'spouse' };
    const r = txSchema.safeParse(spent);
    expect(r.success && r.data.member).toBe('spouse');
    expect(txSchema.safeParse({ ...spent, member: 'x'.repeat(41) }).success).toBe(false);
    const old = txSchema.safeParse({ ...spent, member: undefined });
    expect(old.success && old.data.member).toBeNull();
  });
  it('validates the book kind and config', () => {
    const biz = { id: base.id, name: 'বাসা', updated_at: base.created_at };
    const old = businessSchema.safeParse(biz);
    expect(old.success && [old.data.kind, old.data.config]).toEqual([null, null]); // null = keep what is stored
    expect(businessSchema.safeParse({ ...biz, kind: 'personal', config: '{"members":["রিনা"]}' }).success).toBe(true);
    expect(businessSchema.safeParse({ ...biz, kind: 'bank' }).success).toBe(false);
    for (const config of ['[]', 'null', '{', '"x"', JSON.stringify({ a: 'x'.repeat(20_000) })]) {
      expect(businessSchema.safeParse({ ...biz, config }).success).toBe(false);
    }
  });
  it('validates parties', () => {
    expect(partySchema.safeParse({ ...base, type: 'CUSTOMER', name: 'করিম ভাই', updated_at: base.created_at }).success).toBe(true);
    expect(partySchema.safeParse({ ...base, type: 'CUSTOMER', name: '', updated_at: base.created_at }).success).toBe(false);
  });
  it('contact form honeypot + limits', () => {
    expect(contactSchema.safeParse({ name: 'A', subject: 'Hi', message: 'Hello there' }).success).toBe(true);
    expect(contactSchema.safeParse({ name: 'A', subject: 'Hi', message: 'no' }).success).toBe(false);
  });
});

describe('referral', () => {
  it('codes are 6 unambiguous characters', () => {
    const seen = new Set<string>();
    for (let i = 0; i < 2000; i++) {
      const c = generateCode();
      expect(c).toMatch(CODE_RE);
      expect(c).not.toMatch(/[01OI]/);
      seen.add(c);
    }
    expect(seen.size).toBeGreaterThan(1990); // 32^6 ≈ 1.07 billion codes, collisions are rare
  });
  it('normalises what people type', () => {
    expect(normalizeCode(' k7m-2qx ')).toBe('K7M2QX');
    expect(normalizeCode('K7M 2QX')).toBe('K7M2QX');
    expect(normalizeCode('K7M2Q0')).toBeNull(); // 0 is never used
    expect(normalizeCode('K7M2Q')).toBeNull();
    expect(normalizeCode('K7M2QXX')).toBeNull();
  });
  it('share link carries the code to the Play install referrer', () => {
    expect(shareUrl('K7M2QX')).toBe('https://play.google.com/store/apps/details?id=com.hisabbondhu.myapp&referrer=ref%3DK7M2QX');
  });
  it('minimum account age and redeem switch come from config', () => {
    const env = (vars: Record<string, string>) => vars as unknown as Env;
    expect(minAgeMs(env({}))).toBe(24 * 3600_000);
    expect(minAgeMs(env({ REFERRAL_MIN_AGE_HOURS: '0' }))).toBe(0);
    expect(minAgeMs(env({ REFERRAL_MIN_AGE_HOURS: 'x' }))).toBe(24 * 3600_000);
    expect(redeemEnabled(env({}))).toBe(false);
    expect(redeemEnabled(env({ REFERRAL_REDEEM_ENABLED: 'true' }))).toBe(true);
  });
  it('redeem options cost what the rules say', () => {
    expect(REFERRAL.redeemOptions.map((o) => [o.id, o.points, o.days])).toEqual([['pro_30', 100, 30], ['pro_365', 1000, 365]]);
  });
});

describe('refresh token rotation', () => {
  const rotated = 1_800_000_000_500;
  const s = { refresh_hash: 'new1', prev_refresh_hash: 'old1', rotated_at: rotated };

  it('accepts the previous token until the new one was used', () => {
    expect(classifyRefresh('new1', s, rotated)).toBe('current');
    expect(classifyRefresh('old1', s, rotated + 3 * 3600_000)).toBe('retry');
    expect(classifyRefresh('old1', s, rotated + REFRESH_RETRY_MS + 1)).toBe('reused');
    expect(classifyRefresh('old1', { ...s, prev_refresh_hash: null }, rotated)).toBe('reused');
    expect(classifyRefresh('xxxx', s, rotated)).toBe('reused');
  });

  it('knows when the phone received the new tokens', () => {
    expect(provesDelivery(1_800_000_000, s)).toBe(true);
    expect(provesDelivery(1_799_999_999, s)).toBe(false);
    expect(provesDelivery(1_800_000_000, { ...s, prev_refresh_hash: null })).toBe(false);
  });
});

describe('connected ledger', () => {
  it('counts a balance with the same rule as the app', () => {
    const dao = readFileSync(new URL('../../android/app/src/main/java/com/hisabbondhu/app/data/local/LedgerDao.kt', import.meta.url), 'utf8');
    const app = /const val RECV_DELTA = ([\s\S]*?)\n\n/.exec(dao)![1].replace(/"\s*\+\s*"|"/g, '');
    const plain = (sql: string) => sql.replace(/[A-Z](?=[a-z])/g, (l) => '_' + l.toLowerCase()).replace(/\s+/g, '');
    expect(plain(RECV_DELTA)).toBe(plain(app));
  });
});
