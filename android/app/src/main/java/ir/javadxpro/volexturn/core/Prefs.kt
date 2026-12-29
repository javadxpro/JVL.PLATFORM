package ir.javadxpro.volexturn.core

import android.content.Context
import org.json.JSONObject

/**
 * نرمال‌سازی آدرس سرور. خالص (بدون اندروید) تا با تست واحد هم سنجیده شود.
 *
 * قواعد: فاصله‌ها حذف، اسکیم پیش‌فرض http، اسلش پایانی حذف.
 * مسیر اضافهٔ بعد از هاست نگه داشته نمی‌شود چون سرور ما روی ریشه است.
 */
object ServerUrl {

    fun normalize(raw: String?): String? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "http://$s"
        // فقط scheme://host[:port] نگه داشته می‌شود؛ مسیر کاربر اشتباه نشود.
        val schemeEnd = s.indexOf("://") + 3
        val pathStart = s.indexOf('/', schemeEnd)
        if (pathStart >= 0) s = s.substring(0, pathStart)
        s = s.trimEnd('/')
        if (s.length <= schemeEnd) return null
        return s
    }

    fun isValidHttp(u: String?): Boolean =
        !u.isNullOrEmpty() && (u.startsWith("http://") || u.startsWith("https://"))
}

/**
 * ذخیره‌سازی محلی روی SharedPreferences.
 *
 * محدودیت صادقانه: توکن رمزنگاری‌شده ذخیره نمی‌شود (EncryptedSharedPreferences
 * وابستگی و پیچیدگی بیشتری می‌خواهد). روی گوشی شخصیِ تک‌کاربره قابل قبول است؛
 * روی گوشی اشتراکی این برنامه مناسب نیست. مستند در docs/Android.md.
 */
class SessionStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("jvl_native", Context.MODE_PRIVATE)

    var serverUrl: String?
        get() = prefs.getString("server_url", null)
        set(v) { prefs.edit().putString("server_url", v).apply() }

    var token: String?
        get() = prefs.getString("token", null)
        set(v) { prefs.edit().putString("token", v).apply() }

    var userJson: String?
        get() = prefs.getString("user", null)
        set(v) { prefs.edit().putString("user", v).apply() }

    /** نام پروفایل کیفیت رندر (QualityTier). پیش‌فرض متوازن. */
    var qualityTier: String
        get() = prefs.getString("quality_tier", "BALANCED") ?: "BALANCED"
        set(v) { prefs.edit().putString("quality_tier", v).apply() }

    /** برنامه الان جلوی چشم کاربر است؟ تا WorkManager اعلان تکراری ندهد. */
    var foreground: Boolean
        get() = prefs.getBoolean("foreground", false)
        set(v) { prefs.edit().putBoolean("foreground", v).apply() }

    fun saveSession(token: String, user: JSONObject) {
        this.token = token
        this.userJson = user.toString()
    }

    fun currentUserJson(): JSONObject? =
        userJson?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun logout() {
        token = null
        userJson = null
    }
}
