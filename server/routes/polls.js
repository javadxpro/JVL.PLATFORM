'use strict';

/**
 * نظرسنجی.
 *
 * یک نظرسنجی یک «پیام» است: در همان گفتگو می‌افتد، با همان قواعدِ حذف و
 * هدایت، و در همان فهرستِ پیام‌ها خوانده می‌شود. تنها چیزِ اضافه دو جدول است
 * (polls و poll_votes). دلیلش این است که اگر موجودیتِ جدا بود، باید فهرستِ
 * چت را از دو جا می‌خواندیم و ترتیبِ زمانیِ نظرسنجی با پیام‌ها قاطی می‌شد.
 *
 * گزینه‌ها تغییرناپذیرند: نه ویرایش، نه افزودن گزینه. رأی با شمارهٔ گزینه
 * ثبت می‌شود و این فقط به همان دلیل پایدار است.
 *
 * شکلِ پاسخ‌ها با لایهٔ MQTT مرورگر (static/js/mqtt-backend.js) یکی است.
 */

const express = require('express');
const { getDb, now } = require('../db');
const { requireAuth } = require('../auth');
const {
    getMessage, insertMessage, serializePoll, attachPolls, emitToConversation
} = require('../services');

const router = express.Router();

/* ───────── ابزار ───────── */

const MAX_OPTIONS = 10;
const MAX_QUESTION = 200;
const MAX_OPTION_LEN = 120;

/** ورودی خام را به آرایهٔ گزینهٔ تمیز می‌برد؛ اگر معتبر نبود null */
function normalizeOptions(raw) {
    let list = raw;
    if (typeof raw === 'string') {
        try { list = JSON.parse(raw); } catch { return null; }
    }
    if (!Array.isArray(list)) return null;

    const out = [];
    for (const item of list) {
        const text = String(item || '').trim().slice(0, MAX_OPTION_LEN);
        /* گزینهٔ خالی و تکراری معنا ندارد */
        if (text && !out.includes(text)) out.push(text);
    }
    return out.length >= 2 && out.length <= MAX_OPTIONS ? out : null;
}

function findPoll(id) {
    return getDb().get('SELECT * FROM polls WHERE id = ?', Number(id)) || null;
}

function votesOf(pollId) {
    return getDb().all('SELECT * FROM poll_votes WHERE poll_id = ?', Number(pollId));
}

/** یک نظرسنجی را با رأی‌هایش به شکل پاسخ می‌برد */
function pollView(poll, meId) {
    const votes = votesOf(poll.id);
    return serializePoll(poll, votes, votes.filter(v => v.user_id === meId).map(v => v.option_idx));
}

/** پیامِ حاملِ این نظرسنجی (برای پیدا کردن شرکت‌کنندگان گفتگو) */
function pollMessage(poll) {
    return poll.message_id ? getMessage(poll.message_id) : null;
}

/** پخشِ نتیجهٔ تازه به همهٔ طرفین گفتگو */
function emitPollUpdate(poll) {
    const msg = pollMessage(poll);
    if (msg) emitToConversation(msg, 'poll_updated', { poll: pollView(poll, 0) });
}

/* ───────── مسیرها ───────── */

/** ساخت نظرسنجی — یک پیام در گفتگو می‌سازد */
router.post('/create_poll', requireAuth, (req, res) => {
    const db = getDb();
    const me = req.user.id;
    const question = String(req.body.question || '').trim().slice(0, MAX_QUESTION);
    if (!question) return res.status(400).json({ success: false, message: 'سؤال نظرسنجی لازم است' });

    const options = normalizeOptions(req.body.options);
    if (!options) {
        return res.status(400).json({
            success: false,
            message: `بین ۲ تا ${MAX_OPTIONS} گزینهٔ یکتا لازم است`
        });
    }

    const groupId = req.body.group_id ? Number(req.body.group_id) : null;
    const receiverId = req.body.receiver_id ? Number(req.body.receiver_id) : null;

    /* همان قاعدهٔ send_message: یا عضو گروه باش، یا گیرنده وجود داشته باشد */
    if (groupId) {
        const member = db.get('SELECT 1 AS x FROM group_members WHERE group_id = ? AND user_id = ?', groupId, me);
        if (!member) return res.status(403).json({ success: false, message: 'عضو این گروه نیستی' });
    } else if (receiverId) {
        if (receiverId === me) return res.status(400).json({ success: false, message: 'نمی‌توانی به خودت پیام بدهی' });
        if (!db.get('SELECT id FROM users WHERE id = ?', receiverId)) {
            return res.status(404).json({ success: false, message: 'گیرنده پیدا نشد' });
        }
    } else {
        return res.status(400).json({ success: false, message: 'مقصد نظرسنجی مشخص نیست' });
    }

    const msg = insertMessage({
        sender_id: me,
        receiver_id: groupId ? null : receiverId,
        group_id: groupId,
        content: question,
        file_type: 'poll'
    });

    const { lastId } = db.run(
        `INSERT INTO polls (message_id, question, options, multi, closed, creator_id, created_at)
         VALUES (?,?,?,?,0,?,?)`,
        msg.id, question, JSON.stringify(options), req.body.multi ? 1 : 0, me, now()
    );
    const poll = findPoll(lastId);

    const full = attachPolls([msg], me)[0];
    emitToConversation(full, 'new_message', full);
    res.json({ success: true, message: full, poll: full.poll });
});

/** یک نظرسنجی با شمارش و رأی خودم */
router.get('/poll/:id', requireAuth, (req, res) => {
    const poll = findPoll(req.params.id);
    if (!poll) return res.status(404).json({ success: false, message: 'نظرسنجی پیدا نشد' });
    res.json({ success: true, poll: pollView(poll, req.user.id) });
});

/**
 * رأی دادن.
 *
 * دوبار زدن روی همان گزینه = پس‌گرفتن رأی. در حالت چندگانه هم همین رفتار:
 * هر کلیک یک گزینه را اضافه یا کم می‌کند. این از «لغو رأی» جدا راحت‌تر است
 * و نیاز به مسیر تازه ندارد.
 */
router.post('/poll_vote/:id', requireAuth, (req, res) => {
    const db = getDb();
    const poll = findPoll(req.params.id);
    if (!poll) return res.status(404).json({ success: false, message: 'نظرسنجی پیدا نشد' });
    if (poll.closed) return res.status(400).json({ success: false, message: 'این نظرسنجی بسته شده' });

    const idx = Number(req.body.option);
    let options = [];
    try { options = JSON.parse(poll.options || '[]'); } catch { options = []; }
    if (!Number.isInteger(idx) || idx < 0 || idx >= options.length) {
        return res.status(400).json({ success: false, message: 'گزینهٔ نامعتبر' });
    }

    const me = req.user.id;
    const existing = db.get(
        'SELECT 1 AS x FROM poll_votes WHERE poll_id = ? AND option_idx = ? AND user_id = ?',
        poll.id, idx, me
    );
    if (existing) {
        db.run('DELETE FROM poll_votes WHERE poll_id = ? AND option_idx = ? AND user_id = ?', poll.id, idx, me);
    } else {
        if (!poll.multi) db.run('DELETE FROM poll_votes WHERE poll_id = ? AND user_id = ?', poll.id, me);
        db.run('INSERT INTO poll_votes (poll_id, option_idx, user_id, created_at) VALUES (?,?,?,?)',
            poll.id, idx, me, now());
    }

    const fresh = findPoll(poll.id);
    emitPollUpdate(fresh);
    res.json({ success: true, poll: pollView(fresh, me) });
});

/** بستن نظرسنجی — فقط سازنده */
router.post('/close_poll/:id', requireAuth, (req, res) => {
    const db = getDb();
    const poll = findPoll(req.params.id);
    if (!poll) return res.status(404).json({ success: false, message: 'نظرسنجی پیدا نشد' });
    if (poll.creator_id !== req.user.id) {
        return res.status(403).json({ success: false, message: 'فقط سازندهٔ نظرسنجی می‌تواند ببنددش' });
    }
    if (poll.closed) return res.json({ success: true, poll: pollView(poll, req.user.id) });

    db.run('UPDATE polls SET closed = 1 WHERE id = ?', poll.id);
    const fresh = findPoll(poll.id);
    /* خودِ poll_updated بسته‌شدن را می‌برد؛ رویداد جدا لازم نیست */
    emitPollUpdate(fresh);
    res.json({ success: true, poll: pollView(fresh, req.user.id) });
});

module.exports = router;
