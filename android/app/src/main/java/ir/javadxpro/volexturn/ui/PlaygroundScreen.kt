package ir.javadxpro.volexturn.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.draggable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

private fun faMs(v: Double): String =
    FaText.digitsText(String.format("%.1f", v).replace(".", "٫"))

/**
 * آزمایشگاه رابط کاربری — روی همان کامپوننت‌ها و همان مسیر رندر برنامه.
 *
 * عددهای FPS و بنچمارک از withFrameNanos واقعی خوانده می‌شوند؛ هیچ مقدار
 * از پیش‌نوشته‌ای وجود ندارد.
 */
@Composable
fun PlaygroundScreen(
    tier: QualityTier,
    onTierChange: (QualityTier) -> Unit,
    onBack: () -> Unit,
) {
    val quality = LocalQuality.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var glassOn by remember { mutableStateOf(true) }
    var gradientOn by remember { mutableStateOf(true) }
    var shadowsOn by remember { mutableStateOf(true) }
    var blurOn by remember { mutableStateOf(quality.blurEnabled) }
    var copied by remember { mutableStateOf(false) }

    // ــ بنچمارک ۳ ثانیه‌ای: اندازه‌گیری واقعیِ زمان فریم‌ها
    var benchRunning by remember { mutableStateOf(false) }
    var benchText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(benchRunning) {
        if (!benchRunning) return@LaunchedEffect
        benchText = null
        var frames = 0
        var totalMs = 0.0
        var worstMs = 0.0
        var start = 0L
        var last = 0L
        while (true) {
            val t = withFrameNanos { it }
            if (start == 0L) {
                start = t
                last = t
                continue
            }
            val dt = (t - last) / 1_000_000.0
            last = t
            if (dt > 0.0) {
                frames++
                totalMs += dt
                if (dt > worstMs) worstMs = dt
            }
            if (t - start >= 3_000_000_000L) break
        }
        val secs = (last - start) / 1_000_000_000.0
        val avgFps = if (secs > 0.0) (frames / secs).toInt() else 0
        val avgMs = if (frames > 0) totalMs / frames else 0.0
        benchText = "میانگین: ${FaText.num(avgFps)} فریم بر ثانیه • " +
            "زمان فریم میانگین: ${faMs(avgMs)} • کندترین فریم: ${faMs(worstMs)} هزارم‌ثانیه"
        benchRunning = false
    }

    // ــ درگ فنری
    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }
    val dragX = rememberDraggableState(
        onDragStopped = {
            scope.launch { offsetX.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
        },
    ) { _, amount -> scope.launch { offsetX.snapTo(offsetX.value + amount) } }
    val dragY = rememberDraggableState(
        onDragStopped = {
            scope.launch { offsetY.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
        },
    ) { _, amount -> scope.launch { offsetY.snapTo(offsetY.value + amount) } }

    // ــ انیمیشن پلکانی
    var staggerPlay by remember { mutableStateOf(false) }

    val jsonText = remember(tier, glassOn, gradientOn, shadowsOn, blurOn, quality) {
        JSONObject()
            .put("qualityTier", tier.name)
            .put("glass", glassOn)
            .put("animatedGradient", gradientOn)
            .put("shadows", shadowsOn)
            .put("layerBlur", blurOn)
            .put("blurRadiusDp", quality.blurRadiusDp.toDouble())
            .put("stagger", quality.staggerEnabled)
            .put("animDurationScale", quality.animDurationScale.toDouble())
            .toString(2)
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "بازگشت")
                }
                Text(
                    "آزمایشگاه رابط کاربری",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                "همهٔ اعداد اینجا روی گوشی خودت و از مسیر رندر واقعی برنامه اندازه گرفته می‌شوند.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("سرعت رندر زنده", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                FpsMeter(Modifier.padding(top = 8.dp))
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("پروفایل کیفیت", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                QualitySelector(tier, onTierChange, Modifier.padding(top = 10.dp))
                Text(
                    "بلور لایه: ${FaText.digitsText(quality.blurRadiusDp.toInt().toString())}dp • " +
                        "ضریب سایه: ${faMs(quality.shadowScale.toDouble())} • " +
                        "پلکانی: ${if (quality.staggerEnabled) "روشن" else "خاموش"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("افکت‌ها (برای کارت نمونهٔ پایین)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                SwitchRow("سطح شیشه‌ای", glassOn) { glassOn = it }
                SwitchRow("گرادیان متحرک", gradientOn) { gradientOn = it }
                SwitchRow("سایه‌ها", shadowsOn) { shadowsOn = it }
                SwitchRow("بلور لایهٔ پس‌زمینه", blurOn) { blurOn = it }
            }
        }

        item {
            val previewQuality = quality.copy(
                glassAlpha = if (glassOn) quality.glassAlpha else 1f,
                shadowScale = if (shadowsOn) quality.shadowScale else 0f,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(18.dp)),
            ) {
                if (gradientOn) {
                    AnimatedGradientBox(Modifier.fillMaxSize())
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                                )
                            ),
                    )
                }
                if (blurOn && quality.blurEnabled) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .blur(quality.blurRadiusDp.dp)
                            .background(Color.White.copy(alpha = 0.10f)),
                    )
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalQuality provides previewQuality) {
                        GlassCard {
                            Text("کارت نمونه", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "همان GlassCard برنامه؛ کلیدهای بالا همین‌جا اعمال می‌شوند.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = {}) { Text("دکمهٔ نمونه") }
                                TextButton(onClick = {}) { Text("متن دکمه") }
                            }
                        }
                    }
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("انیمیشن پلکانی (bezier فنری)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                for (i in 0..4) {
                    val a by animateFloatAsState(
                        targetValue = if (staggerPlay) 1f else 0f,
                        animationSpec = tween(
                            durationMillis = (420 * quality.animDurationScale).toInt(),
                            delayMillis = if (quality.staggerEnabled) i * 70 else 0,
                            easing = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1.15f),
                        ),
                        label = "stagger-$i",
                    )
                    Row(
                        Modifier
                            .graphicsLayer {
                                alpha = a
                                translationY = (1f - a) * 28f
                            }
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary),
                        )
                        Text(
                            "آیتم ${FaText.num(i + 1)}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Button(onClick = { staggerPlay = !staggerPlay }) {
                    Text(if (staggerPlay) "برگردان" else "پخش کن")
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("حرکت کشویی با فنر", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "کارت را بکش و رها کن؛ با فنر (میرایی ۰٫۴۵) برمی‌گردد سر جایش. انیمیشن قابل قطع‌شدن است چون از مقدار لحظه‌ای ادامه می‌دهد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .offset { IntOffset(offsetX.value.roundToInt(), offsetY.value.roundToInt()) }
                            .draggable(
                                dragX, Orientation.Horizontal,
                                onDragStopped = {
                                    scope.launch {
                                        offsetX.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow),
                                        )
                                    }
                                },
                            )
                            .draggable(
                                dragY, Orientation.Vertical,
                                onDragStopped = {
                                    scope.launch {
                                        offsetY.animateTo(
                                            0f,
                                            spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow),
                                        )
                                    }
                                },
                            )
                            .size(120.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("بکش من", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            val parState = rememberLazyListState()
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("پارالاکسِ اسکرول", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                LazyColumn(
                    state = parState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .padding(top = 8.dp),
                ) {
                    item {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .graphicsLayer {
                                    translationY = parState.firstVisibleItemScrollOffset * 0.35f
                                }
                                .clip(RoundedCornerShape(12.dp))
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
                                "این لایه آهسته‌تر حرکت می‌کند",
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    items(12) { i ->
                        Text(
                            "ردیف ${FaText.num(i + 1)}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text("بنچمارک سرعت رندر", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    "سه ثانیه انیمیشنِ در حال اجرا اندازه گرفته می‌شود؛ عددها از زمان واقعی فریم‌ها می‌آیند.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                if (benchRunning) {
                    val inf = rememberInfiniteTransition(label = "bench")
                    val s by inf.animateFloat(
                        0.85f, 1.15f,
                        infiniteRepeatable(tween(450), RepeatMode.Reverse),
                        label = "bench-scale",
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .graphicsLayer {
                                scaleX = s
                                scaleY = s
                            }
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        "در حال اندازه‌گیری…",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                benchText?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                }
                Button(
                    onClick = { benchRunning = true },
                    enabled = !benchRunning,
                    modifier = Modifier.padding(top = 10.dp),
                ) { Text("شروع بنچمارک سه‌ثانیه‌ای") }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text("پیکربندی فعلی (JSON)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                SelectionContainer {
                    Text(
                        jsonText,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(jsonText))
                            copied = true
                        },
                    ) { Text("کپی تنظیمات") }
                    if (copied) {
                        Text(
                            "کپی شد ✓",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** اندازه‌گیری زندهٔ FPS با پنجرهٔ نیم‌ثانیه‌ای از روی زمان واقعی فریم‌ها. */
@Composable
private fun FpsMeter(modifier: Modifier = Modifier) {
    var fps by remember { mutableStateOf(0) }
    var frameMs by remember { mutableStateOf(0.0) }
    LaunchedEffect(Unit) {
        var windowStart = 0L
        var last = 0L
        var frames = 0
        var totalMs = 0.0
        while (true) {
            withFrameNanos { t ->
                if (last == 0L) {
                    last = t
                    windowStart = t
                }
                val dt = (t - last) / 1_000_000.0
                last = t
                if (dt > 0.0) {
                    frames++
                    totalMs += dt
                }
                val elapsed = t - windowStart
                if (elapsed >= 500_000_000L && frames > 0) {
                    fps = (frames * 1_000_000_000.0 / elapsed).toInt()
                    frameMs = totalMs / frames
                    frames = 0
                    totalMs = 0.0
                    windowStart = t
                }
            }
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            FaText.num(fps),
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
        )
        Column(Modifier.padding(start = 12.dp)) {
            Text("فریم بر ثانیه", style = MaterialTheme.typography.bodyMedium)
            Text(
                "میانگین زمان فریم: ${faMs(frameMs)} هزارم‌ثانیه",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** گرادیان متحرک واقعی (فقط هنگام نمایش ساخته می‌شود تا فریم هدر نرود). */
@Composable
private fun AnimatedGradientBox(modifier: Modifier = Modifier) {
    val inf = rememberInfiniteTransition(label = "gradient")
    val shift by inf.animateFloat(
        0f, 380f,
        infiniteRepeatable(tween(2800, easing = LinearEasing), RepeatMode.Reverse),
        label = "gradient-shift",
    )
    Box(
        modifier.background(
            Brush.linearGradient(
                listOf(Color(0xFF2563EB), Color(0xFF059669), Color(0xFF8B5CF6)),
                start = Offset(-shift, 0f),
                end = Offset(560f - shift, 220f),
            )
        ),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
