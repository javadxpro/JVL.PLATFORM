'use strict';

/**
 * نظرسنجی — مسیرهای سرور.
 *
 * نکتهٔ مهم: نظرسنجی یک «پیام» است، پس باید در فهرست پیام‌های گفتگو هم با
 * فیلدِ `poll` دیده شود. اگر روزی attachPolls از قلم بیفتد، چت حبابِ خالی
 * نشان می‌دهد و هیچ خطایی هم نمی‌دهد — تستِ شمارهٔ ۲ دقیقاً برای همین است.
 */

const test = require('node:test');
const assert = require('node:assert/strict');
const { startTestServer } = require('./helpers');

let srv, host, voter, outsider;

test.before(async () => {
    srv = await startTestServer();
    host = srv.client();
    voter = srv.client();
    outsider = srv.client();
    await host.register('pollhost', 'pass123');
    await host.login('pollhost', 'pass123');
    await voter.register('pollvoter', 'pass123');
    await voter.login('pollvoter', 'pass123');
    await outsider.register('polloutsider', 'pass123');
    await outsider.login('polloutsider', 'pass123');
});

test.after(async () => { if (srv) await srv.close(); });

async function makePoll(who, to, opts = {}) {
    const r = await who.post('/create_poll', {
        question: 'ناهار چی بخوریم؟',
        options: ['کباب', 'پیتزا', 'قرمه'],
        receiver_id: to,
        ...opts
    });
    assert.equal(r.status, 200, JSON.stringify(r.body));
    return r.body.poll;
}

/* ───────── ساخت ───────── */

test('ساخت نظرسنجی یک پیام با file_type=poll می‌سازد', async () => {
    const r = await host.post('/create_poll', {
        question: 'کدام فیلم؟',
        options: ['الف', 'ب'],
        receiver_id: voter.user.id
    });
    assert.equal(r.status, 200);
    assert.equal(r.body.success, true);
    assert.ok(r.body.message, 'پاسخ باید خودِ پیام را هم ببرد');
    assert.equal(r.body.message.file_type, 'poll');
    assert.equal(r.body.message.content, 'کدام فیلم؟');
    assert.deepEqual(r.body.message.poll.options, ['الف', 'ب']);
});

test('پیامِ حاملِ نظرسنجی در فهرست گفتگو فیلد poll دارد', async () => {
    const poll = await makePoll(host, voter.user.id);
    const r = await host.get(`/messages/${host.user.id}/${voter.user.id}`);
    assert.equal(r.status, 200);
    const row = r.body.find(m => m.id === poll.id || (m.poll && m.poll.id === poll.id));
    assert.ok(row, 'پیامِ نظرسنجی باید در فهرست باشد');
    assert.equal(row.file_type, 'poll');
    /* اگر attachPolls از قلم بیفتد، اینجا undefined می‌شود و حباب خالی می‌ماند */
    assert.ok(row.poll, 'فیلد poll باید به پیام چسبیده باشد');
    assert.deepEqual(row.poll.counts, [0, 0, 0]);
});

test('کمتر از دو گزینه یا گزینهٔ تکراری رد می‌شود', async () => {
    const one = await host.post('/create_poll', {
        question: 'خ', options: ['تنها'], receiver_id: voter.user.id
    });
    assert.equal(one.status, 400);

    /* «خالی» و تکراری شمرده نمی‌شوند → عملاً یک گزینه */
    const dupes = await host.post('/create_poll', {
        question: 'خ', options: ['الف', 'الف', '  '], receiver_id: voter.user.id
    });
    assert.equal(dupes.status, 400);

    const noQuestion = await host.post('/create_poll', {
        question: '   ', options: ['الف', 'ب'], receiver_id: voter.user.id
    });
    assert.equal(noQuestion.status, 400);
});

test('بیش از ده گزینه رد می‌شود', async () => {
    const many = Array.from({ length: 11 }, (_, i) => 'گ' + i);
    const r = await host.post('/create_poll', {
        question: 'خ', options: many, receiver_id: voter.user.id
    });
    assert.equal(r.status, 400);
});

test('مقصد نامعتبر رد می‌شود', async () => {
    const noTarget = await host.post('/create_poll', { question: 'خ', options: ['الف', 'ب'] });
    assert.equal(noTarget.status, 400);

    const toSelf = await host.post('/create_poll', {
        question: 'خ', options: ['الف', 'ب'], receiver_id: host.user.id
    });
    assert.equal(toSelf.status, 400);

    const ghost = await host.post('/create_poll', {
        question: 'خ', options: ['الف', 'ب'], receiver_id: 999999
    });
    assert.equal(ghost.status, 404);
});

/* ───────── رأی ───────── */

test('رأی‌دادن شمارش را عوض می‌کند', async () => {
    const poll = await makePoll(host, voter.user.id);
    const r = await voter.post(`/poll_vote/${poll.id}`, { option: 1 });
    assert.equal(r.status, 200);
    assert.deepEqual(r.body.poll.counts, [0, 1, 0]);
    assert.equal(r.body.poll.total, 1);
    assert.equal(r.body.poll.voters, 1);
    assert.deepEqual(r.body.poll.my_votes, [1]);
});

test('دوبار زدن روی همان گزینه رأی را پس می‌گیرد', async () => {
    const poll = await makePoll(host, voter.user.id);
    await voter.post(`/poll_vote/${poll.id}`, { option: 0 });
    const r = await voter.post(`/poll_vote/${poll.id}`, { option: 0 });
    assert.deepEqual(r.body.poll.counts, [0, 0, 0]);
    assert.deepEqual(r.body.poll.my_votes, []);
});

test('در نظرسنجی تک‌گزینه‌ای، رأی تازه رأی قبلیِ همان نفر را جابه‌جا می‌کند', async () => {
    const poll = await makePoll(host, voter.user.id);
    await voter.post(`/poll_vote/${poll.id}`, { option: 0 });
    const r = await voter.post(`/poll_vote/${poll.id}`, { option: 2 });
    assert.deepEqual(r.body.poll.counts, [0, 0, 1], 'نباید دو رأی داشته باشد');
    assert.equal(r.body.poll.voters, 1);
});

test('در نظرسنجی چندگانه یک نفر می‌تواند چند گزینه بزند', async () => {
    const poll = await makePoll(host, voter.user.id, { multi: true });
    await voter.post(`/poll_vote/${poll.id}`, { option: 0 });
    const r = await voter.post(`/poll_vote/${poll.id}`, { option: 2 });
    assert.deepEqual(r.body.poll.counts, [1, 0, 1]);
    assert.equal(r.body.poll.multi, true);
    assert.equal(r.body.poll.total, 2);
    /* «شرکت‌کننده» با رأی شمرده نمی‌شود */
    assert.equal(r.body.poll.voters, 1);
});

test('گزینهٔ نامعتبر و نظرسنجیِ نبود رد می‌شوند', async () => {
    const poll = await makePoll(host, voter.user.id);
    const tooBig = await voter.post(`/poll_vote/${poll.id}`, { option: 9 });
    assert.equal(tooBig.status, 400);

    const negative = await voter.post(`/poll_vote/${poll.id}`, { option: -1 });
    assert.equal(negative.status, 400);

    const ghost = await voter.post('/poll_vote/999999', { option: 0 });
    assert.equal(ghost.status, 404);
});

/* ───────── بستن ───────── */

test('فقط سازنده می‌تواند ببندد، و بعد از بستن رأی ممکن نیست', async () => {
    const poll = await makePoll(host, voter.user.id);
    await voter.post(`/poll_vote/${poll.id}`, { option: 0 });

    const byVoter = await voter.post(`/close_poll/${poll.id}`);
    assert.equal(byVoter.status, 403, 'رأی‌دهنده حق بستن ندارد');

    const byHost = await host.post(`/close_poll/${poll.id}`);
    assert.equal(byHost.status, 200);
    assert.equal(byHost.body.poll.closed, true);

    const afterClose = await voter.post(`/poll_vote/${poll.id}`, { option: 1 });
    assert.equal(afterClose.status, 400);

    /* بستنِ دوباره خطا نیست — بی‌اثر است */
    const again = await host.post(`/close_poll/${poll.id}`);
    assert.equal(again.status, 200);
    assert.equal(again.body.poll.closed, true);
});

/* ───────── خواندن و احراز هویت ───────── */

test('GET /poll/:id شمارش و رأی خودم را می‌دهد', async () => {
    const poll = await makePoll(host, voter.user.id);
    await voter.post(`/poll_vote/${poll.id}`, { option: 1 });

    const mine = await voter.get(`/poll/${poll.id}`);
    assert.deepEqual(mine.body.poll.my_votes, [1]);

    const theirs = await host.get(`/poll/${poll.id}`);
    assert.deepEqual(theirs.body.poll.my_votes, [], 'سازنده رأی نداده');
    assert.deepEqual(theirs.body.poll.counts, [0, 1, 0]);
});

test('بدون توکن هیچ‌کدام کار نمی‌کند', async () => {
    const anon = srv.client();
    assert.equal((await anon.post('/create_poll', {
        question: 'خ', options: ['الف', 'ب'], receiver_id: voter.user.id
    })).status, 401);
    assert.equal((await anon.post('/poll_vote/1', { option: 0 })).status, 401);
    assert.equal((await anon.post('/close_poll/1')).status, 401);
    assert.equal((await anon.get('/poll/1')).status, 401);
});

test('حذف پیام، نظرسنجی‌اش را هم می‌برد', async () => {
    const poll = await makePoll(host, voter.user.id);
    const r = await host.del(`/delete_message/${poll.id}`);
    assert.ok(r.status === 200 || r.body.success, 'حذف پیام باید موفق باشد');
    const after = await host.get(`/poll/${poll.id}`);
    assert.equal(after.status, 404, 'نظرسنجیِ پیامِ حذف‌شده باید برود');
});
