'use strict';

/**
 * لایهٔ داده: SQLite داخلی نود (node:sqlite) — بدون وابستگی بومی و بدون کامپایل.
 * همهٔ کوئری‌ها از اینجا رد می‌شوند تا بولین‌ها/undefined به مقدار قابل‌اتصال
 * برای SQLite تبدیل شوند.
 */

const fs = require('node:fs');
const path = require('node:path');

/* نود ۲۲ ماژول SQLite را «آزمایشی» می‌داند و در هر اجرا هشدار چاپ می‌کند.
   برای یک سرور خانگی/شبکهٔ محلی این فقط نویز است، پس همان یک هشدار فیلتر می‌شود. */
const originalEmitWarning = process.emitWarning;
process.emitWarning = function filteredEmitWarning(warning, ...args) {
    const text = typeof warning === 'string' ? warning : (warning && warning.message) || '';
    if (/SQLite is an experimental feature/.test(text)) return;
    return originalEmitWarning.call(process, warning, ...args);
};

const { DatabaseSync } = require('node:sqlite');
const Config = require('./config');

const SCHEMA = `
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS users (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    username      TEXT    NOT NULL UNIQUE COLLATE NOCASE,
    password_hash TEXT    NOT NULL,
    full_name     TEXT    NOT NULL,
    bio           TEXT    DEFAULT '',
    avatar        TEXT    DEFAULT NULL,
    role          TEXT    NOT NULL DEFAULT 'user',
    created_at    TEXT    NOT NULL,
    last_seen_at  TEXT    DEFAULT NULL,
    /* بن‌شدن: وضعیت کاربر + آخرین IP شناخته‌شدهٔ او */
    banned        INTEGER NOT NULL DEFAULT 0,
    banned_at     TEXT    DEFAULT NULL,
    banned_by     INTEGER DEFAULT NULL,
    banned_reason TEXT    DEFAULT '',
    last_ip       TEXT    DEFAULT NULL,
    /* فقط هشِ شماره — شمارهٔ خام هرگز ذخیره نمی‌شود */
    phone_hash    TEXT    DEFAULT NULL
);

CREATE TABLE IF NOT EXISTS banned_ips (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    ip         TEXT    NOT NULL UNIQUE,
    reason     TEXT    DEFAULT '',
    banned_by  INTEGER DEFAULT NULL,
    created_at TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS messages (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    sender_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    receiver_id INTEGER REFERENCES users(id) ON DELETE CASCADE,
    group_id    INTEGER REFERENCES groups(id) ON DELETE CASCADE,
    content     TEXT    DEFAULT '',
    file_path   TEXT    DEFAULT NULL,
    file_name   TEXT    DEFAULT NULL,
    file_type   TEXT    DEFAULT NULL,
    reply_to_id INTEGER DEFAULT NULL,
    pinned      INTEGER NOT NULL DEFAULT 0,
    forwarded   INTEGER NOT NULL DEFAULT 0,
    seen        INTEGER NOT NULL DEFAULT 0,
    edited_at   TEXT    DEFAULT NULL,
    timestamp   TEXT    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_messages_pair  ON messages(sender_id, receiver_id, timestamp);
CREATE INDEX IF NOT EXISTS idx_messages_group ON messages(group_id, timestamp);

CREATE TABLE IF NOT EXISTS groups (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    name       TEXT    NOT NULL,
    creator_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TEXT    NOT NULL,
    is_public  INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS group_members (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    group_id  INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role      TEXT    NOT NULL DEFAULT 'member',
    joined_at TEXT    NOT NULL,
    UNIQUE(group_id, user_id)
);

/* آخرین زمانی که کاربر پیام‌های یک گروه را دیده (برای شمارش خوانده‌نشده‌ها) */
CREATE TABLE IF NOT EXISTS group_reads (
    user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    group_id     INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
    last_read_at TEXT    NOT NULL,
    PRIMARY KEY (user_id, group_id)
);

CREATE TABLE IF NOT EXISTS posts (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content   TEXT    DEFAULT '',
    file_path TEXT    DEFAULT NULL,
    file_name TEXT    DEFAULT NULL,
    file_type TEXT    DEFAULT NULL,
    views     INTEGER NOT NULL DEFAULT 0,
    timestamp TEXT    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_posts_time ON posts(timestamp);

CREATE TABLE IF NOT EXISTS post_likes (
    post_id   INTEGER NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    timestamp TEXT    NOT NULL,
    PRIMARY KEY (post_id, user_id)
);

CREATE TABLE IF NOT EXISTS post_comments (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    post_id   INTEGER NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content   TEXT    NOT NULL,
    timestamp TEXT    NOT NULL
);

/* تاریخچهٔ تماشای ویدیوها */
CREATE TABLE IF NOT EXISTS post_views (
    post_id   INTEGER NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    viewed_at TEXT    NOT NULL,
    PRIMARY KEY (post_id, user_id)
);

CREATE TABLE IF NOT EXISTS stories (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    file_path  TEXT    NOT NULL,
    file_name  TEXT    DEFAULT NULL,
    file_type  TEXT    DEFAULT 'image',
    created_at TEXT    NOT NULL,
    expires_at TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS story_views (
    story_id  INTEGER NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    viewed_at TEXT    NOT NULL,
    PRIMARY KEY (story_id, user_id)
);

CREATE TABLE IF NOT EXISTS follows (
    follower_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    followee_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    timestamp   TEXT    NOT NULL,
    PRIMARY KEY (follower_id, followee_id)
);

CREATE TABLE IF NOT EXISTS notifications (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_id  INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type      TEXT    NOT NULL,               /* like | comment | follow */
    post_id   INTEGER DEFAULT NULL,
    is_read   INTEGER NOT NULL DEFAULT 0,
    timestamp TEXT    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_notif_user ON notifications(user_id, timestamp);

CREATE TABLE IF NOT EXISTS lan_hosts (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    game_name   TEXT    NOT NULL,
    ip_address  TEXT    NOT NULL,
    port        TEXT    NOT NULL,
    description TEXT    DEFAULT '',
    created_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS channels (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT    NOT NULL,
    bio         TEXT    DEFAULT '',
    avatar      TEXT    DEFAULT NULL,
    owner_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    is_public   INTEGER NOT NULL DEFAULT 1,
    created_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS channel_subs (
    channel_id  INTEGER NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    joined_at   TEXT    NOT NULL,
    PRIMARY KEY (channel_id, user_id)
);

CREATE TABLE IF NOT EXISTS channel_posts (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    channel_id  INTEGER NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
    author_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content     TEXT    DEFAULT '',
    file_path   TEXT    DEFAULT NULL,
    file_name   TEXT    DEFAULT NULL,
    file_type   TEXT    DEFAULT NULL,
    created_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS channel_post_views (
    post_id     INTEGER NOT NULL REFERENCES channel_posts(id) ON DELETE CASCADE,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    viewed_at   TEXT    NOT NULL,
    PRIMARY KEY (post_id, user_id)
);

CREATE TABLE IF NOT EXISTS push_subs (
    endpoint   TEXT    PRIMARY KEY,
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    p256dh     TEXT    NOT NULL,
    auth       TEXT    NOT NULL,
    created_at TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS channel_comments (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    post_id     INTEGER NOT NULL REFERENCES channel_posts(id) ON DELETE CASCADE,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    content     TEXT    NOT NULL,
    created_at  TEXT    NOT NULL
);

/* ── رویدادها (بخش «کشف رویدادها» در نقشه‌راه) ── */

CREATE TABLE IF NOT EXISTS events (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    title       TEXT    NOT NULL,
    description TEXT    DEFAULT '',
    place       TEXT    DEFAULT '',
    starts_at   TEXT    NOT NULL,
    host_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    is_public   INTEGER NOT NULL DEFAULT 1,
    created_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS event_rsvps (
    event_id    INTEGER NOT NULL REFERENCES events(id) ON DELETE CASCADE,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status      TEXT    NOT NULL DEFAULT 'going',
    created_at  TEXT    NOT NULL,
    PRIMARY KEY (event_id, user_id)
);

/* ── نظرسنجی ──
   یک نظرسنجی = یک پیام در همان گفتگو (file_type='poll') به‌علاوهٔ این دو جدول.
   گزینه‌ها عمداً JSON هستند نه جدولِ جدا: نظرسنجی تغییرناپذیر است، شمارشش
   فقط چند عدد است، و لایهٔ MQTT هم همان JSON را روی یک تاپیک retained می‌گذارد.
   رأی با «شمارهٔ گزینه» ثبت می‌شود — چون گزینه‌ها هرگز عوض نمی‌شوند، شماره‌ها
   پایدارند. */

CREATE TABLE IF NOT EXISTS polls (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    message_id  INTEGER REFERENCES messages(id) ON DELETE CASCADE,
    question    TEXT    NOT NULL,
    options     TEXT    NOT NULL,          /* JSON: ["بله","نه"] */
    multi       INTEGER NOT NULL DEFAULT 0,/* ۱ = چند گزینه هم‌زمان */
    closed      INTEGER NOT NULL DEFAULT 0,
    creator_id  INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS poll_votes (
    poll_id     INTEGER NOT NULL REFERENCES polls(id) ON DELETE CASCADE,
    option_idx  INTEGER NOT NULL,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TEXT    NOT NULL,
    PRIMARY KEY (poll_id, option_idx, user_id)
);

/* ── تاریخچهٔ تماس ──
   عمداً سمت کلاینت ثبت می‌شود تا در هر دو حالت کار کند: سرورِ نود و MQTT بدون
   سرور. فقط «تماس‌گیرنده» ثبت می‌کند تا یک تماس دو بار نوشته نشود.

   ولی برای هر تماس **دو ردیف** نوشته می‌شود: یکی به نام هر طرف، با viewer_id.
   دلیلش پاک‌کردن است. با یک ردیفِ مشترک، «پاک‌کردن تاریخچهٔ من» ردیف را می‌برد
   و تاریخچهٔ طرف مقابل هم خالی می‌شود — یعنی دادهٔ کسی که هیچ کار نکرده.
   دو ردیف یعنی هرکس فقط ردیفِ خودش را دارد و پاک می‌کند.

   direction و status هم از همان‌جا تعیین می‌شوند: «بی‌پاسخ» برای گیرنده
   missed است و برای تماس‌گیرنده cancelled. */

CREATE TABLE IF NOT EXISTS calls (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    viewer_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    peer_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    direction    TEXT    NOT NULL DEFAULT 'out', /* out = من زنگ زدم | in = به من زنگ زدند */
    kind         TEXT    NOT NULL DEFAULT 'audio', /* audio | video */
    status       TEXT    NOT NULL DEFAULT 'missed',/* missed|answered|rejected|busy|cancelled|failed */
    duration_sec INTEGER NOT NULL DEFAULT 0,
    logged_by    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at   TEXT    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_calls_viewer ON calls(viewer_id, peer_id, created_at);
`;

/* ───────── ابزار زمان ───────── */

function pad(n) { return String(n).padStart(2, '0'); }

/** زمان محلی به قالب «YYYY-MM-DD HH:MM:SS» (کلاینت با replace(' ','T') می‌خواندش) */
function now(date = new Date()) {
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ` +
        `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

function plusHours(hours, from = new Date()) {
    return now(new Date(from.getTime() + hours * 3600 * 1000));
}

/* ───────── اتصال ───────── */

/** نرمال‌سازی پارامترها برای SQLite نود (بولین/undefined مجاز نیستند) */
function bind(values) {
    return values.map(v => {
        if (v === undefined || v === null) return null;
        if (typeof v === 'boolean') return v ? 1 : 0;
        if (typeof v === 'number' || typeof v === 'bigint' || v instanceof Uint8Array) return v;
        return String(v);
    });
}

class Db {
    constructor(file) {
        if (file && file !== ':memory:') fs.mkdirSync(path.dirname(file), { recursive: true });
        this.file = file;
        this.db = new DatabaseSync(file);
        this.db.exec('PRAGMA foreign_keys = ON');
    }

    migrate() {
        this.db.exec(SCHEMA);
        this.ensureColumns('users', {
            banned: 'INTEGER NOT NULL DEFAULT 0',
            banned_at: 'TEXT DEFAULT NULL',
            banned_by: 'INTEGER DEFAULT NULL',
            banned_reason: "TEXT DEFAULT ''",
            last_ip: 'TEXT DEFAULT NULL',
            phone_hash: 'TEXT DEFAULT NULL'
        });
        this.ensureColumns('groups', {
            is_public: 'INTEGER NOT NULL DEFAULT 0'
        });
        /* WAL روی حافظه معنا ندارد؛ بی‌صدا رد می‌شود */
        return this;
    }

    /**
     * ستون‌های تازه را به جدولِ از قبل موجود اضافه می‌کند.
     * CREATE TABLE IF NOT EXISTS جدولِ قدیمی را دست نمی‌زند، پس بدون این
     * مهاجرت هرکس دیتابیس قبلی دارد با «no such column: banned» می‌ترکد.
     */
    ensureColumns(table, cols) {
        const have = new Set(this.all(`PRAGMA table_info(${table})`).map(r => r.name));
        for (const [name, ddl] of Object.entries(cols)) {
            if (!have.has(name)) this.db.exec(`ALTER TABLE ${table} ADD COLUMN ${name} ${ddl}`);
        }
        return this;
    }

    exec(sql) { return this.db.exec(sql); }

    run(sql, ...values) {
        const r = this.db.prepare(sql).run(...bind(values));
        return { changes: Number(r.changes), lastId: Number(r.lastInsertRowid) };
    }

    get(sql, ...values) {
        const row = this.db.prepare(sql).get(...bind(values));
        return row === undefined ? null : row;
    }

    all(sql, ...values) {
        return this.db.prepare(sql).all(...bind(values));
    }

    count(sql, ...values) {
        const row = this.get(`SELECT COUNT(*) AS n FROM (${sql})`, ...values);
        return Number(row ? row.n : 0);
    }

    /** اجرای چند عملیات به‌صورت اتمیک */
    transaction(fn) {
        this.db.exec('BEGIN');
        try {
            const out = fn();
            this.db.exec('COMMIT');
            return out;
        } catch (err) {
            try { this.db.exec('ROLLBACK'); } catch { /* ignore */ }
            throw err;
        }
    }

    close() { try { this.db.close(); } catch { /* ignore */ } }
}

let shared = null;

/** اتصال مشترک برنامه (در تست‌ها با Db(':memory:') جایگزین می‌شود) */
function getDb() {
    if (!shared) shared = new Db(Config.dbFile).migrate();
    return shared;
}

function setDb(db) { shared = db; }

function closeDb() {
    if (shared) { shared.close(); shared = null; }
}

module.exports = { Db, getDb, setDb, closeDb, now, plusHours };
