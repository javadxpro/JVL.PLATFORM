'use strict';

/**
 * تاریخچهٔ تماس.
 *
 * دو قاعدهٔ اصلی که اینجا قفل می‌شوند:
 *   ۱) یک تماس یک ردیف است — فقط تماس‌گیرنده ثبت می‌کند.
 *   ۲) یک ردیف از دو زاویه خوانده می‌شود: «از دست رفته» برای گیرنده و
 *      «لغو شده» برای تماس‌گیرنده، از همان داده. این را نمی‌شود با دو ردیف
 *      انجام داد، چون آن‌وقت پاک‌کردنِ یکی، آن یکی را یتیم می‌کرد.
 */

const test = require('node:test');
const assert = require('node:assert/strict');
const { startTestServer } = require('./helpers');

let srv, caller, callee, third;

test.before(async () => {
    srv = await startTestServer();
    caller = srv.client();
    callee = srv.client();
    third = srv.client();
    await caller.register('callcaller', 'pass123');
    await caller.login('callcaller', 'pass123');
    await callee.register('callcallee', 'pass123');
    await callee.login('callcallee', 'pass123');
    await third.register('callthird', 'pass123');
    await third.login('callthird', 'pass123');
});

test.after(async () => { if (srv) await srv.close(); });

async function logCall(who, body) {
    const r = await who.post('/log_call', body);
    assert.equal(r.status, 200, JSON.stringify(r.body));
    return r.body.call;
}

/* ───────── ثبت ───────── */

test('تماسِ پاسخ‌داده‌شده با مدت ثبت می‌شود', async () => {
    const c = await logCall(caller, { peer_id: callee.user.id, kind: 'audio', duration_sec: 95 });
    /* پاسخ، ردیفِ خودم را می‌دهد: من viewer هستم و طرف مقابل peer */
    assert.equal(c.viewer_id, caller.user.id);
    assert.equal(c.peer_id, callee.user.id);
    assert.equal(c.direction, 'out');
    assert.equal(c.kind, 'audio');
    assert.equal(c.duration_sec, 95);
    /* تماسی که مدت دارد به‌تعریف پاسخ داده شده، حتی اگر status نفرستند */
    assert.equal(c.status, 'answered');

    /* و طرف مقابل هم ردیفِ خودش را دارد، با جهتِ برعکس */
    const theirs = (await callee.get('/call_history')).body[0];
    assert.equal(theirs.viewer_id, callee.user.id);
    assert.equal(theirs.peer_id, caller.user.id);
    assert.equal(theirs.direction, 'in');
    assert.equal(theirs.duration_sec, 95);
});

test('تماسِ تصویری با status صریح ثبت می‌شود', async () => {
    const c = await logCall(caller, { peer_id: callee.user.id, kind: 'video', status: 'rejected' });
    assert.equal(c.kind, 'video');
    assert.equal(c.status, 'rejected');
});

test('status ناشناخته رد نمی‌شود؛ «بی‌پاسخ» می‌شود و برای هر زاویه اسمِ خودش را می‌گیرد', async () => {
    const c = await logCall(caller, { peer_id: callee.user.id, status: 'هرچی' });
    /* برای کسی که زنگ زده، بی‌پاسخ یعنی «لغو شد» */
    assert.equal(c.status, 'cancelled');
    /* همان تماس برای گیرنده «از دست رفته» است */
    const theirs = (await callee.get('/call_history')).body[0];
    assert.equal(theirs.status, 'missed');
});

test('مدتِ پوچ محدود می‌شود، نه اینکه ذخیره شود', async () => {
    const c = await logCall(caller, { peer_id: callee.user.id, duration_sec: 999999999 });
    assert.ok(c.duration_sec <= 24 * 3600, `سقف ۲۴ ساعت: ${c.duration_sec}`);

    const negative = await logCall(caller, { peer_id: callee.user.id, duration_sec: -50 });
    assert.equal(negative.duration_sec, 0);
});

test('ورودی نامعتبر رد می‌شود', async () => {
    const noPeer = await caller.post('/log_call', { kind: 'audio' });
    assert.equal(noPeer.status, 400);

    const toSelf = await caller.post('/log_call', { peer_id: caller.user.id });
    assert.equal(toSelf.status, 400);

    const ghost = await caller.post('/log_call', { peer_id: 999999 });
    assert.equal(ghost.status, 404);
});

/* ───────── زاویهٔ دید ───────── */

test('یک ردیف، دو زاویه: missed برای گیرنده و cancelled برای تماس‌گیرنده', async () => {
    const before = (await caller.get('/call_history')).body.length;
    await logCall(caller, { peer_id: callee.user.id, kind: 'video', status: 'missed' });

    const mine = (await caller.get('/call_history')).body;
    assert.equal(mine.length, before + 1);
    const row = mine[0];
    assert.equal(row.direction, 'out');
    assert.equal(row.status, 'cancelled', 'خروجیِ بی‌پاسخ از دیدِ من «لغو شده» است');
    assert.equal(row.peer_id, callee.user.id);

    const theirs = (await callee.get('/call_history')).body[0];
    assert.equal(theirs.direction, 'in');
    assert.equal(theirs.status, 'missed', 'همان ردیف برای گیرنده «از دست رفته» است');
    assert.equal(theirs.peer_id, caller.user.id);
});

test('نام و آواتارِ طرف مقابل در پاسخ هست', async () => {
    const row = (await caller.get('/call_history')).body[0];
    assert.ok(row.peer_name, 'peer_name باید پر باشد');
    assert.ok('peer_avatar' in row);
    assert.ok('peer_username' in row);
});

/* ───────── فیلتر و پاک‌کردن ───────── */

test('?peer= فقط گفتگو با همان نفر را می‌دهد', async () => {
    await logCall(caller, { peer_id: third.user.id, kind: 'audio', status: 'answered', duration_sec: 10 });

    const withThird = await caller.get(`/call_history?peer=${third.user.id}`);
    assert.ok(withThird.body.length >= 1);
    assert.ok(withThird.body.every(c =>
        c.peer_id === third.user.id), 'هیچ ردیفی از نفر دیگر نباید بیاید');

    const nobody = await caller.get('/call_history?peer=999999');
    assert.deepEqual(nobody.body, []);
});

test('limit سقف تعداد را رعایت می‌کند', async () => {
    const r = await caller.get('/call_history?limit=2');
    assert.ok(r.body.length <= 2, `باید حداکثر ۲ ردیف باشد، شد ${r.body.length}`);
});

test('تازه‌ترین اول است', async () => {
    const rows = (await caller.get('/call_history')).body;
    for (let i = 1; i < rows.length; i++) {
        assert.ok(rows[i - 1].created_at >= rows[i].created_at, 'ترتیب باید نزولی باشد');
    }
});

test('حذف یک مورد فقط روی همان اثر دارد', async () => {
    const rows = (await caller.get('/call_history')).body;
    const victim = rows[0];
    const r = await caller.del(`/call_history/${victim.id}`);
    assert.equal(r.status, 200);

    const after = (await caller.get('/call_history')).body;
    assert.ok(!after.some(c => c.id === victim.id), 'ردیف حذف‌شده نباید برگردد');

    /* حذفِ دوباره → ۴۰۴ */
    assert.equal((await caller.del(`/call_history/${victim.id}`)).status, 404);
});

test('نمی‌شود تاریخچهٔ دیگران را پاک کرد', async () => {
    const rows = (await callee.get('/call_history')).body;
    assert.ok(rows.length, 'گیرنده باید تاریخچه داشته باشد');
    const foreign = await third.del(`/call_history/${rows[0].id}`);
    assert.equal(foreign.status, 403);
});

test('پاک‌کردنِ همه فقط مالِ خودم را می‌برد', async () => {
    /* اول یک تماسِ تازه بین callee و third، تا ببینیم دست‌نخورده می‌ماند */
    await logCall(callee, { peer_id: third.user.id, kind: 'audio', status: 'answered', duration_sec: 5 });

    const beforeThird = (await third.get('/call_history')).body.length;
    const r = await callee.del('/call_history');
    assert.equal(r.status, 200);
    assert.ok(r.body.deleted >= 1);

    assert.deepEqual((await callee.get('/call_history')).body, [], 'تاریخچهٔ من باید خالی شود');
    assert.equal((await third.get('/call_history')).body.length, beforeThird,
        'تاریخچهٔ نفر سوم نباید دست بخورد');
});

test('بدون توکن هیچ‌کدام کار نمی‌کند', async () => {
    const anon = srv.client();
    assert.equal((await anon.post('/log_call', { peer_id: callee.user.id })).status, 401);
    assert.equal((await anon.get('/call_history')).status, 401);
    assert.equal((await anon.del('/call_history/1')).status, 401);
    assert.equal((await anon.del('/call_history')).status, 401);
});
