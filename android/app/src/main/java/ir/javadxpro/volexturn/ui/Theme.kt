package ir.javadxpro.volexturn.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import ir.javadxpro.volexturn.R

/*
 * سیستم متریال و کیفیت رندر — تنها نقطهٔ پیکربندی افکت‌ها در برنامه.
 *
 * Compose روی RenderNodeهای سخت‌افزاری می‌سازد (کامپوزیت GPU)؛ چیزی که ما
 * عوض می‌کنیم «چطور» استفاده از آن است: شفافیت سطوح شیشه‌ای، ارتفاع سایه،
 * بلور لایه‌ای، مدت انیمیشن و گرادیان متحرک — همه از یک QualityConfig می‌آیند
 * و در آزمایشگاه رابط کاربری زنده قابل تغییرند.
 *
 * چیزی که عمداً اینجا نیست: HDR/تون‌مپینگ/bloom — تکنیک‌های رندر سه‌بعدی‌اند
 * و در رابط DOM/Compose معنایی ندارند (گزارش کامل: docs/Android.md).
 */

/** پروفایل‌های کیفیت رندر؛ از تنظیمات و آزمایشگاه قابل انتخاب. */
enum class QualityTier(val faLabel: String) {
    PERFORMANCE("سبک"),
    BALANCED("متوازن"),
    HIGH("باکیفیت"),
    ULTRA("فوق‌العاده"),
}

data class QualityConfig(
    val tier: QualityTier,
    /** بلور لایه‌ای برای پس‌زمینهٔ افکت‌ها (API 31+؛ روی قدیمی‌ترها بی‌اثر است). */
    val blurEnabled: Boolean,
    val blurRadiusDp: Float,
    /** شفافیت سطح شیشه‌ای: کمتر = شیشه‌ای‌تر. در سبک نزدیک به مات است. */
    val glassAlpha: Float,
    /** ضریب ارتفاع سایه نسبت به پایه. */
    val shadowScale: Float,
    /** ضریب مدت انیمیشن‌ها (کمتر = سریع‌تر). */
    val animDurationScale: Float,
    val animatedGradient: Boolean,
    /** انیمیشن پلکانی ورود آیتم‌ها. */
    val staggerEnabled: Boolean,
) {
    companion object {
        fun of(tier: QualityTier): QualityConfig = when (tier) {
            QualityTier.PERFORMANCE -> QualityConfig(
                tier, blurEnabled = false, blurRadiusDp = 0f,
                glassAlpha = 0.96f, shadowScale = 0.4f,
                animDurationScale = 0.6f, animatedGradient = false, staggerEnabled = false,
            )
            QualityTier.BALANCED -> QualityConfig(
                tier, blurEnabled = true, blurRadiusDp = 10f,
                glassAlpha = 0.85f, shadowScale = 1.0f,
                animDurationScale = 1.0f, animatedGradient = false, staggerEnabled = true,
            )
            QualityTier.HIGH -> QualityConfig(
                tier, blurEnabled = true, blurRadiusDp = 18f,
                glassAlpha = 0.72f, shadowScale = 1.3f,
                animDurationScale = 1.0f, animatedGradient = true, staggerEnabled = true,
            )
            QualityTier.ULTRA -> QualityConfig(
                tier, blurEnabled = true, blurRadiusDp = 26f,
                glassAlpha = 0.62f, shadowScale = 1.6f,
                animDurationScale = 1.15f, animatedGradient = true, staggerEnabled = true,
            )
        }
    }
}

val LocalQuality = staticCompositionLocalOf<QualityConfig> {
    QualityConfig.of(QualityTier.BALANCED)
}

/** وزیرمتن — از همان فونت‌های وب (تبدیل woff2 به ttf هنگام ساخت مخزن). */
val VazirFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF081226),
    secondary = Color(0xFF34D399),
    background = Color(0xFF0B1220),
    surface = Color(0xFF111C30),
    surfaceVariant = Color(0xFF1B2942),
    onSurface = Color(0xFFE5EDF7),
    onSurfaceVariant = Color(0xFF9FB2CC),
    error = Color(0xFFF87171),
)

private val BrandLight = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF059669),
    background = Color(0xFFF3F6FB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE2E9F4),
    onSurface = Color(0xFF12233F),
    onSurfaceVariant = Color(0xFF5B6B84),
    error = Color(0xFFDC2626),
)

@Composable
fun JvlTheme(
    quality: QualityConfig,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) BrandDark else BrandLight

    val base = Typography()
    val typography = Typography(
        headlineMedium = base.headlineMedium.copy(fontFamily = VazirFontFamily),
        titleLarge = base.titleLarge.copy(fontFamily = VazirFontFamily),
        titleMedium = base.titleMedium.copy(fontFamily = VazirFontFamily),
        titleSmall = base.titleSmall.copy(fontFamily = VazirFontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = VazirFontFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = VazirFontFamily),
        bodySmall = base.bodySmall.copy(fontFamily = VazirFontFamily),
        labelLarge = base.labelLarge.copy(fontFamily = VazirFontFamily),
        labelMedium = base.labelMedium.copy(fontFamily = VazirFontFamily),
        labelSmall = base.labelSmall.copy(fontFamily = VazirFontFamily),
    )

    CompositionLocalProvider(LocalQuality provides quality) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
