'use strict';

/**
 * نقطهٔ شروع سرور: HTTP + Socket.IO روی یک پورت.
 * اجرای مستقیم: node server/index.js   (یا: npm start / node server/cli.js start)
 */

const http = require('node:http');
const Config = require('./config');
const { createApp } = require('./app');
const rt = require('./realtime');
const { pruneStories } = require('./services');

function startServer(options = {}) {
    const app = createApp(options);
    const server = http.createServer(app);
    rt.attach(server);

    /* پاک‌سازی استوری‌های منقضی: هر ساعت و هنگام شروع */
    try { pruneStories(); } catch (e) { console.warn('pruneStories:', e.message); }
    const pruner = setInterval(() => {
        try {
            const n = pruneStories();
            if (n) console.log(`🧹 ${n} استوری منقضی پاک شد`);
        } catch (e) { console.warn('pruneStories:', e.message); }
    }, 60 * 60 * 1000);
    pruner.unref();

    /* پورت ۰ یعنی «پورت آزاد» — پس نباید با || به Config.port برگردد */
    const port = options.port === undefined ? Config.port : Number(options.port);
    const host = options.host || Config.host;
    /* تا آدرس‌های چاپ‌شده در لاگ با پورت واقعی یکی باشند */
    Config.port = port;
    Config.host = host;

    server.listen(port, host, () => {
        console.log(`\n  ${Config.app_name} v${Config.app_version} — سرور شبکهٔ محلی`);
        console.log('  در دسترس روی:');
        for (const url of Config.lanUrls()) console.log(`    • ${url}`);
        console.log(`  داده‌ها: ${Config.dbFile}`);
        console.log(`  آپلودها: ${Config.uploads.root}\n`);
    });

    /*
     * پورت اشغال — رایج‌ترین شکستِ «اجرای دوم»: سرور قبلی هنوز زنده است.
     * بدون این هندلر کاربر یک stack trace خامِ EADDRINUSE می‌بیند که هیچ نمی‌گوید
     * مشکل از کجاست. اینجا به‌جایش راه‌حل می‌دهیم.
     */
    server.on('error', (err) => {
        if (err && err.code === 'EADDRINUSE') {
            console.error(`\n  ✖ پورت ${port} اشغال است — احتمالاً یک سرور دیگر هنوز باز است.`);
            console.error('    راه‌حل:');
            console.error('      · سرور قبلی را ببند (Ctrl+C در همان پنجره)، یا');
            console.error(`      · با پورت دیگر اجرا کن:  PORT=${port + 1} npm start`);
            console.error(`      · پیدا کردنش:  ${process.platform === 'win32' ? `netstat -ano | findstr :${port}` : `lsof -i :${port}`}\n`);
            process.exit(1);
        }
        throw err;
    });

    const shutdown = () => {
        clearInterval(pruner);
        rt.reset();
        server.close(() => process.exit(0));
        setTimeout(() => process.exit(0), 1500).unref();
    };
    process.on('SIGINT', shutdown);
    process.on('SIGTERM', shutdown);

    return { app, server };
}

module.exports = { startServer };

if (require.main === module) {
    startServer();
}
