'use strict';

/**
 * تاریخچهٔ تماس.
 *
 * تماسِ واقعی WebRTC بین دو مرورگر است و سرور فقط سیگنال را می‌رساند؛ پس
 * هیچ‌کس بهتر از خودِ کلاینت نمی‌داند تماس چه شد. ثبت سمت کلاینت است و از
 * همین مسیرِ API رد می‌شود، یعنی در حالت MQTT (بدون سرور) هم کار می‌کند.
 *
 * قاعدهٔ اول: **فقط تماس‌گیرنده ثبت می‌کند.** اگر هر دو طرف ثبت کنند هر تماس
 * دو بار در تاریخچه می‌افتد. تماس‌گیرنده همهٔ نتیجه‌ها را می‌بیند — پذیرفته شد
 * (call_accept)، رد شد (call_reject)، مشغول بود (reason=busy) یا پاسخی نیامد.
 * تنها حالتِ ثبت‌نشده این است که خودِ تماس‌گیرنده بدون پایان دادن تماس صفحه
 * را ببندد.
 *
 * قاعدهٔ دوم: برای هر تماس **دو ردیف** نوشته می‌شود، یکی به نام هر طرف
 * (viewer_id). با یک ردیفِ مشترک، «پاک‌کردن تاریخچهٔ من» دادهٔ طرف مقابل را
 * هم می‌برد. دو ردیف یعنی هرکس فقط مالِ خودش را می‌بیند و پاک می‌کند.
 */

const express = require('express');
const { getDb, now } = require('../db');
const { requireAuth } = require('../auth');

const router = express.Router();

const SELECT_CALL = `
    SELECT c.*, u.full_name AS peer_name, u.username AS peer_username, u.avatar AS peer_avatar
    FROM calls c JOIN users u ON u.id = c.peer_id
`;

/**
 * نتیجه‌های ممکن. عمداً بسته است: هر مقدار دیگری 'missed' می‌شود.
 *   missed    پاسخی داده نشد (از دیدِ گیرنده)
 *   answered  وصل شد
 *   rejected  طرف مقابل رد کرد
 *   busy      طرف مقابل در تماس دیگری بود
 *   cancelled تماس‌گیرنده پیش از پاسخ قطع کرد (از دیدِ تماس‌گیرنده)
 *   failed    اتصال برقرار نشد
 */
const STATUSES = new Set(['missed', 'answered', 'rejected', 'busy', 'cancelled', 'failed']);

/**
 * مدتِ تماس.
 *
 * سقف دارد چون کلاینت می‌تواند هر عددی بفرستد؛ بدون سقف یک تماس ساختگی می‌تواند
 * ستون را پر از زباله کند. ۲۴ ساعت از هر تماس واقعیِ روی گوشی بیشتر است.
 */
const MAX_DURATION = 24 * 3600;

function normalizeStatus(raw) {
    const s = String(raw || '').toLowerCase();
    return STATUSES.has(s) ? s : 'missed';
}

/**
 * «بی‌پاسخ» از دو زاویه دو اسم دارد:
 * برای گیرندهٔ تماس «از دست رفته» است و برای کسی که زنگ زده «لغو شده».
 */
function statusForViewer(status, direction) {
    if (status !== 'missed') return status;
    return direction === 'out' ? 'cancelled' : 'missed';
}

function insertCallRow(db, { viewerId, peerId, direction, kind, status, durationSec, loggedBy, createdAt }) {
    const { lastId } = db.run(
        `INSERT INTO calls (viewer_id, peer_id, direction, kind, status, duration_sec, logged_by, created_at)
         VALUES (?,?,?,?,?,?,?,?)`,
        viewerId, peerId, direction, kind, statusForViewer(status, direction), durationSec, loggedBy, createdAt
    );
    return lastId;
}

router.post('/log_call', requireAuth, (req, res) => {
    const db = getDb();
    const me = req.user.id;
    const peer = Number(req.body.peer_id);
    if (!peer) return res.status(400).json({ success: false, message: 'طرف تماس مشخص نیست' });
    if (peer === me) return res.status(400).json({ success: false, message: 'تماس با خودت ثبت نمی‌شود' });

    const target = db.get('SELECT id FROM users WHERE id = ?', peer);
    if (!target) return res.status(404).json({ success: false, message: 'کاربر پیدا نشد' });

    const duration = Math.floor(Math.max(0, Math.min(MAX_DURATION, Number(req.body.duration_sec) || 0)));
    /* تماسی که مدت دارد، به‌تعریف پاسخ داده شده است — حتی اگر کلاینت status نفرستد */
    const status = duration > 0 ? 'answered' : normalizeStatus(req.body.status);
    const kind = String(req.body.kind) === 'video' ? 'video' : 'audio';
    const at = now();

    /* دو ردیف، یکی برای هر طرف؛ هر دو در همان تراکنشِ ضمنی */
    const mineId = insertCallRow(db, {
        viewerId: me, peerId: peer, direction: 'out', kind, status, durationSec: duration, loggedBy: me, createdAt: at
    });
    insertCallRow(db, {
        viewerId: peer, peerId: me, direction: 'in', kind, status, durationSec: duration, loggedBy: me, createdAt: at
    });

    res.json({
        success: true,
        call: serializeCall(db.get(`${SELECT_CALL} WHERE c.id = ?`, mineId))
    });
});

/**
 * تاریخچهٔ من — تازه‌ترین اول.
 *
 * `?peer=<id>` فقط گفتگو با یک نفر؛ برای نشان‌دادن آخرین تماس در سرِ چت.
 */
router.get('/call_history', requireAuth, (req, res) => {
    const db = getDb();
    const me = req.user.id;
    const peer = Number(req.query.peer);
    const limit = Math.min(200, Math.max(1, Number(req.query.limit) || 100));

    const rows = peer
        ? db.all(`${SELECT_CALL} WHERE c.viewer_id = ? AND c.peer_id = ?
                  ORDER BY c.created_at DESC, c.id DESC LIMIT ?`, me, peer, limit)
        : db.all(`${SELECT_CALL} WHERE c.viewer_id = ?
                  ORDER BY c.created_at DESC, c.id DESC LIMIT ?`, me, limit);
    res.json(rows.map(serializeCall));
});

/** حذف یک مورد — فقط ردیفِ خودم */
router.delete('/call_history/:id', requireAuth, (req, res) => {
    const db = getDb();
    const id = Number(req.params.id);
    const row = db.get('SELECT * FROM calls WHERE id = ?', id);
    if (!row) return res.status(404).json({ success: false, message: 'این تماس در تاریخچه نیست' });
    if (row.viewer_id !== req.user.id) {
        return res.status(403).json({ success: false, message: 'این تماس مال تو نیست' });
    }
    db.run('DELETE FROM calls WHERE id = ?', id);
    res.json({ success: true });
});

/**
 * پاک‌کردن تاریخچهٔ من.
 *
 * فقط ردیف‌هایی که viewer_idشان من است. ردیفِ طرف مقابل — که همان تماس را از
 * زاویهٔ خودش دارد — دست‌نخورده می‌ماند.
 */
router.delete('/call_history', requireAuth, (req, res) => {
    const db = getDb();
    const { changes } = db.run('DELETE FROM calls WHERE viewer_id = ?', req.user.id);
    res.json({ success: true, deleted: changes });
});

/* ───────── ابزار ───────── */

function serializeCall(row) {
    if (!row) return null;
    return {
        id: row.id,
        viewer_id: row.viewer_id,
        peer_id: row.peer_id,
        direction: row.direction,
        kind: row.kind,
        status: row.status,
        duration_sec: row.duration_sec,
        created_at: row.created_at,
        peer_name: row.peer_name || '',
        peer_username: row.peer_username || '',
        peer_avatar: row.peer_avatar || null
    };
}

module.exports = router;
