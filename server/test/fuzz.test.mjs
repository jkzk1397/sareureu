import assert from 'node:assert/strict';
import { test } from 'node:test';
import { testServer } from './helpers.mjs';

// 서버 퍼징: 씨앗을 고정한 무작위 요청(이상한 몸통·경로·메서드·사용자)을 수천 번 보내고,
// 어떤 요청에도 5xx나 깨진 JSON을 돌려주지 않는지, 초대 페이지가 넣은 글자를 그대로 HTML로 내보내지 않는지 본다.
const now = Date.parse('2026-11-30T12:00:00.000Z');

function rng(seed) {
    let s = seed >>> 0;
    return () => {
        s = (s + 0x6d2b79f5) >>> 0;
        let t = s;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
}

const pick = (r, list) => list[Math.floor(r() * list.length)];
const junkStrings = ['', ' ', '가'.repeat(41), '<script>alert(1)</script>', '\u0000', '😀', 'a'.repeat(3000), '0', '-1',
    'ABCDEFGH', 'abcdefgh', '../../etc', '%00', 'null', 'true'];

function junkValue(r, depth = 0) {
    switch (Math.floor(r() * (depth > 1 ? 6 : 8))) {
        case 0: return pick(r, junkStrings);
        case 1: return Math.floor(r() * 2e9) - 1e9;
        case 2: return r() * 10 - 5;
        case 3: return r() < 0.5;
        case 4: return null;
        case 5: return pick(r, [Number.MAX_SAFE_INTEGER, -0, 1e308]);
        case 6: return Array.from({ length: Math.floor(r() * 3) }, () => junkValue(r, depth + 1));
        default: return junkObject(r, depth + 1);
    }
}

const keys = ['consentVersion', 'nickname', 'ageBand', 'occupation', 'watching', 'to', 'text', 'streakDays',
    'reductionRate', 'coverage', 'validDays', 'measuredAtMs', 'shortformMinutes', 'timeZone', 'reason', 'x'];

function junkObject(r, depth = 0) {
    const o = {};
    for (let i = Math.floor(r() * 5); i > 0; i--) o[pick(r, keys)] = junkValue(r, depth);
    return o;
}

const paths = ['/api/v1/sharing', '/api/v1/standing', '/api/v1/presence', '/api/v1/pokes', '/api/v1/friends',
    '/api/v1/invites', '/api/v1/friend-requests', '/api/v1/peers', '/api/v1/reports', '/api/v1/daily/2026-11-29',
    '/api/v1/daily/2026-13-40', '/api/v1/invites/ABCDEFGH/requests', '/api/v1/invites/zz/accept',
    '/api/v1/friends/00000000-0000-0000-0000-000000000000', '/api/v1/blocks/abc', '/api/v1/friend-requests/abc/accept',
    '/api/v1/nope', '/health', '/'];

test('무작위 요청 3,000개에 5xx·깨진 JSON이 없다', async (t) => {
    const { call } = await testServer(t, now);
    const r = rng(20261130);
    const users = ['alice', 'bob', 'carol', null];
    // 몇 명은 정상 동의부터 해 둬서 더 깊은 코드까지 들어가게 한다.
    for (const u of ['alice', 'bob']) await call('PUT', '/api/v1/sharing', u, { consentVersion: 2, nickname: u });
    for (let i = 0; i < 3000; i++) {
        const method = pick(r, ['GET', 'POST', 'PUT', 'DELETE', 'PATCH']);
        const path = pick(r, paths);
        const user = pick(r, users);
        const body = method === 'GET' || r() < 0.15 ? undefined : (r() < 0.8 ? junkObject(r) : junkValue(r));
        let res;
        try {
            res = await call(method, path, user, body);
        } catch (e) {
            assert.fail(`#${i} ${method} ${path} 응답을 읽지 못함: ${e.message}`);
        }
        assert.ok(res.status < 500, `#${i} ${method} ${path} user=${user} body=${JSON.stringify(body)?.slice(0, 200)} → ${res.status} ${JSON.stringify(res.body)}`);
    }
});

test('초대 페이지는 어떤 코드 글자도 그대로 HTML에 넣지 않는다', async (t) => {
    const { worker, env } = await testServer(t, now);
    const r = rng(7);
    const chars = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789abcxyz01IOL<>"\'&';
    for (let i = 0; i < 1000; i++) {
        const code = Array.from({ length: 1 + Math.floor(r() * 16) }, () => pick(r, [...chars])).join('');
        const res = await worker.fetch(new Request(`https://worker.example/invite/${encodeURIComponent(code)}`), env);
        assert.ok(res.status < 500, `${code} → ${res.status}`);
        const html = await res.text();
        // 페이지를 주는 것은 글자·숫자로만 된 코드뿐이고, 스크립트는 우리 것 하나를 넘지 않는다.
        if (res.status === 200) assert.match(code, /^[A-Za-z0-9]+$/, `글자·숫자가 아닌 코드에 페이지: ${code}`);
        assert.ok((html.match(/<script/g) ?? []).length <= 1, `스크립트가 늘어남: ${code}`);
        if (code.length >= 2 && /[<>"'&]/.test(code)) assert.ok(!html.includes(code), `이스케이프 안 됨: ${code}`);
    }
});
