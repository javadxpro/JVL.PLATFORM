package ir.javadxpro.volexturn.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ir.javadxpro.volexturn.core.ImageLoader

/** متن فارسی آماده: ارقام، مدت تماس، برچسب وضعیت تماس، ساعت/تاریخ. */
object FaText {
    private val faDigits = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')

    fun num(n: Int): String = digitsText(n.toString())

    fun digitsText(s: String): String =
        s.map { if (it.isDigit()) faDigits[it - '0'] else it }.joinToString("")

    fun duration(sec: Int): String {
        if (sec < 60) return "${num(sec)} ثانیه"
        val m = sec / 60
        val r = sec % 60
        return if (r == 0) "${num(m)} دقیقه" else "${num(m)} دقیقه و ${num(r)} ثانیه"
    }

    fun callStatus(status: String): String = when (status) {
        "missed" -> "از دست رفته"
        "cancelled" -> "لغو شد"
        "answered" -> "پاسخ داده شد"
        "rejected" -> "رد شد"
        "busy" -> "مشغول"
        "failed" -> "ناموفق"
        else -> status
    }

    /** سرور زمان را "yyyy-MM-dd HH:mm:ss" می‌دهد؛ ساعت به‌صورت HH:mm کافی است. */
    fun timeOf(ts: String?): String {
        if (ts.isNullOrEmpty() || ts.length < 16) return ts.orEmpty()
        return digitsText(ts.substring(11, 16))
    }

    fun dateOf(ts: String?): String {
        if (ts.isNullOrEmpty() || ts.length < 10) return ts.orEmpty()
        return digitsText(ts.substring(0, 10))
    }
}

/** تصویر شبکه با کش و دان‌سمپل؛ تا رسیدن، سطح خالی نشان می‌دهد (نه فاجعه). */
@Composable
fun RemoteBitmap(
    url: String,
    token: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bmp by produceState<Bitmap?>(null, url, token) {
        value = ImageLoader.load(url, token)
    }
    val b = bmp
    if (b != null) {
        Image(
            bitmap = b.asImageBitmap(),
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

/** آواتار دایره‌ای: عکس اگر هست، وگرنه حرف اول نام روی گرادیان. */
@Composable
fun AvatarView(
    name: String,
    avatarUrl: String?,
    token: String?,
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
) {
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(size)
            .clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        if (avatarUrl != null) {
            RemoteBitmap(avatarUrl, token, Modifier.fillMaxSize())
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary,
                            )
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name.trim().firstOrNull()?.toString() ?: "؟",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/**
 * کارت شیشه‌ای قابل تنظیم از روی QualityConfig سراسری.
 * Compose بلورِ پشتِ کارت (backdrop) ندارد؛ شیشه‌ای‌بودن با شفافیت سطح +
 * حاشیهٔ روشن لبه ساخته می‌شود. بلور واقعی لایه در آزمایشگاه جدا نشان داده شده.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val quality = LocalQuality.current
    val shape = RoundedCornerShape(18.dp)
    var m = modifier
    if (onClick != null) m = m.clickable { onClick() }
    Surface(
        modifier = m,
        shape = shape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = quality.glassAlpha),
        shadowElevation = (6f * quality.shadowScale).dp,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
        ),
    ) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

/** انتخاب پروفایل کیفیت با چیپ — در پروفایل و آزمایشگاه مشترک است. */
@Composable
fun QualitySelector(
    current: QualityTier,
    onSelect: (QualityTier) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
    ) {
        for (tier in QualityTier.values()) {
            val selected = tier == current
            Surface(
                shape = RoundedCornerShape(50),
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .padding(end = 8.dp)
                    .clickable { onSelect(tier) },
            ) {
                Text(
                    text = tier.faLabel,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
fun EmptyState(icon: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(icon, style = MaterialTheme.typography.displaySmall)
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}
