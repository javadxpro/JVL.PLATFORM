/*
 * نگهبان‌های پروژهٔ اندروید نیتیو (android/).
 *
 * اینجا APK ساخته نمی‌شود (سندباکس SDK ندارد)؛ ساخت واقعی با GitHub Actions است
 * (.github/workflows/android.yml). این تست‌ها قراردادهایی را که CI روی آن‌ها
 * تکیه می‌کند قفل می‌کنند: نسخه‌ها، مانیفست، ورک‌فلو، فونت، و اینکه آزمایشگاه
 * رابط کاربری FPS را واقعاً اندازه بگیرد نه اینکه عدد ثابت نشان دهد.
 */
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.join(__dirname, '..');
const ANDROID = path.join(ROOT, 'android');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

test('ساختار پروژهٔ اندروید کامل است', () => {
    const required = [
        'android/settings.gradle.kts',
        'android/build.gradle.kts',
        'android/gradle/libs.versions.toml',
        'android/app/build.gradle.kts',
        'android/app/src/main/AndroidManifest.xml',
        'android/app/src/main/java/ir/javadxpro/volexturn/MainActivity.kt',
        'android/app/src/main/java/ir/javadxpro/volexturn/ui/AppRoot.kt',
        'android/app/src/main/java/ir/javadxpro/volexturn/ui/PlaygroundScreen.kt',
        'android/app/src/main/java/ir/javadxpro/volexturn/core/ApiClient.kt',
        'android/app/src/test/java/ir/javadxpro/volexturn/core/ServerUrlTest.kt',
    ];
    for (const rel of required) {
        assert.ok(fs.existsSync(path.join(ROOT, rel)), `فایل جاافتاده: ${rel}`);
    }
});

test('نسخه‌ها پین شده و همان زنجیرهٔ شناخته‌شده‌اند', () => {
    const toml = read('android/gradle/libs.versions.toml');
    assert.match(toml, /agp = "8\.7\.3"/);
    assert.match(toml, /kotlin = "2\.0\.21"/);
    assert.match(toml, /composeBom = "2024\.12\.01"/);
    assert.match(toml, /okhttp = "4\.12\.0"/);
});

test('مانيفست: شتاب‌دهی سخت‌افزاری، راست‌به‌چپ، مجوزها و سیاست شبکه', () => {
    const manifest = read('android/app/src/main/AndroidManifest.xml');
    assert.match(manifest, /android:hardwareAccelerated="true"/);
    assert.match(manifest, /android:supportsRtl="true"/);
    assert.match(manifest, /android\.permission\.INTERNET/);
    assert.match(manifest, /android\.permission\.READ_CONTACTS/);
    assert.match(manifest, /android\.permission\.VIBRATE/);
    assert.match(manifest, /networkSecurityConfig/);

    const netsec = read('android/app/src/main/res/xml/network_security_config.xml');
    // http فقط برای میزبان محلی؛ تونل https است و استثنا نمی‌خواهد.
    assert.match(netsec, /cleartextTrafficPermitted="false"/);
    assert.match(netsec, /10\.0\.2\.2/);
});

test('فونت وزیرمتن به‌صورت TTF داخل اپ هست', () => {
    for (const name of ['vazirmatn_regular', 'vazirmatn_medium', 'vazirmatn_bold']) {
        const file = path.join(ANDROID, `app/src/main/res/font/${name}.ttf`);
        assert.ok(fs.existsSync(file), name);
        assert.ok(fs.statSync(file).size > 50_000, `${name} خیلی کوچک است؛ تبدیل خراب بوده؟`);
    }
});

test('کلاینت API با همان قرارداد وب حرف می‌زند (Bearer و /files/)', () => {
    const api = read('android/app/src/main/java/ir/javadxpro/volexturn/core/ApiClient.kt');
    assert.match(api, /Authorization", "Bearer /);
    assert.match(api, /\/files\/\$kind\//);
    assert.match(api, /addFormDataPart\("file"/);
});

test('هش شماره دقیقاً الگوریتم وب است (jvl-phone + برش ۲۴تایی)', () => {
    const models = read('android/app/src/main/java/ir/javadxpro/volexturn/core/Models.kt');
    assert.match(models, /jvl-phone:/);
    assert.match(models, /substring\(0, 24\)/);
    assert.match(models, /"98" \+ d\.substring\(1\)/);
});

test('پروفایل‌های کیفیت هر چهارتا و از یک LocalQuality می‌آیند', () => {
    const theme = read('android/app/src/main/java/ir/javadxpro/volexturn/ui/Theme.kt');
    for (const tier of ['PERFORMANCE', 'BALANCED', 'HIGH', 'ULTRA']) {
        assert.match(theme, new RegExp(tier));
    }
    assert.match(theme, /LocalQuality/);
    assert.match(theme, /VazirFontFamily/);
});

test('آزمایشگاه FPS را واقعاً اندازه می‌گیرد، نه عدد ثابت', () => {
    const pg = read('android/app/src/main/java/ir/javadxpro/volexturn/ui/PlaygroundScreen.kt');
    assert.match(pg, /withFrameNanos/);
    // هیچ انتساب عددیِ مستقیم به fps مجاز نیست (عدد باید از فریم‌ها بیاید).
    assert.doesNotMatch(pg, /fps\s*=\s*\d/);
    assert.match(pg, /benchRunning/);
});

test('به‌روزرسانی گفتگو با پولینگ واقعی است (۳ ثانیه چت، ۸ ثانیه فهرست)', () => {
    const chat = read('android/app/src/main/java/ir/javadxpro/volexturn/ui/ChatScreens.kt');
    assert.match(chat, /delay\(3000\)/);
    assert.match(chat, /delay\(8000\)/);
});

test('ورک‌فلو Actions مسیر ساخت APK را دارد', () => {
    const wf = read('.github/workflows/android.yml');
    assert.match(wf, /setup-java/);
    assert.match(wf, /java-version: "17"/);
    assert.match(wf, /setup-gradle/);
    assert.match(wf, /gradle-version: "8\.9"/);
    assert.match(wf, /assembleDebug/);
    assert.match(wf, /testDebugUnitTest/);
    assert.match(wf, /upload-artifact/);
    assert.match(wf, /app-debug\.apk/);
});

test('ورک‌فلو محتوای APK را راستی‌آزمایی و فایل مستقیم در Release منتشر می‌کند', () => {
    const wf = read('.github/workflows/android.yml');
    // APK ناقص (فقط dex) نباید سبز شود: مانیفست/رسورس/lib در CI چک می‌شوند.
    assert.match(wf, /Verify APK contents/);
    assert.match(wf, /resources\.arsc/);
    assert.match(wf, /AndroidManifest\.xml/);
    assert.match(wf, /APK INCOMPLETE/);
    // نصب روی گوشی نباید به باز کردن زیپ آرتیفکت وابسته باشد.
    assert.match(wf, /contents: write/);
    assert.match(wf, /gh release create/);
    assert.match(wf, /android-latest/);
});

test('خروجی‌های اندروید در .gitignore هستند', () => {
    const ignore = read('.gitignore');
    assert.match(ignore, /android\/app\/build\//);
    assert.match(ignore, /android\/local\.properties/);
    assert.match(ignore, /\*\.apk/);
});

test('وابستگی‌های تماس/سوکت/اعلان/پخش‌کننده پین شده‌اند', () => {
    const toml = read('android/gradle/libs.versions.toml');
    assert.match(toml, /socketio = "2\.1\.0"/);
    assert.match(toml, /work = "2\.9\.1"/);
    assert.match(toml, /media3 = "1\.4\.1"/);
    assert.match(toml, /io\.getstream", name = "stream-webrtc-android", version\.ref = "webrtc"/);
    const gradle = read('android/app/build.gradle.kts');
    assert.match(gradle, /libs\.socket\.io\.client/);
    assert.match(gradle, /libs\.stream\.webrtc/);
    assert.match(gradle, /libs\.media3\.exoplayer/);
});

test('SocketManager با قرارداد وب حرف می‌زند (join با user_id)', () => {
    const sock = read('android/app/src/main/java/ir/javadxpro/volexturn/core/SocketManager.kt');
    assert.match(sock, /put\("user_id", userId\)/);
    assert.match(sock, /"new_message"/);
    assert.match(sock, /"typing"/);
    assert.match(sock, /"user_status"/);
    assert.match(sock, /"call_offer"/);
    assert.match(sock, /fun emitTyping/);
});

test('CallManager همان پروتکل وب را دارد و صف ICE دارد', () => {
    const call = read('android/app/src/main/java/ir/javadxpro/volexturn/call/CallManager.kt');
    assert.match(call, /"call_offer"/);
    assert.match(call, /put\("video", video\)/);
    assert.match(call, /put\("reason", "busy"\)/);
    // نامزد یخ تا آماده‌شدن remote description در صف می‌ماند (باگ نسخهٔ قبلی)
    assert.match(call, /pendingIce/);
    // تاریخچه را فقط تماس‌گیرنده ثبت می‌کند (قاعدهٔ وب: وگرنه هر تماس دوبار می‌افتد)
    assert.match(call, /\/log_call/);
    assert.match(call, /if \(!isCaller/);
});

test('دکمهٔ تماس در گفتگو با دروازهٔ مجوز و بررسی آنلاین است', () => {
    const chat = read('android/app/src/main/java/ir/javadxpro/volexturn/ui/ChatScreens.kt');
    assert.match(chat, /tryStartCall\(false\)/);
    assert.match(chat, /RECORD_AUDIO/);
    assert.match(chat, /الان آفلاین است/);
    assert.match(chat, /peerTyping/);
});

test('اعلان پس‌زمینه با WorkManager و کانال messages است', () => {
    const worker = read('android/app/src/main/java/ir/javadxpro/volexturn/core/NotifyWorker.kt');
    assert.match(worker, /PeriodicWorkRequestBuilder<UnreadCheckWorker>\(15, TimeUnit\.MINUTES\)/);
    assert.match(worker, /NotificationCompat\.Builder/);
    assert.match(worker, /\/unread_counts\//);
    const manifest = read('android/app/src/main/AndroidManifest.xml');
    assert.match(manifest, /POST_NOTIFICATIONS/);
    assert.match(manifest, /RECORD_AUDIO/);
    assert.match(manifest, /CAMERA/);
});

test('ویدیو داخل برنامه پخش می‌شود (ExoPlayer)', () => {
    const player = read('android/app/src/main/java/ir/javadxpro/volexturn/ui/PlayerScreen.kt');
    assert.match(player, /ExoPlayer\.Builder/);
    assert.match(player, /PlayerView/);
});
