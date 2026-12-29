package ir.javadxpro.volexturn

import android.app.Application
import ir.javadxpro.volexturn.core.ImageLoader

/**
 * نقطهٔ ورود برنامه. فعلاً فقط کش تصویر را هنگام مرگ پردازه نگه می‌دارد؛
 * نگه داشتن استیت سراسریِ دیگر عمداً انجام نمی‌شود تا چرخهٔ حیات ساده بماند.
 */
class JvlApplication : Application() {

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // فشار حافظه از سیستم آمد: کش بیت‌مپ را خالی کن تا برنامه کشته نشود.
        if (level >= TRIM_MEMORY_MODERATE) ImageLoader.clear()
    }
}
