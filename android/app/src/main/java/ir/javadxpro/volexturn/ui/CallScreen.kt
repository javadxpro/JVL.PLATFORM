package ir.javadxpro.volexturn.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import ir.javadxpro.volexturn.call.CallManager
import ir.javadxpro.volexturn.call.CallState
import kotlinx.coroutines.delay
import stream.webrtc.android.SurfaceViewRenderer

/**
 * پوشش تماس روی کل برنامه: زنگ ورودی یا صفحهٔ تماس جاری.
 * وقتی IDLE است هیچ‌چیز نشان نمی‌دهد (به‌جز نوار کوتاهِ پیام پایان تماس).
 */
@Composable
fun CallOverlay(manager: CallManager) {
    val state by manager.state.collectAsState()
    val endMessage by manager.endMessage.collectAsState()

    LaunchedEffect(endMessage) {
        if (endMessage != null) {
            delay(3500)
            manager.clearEndMessage()
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (state) {
            CallState.INCOMING -> IncomingCallUi(manager)
            CallState.CALLING, CallState.CONNECTING, CallState.CONNECTED ->
                OngoingCallUi(manager, state)
            CallState.IDLE -> {}
        }
        endMessage?.let { msg ->
            Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp),
            ) {
                Text(
                    msg,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun IncomingCallUi(manager: CallManager) {
    val context = LocalContext.current
    val peerName by manager.peerName.collectAsState()
    val isVideo by manager.isVideo.collectAsState()
    var pendingAnswer by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            vibrator?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 400, 600), 0)
            )
        } catch (e: Exception) { /* ignore */ }
    }
    DisposableEffect(Unit) {
        onDispose {
            try {
                (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.cancel()
            } catch (e: Exception) { /* ignore */ }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (pendingAnswer) {
            pendingAnswer = false
            if (result.values.all { it }) manager.answer() else manager.reject()
        }
    }

    fun doAnswer() {
        val wanted = if (isVideo) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) manager.answer()
        else {
            pendingAnswer = true
            permLauncher.launch(missing.toTypedArray())
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AvatarView(peerName, null, null, size = 96.dp)
            Text(
                peerName.ifBlank { "تماس ورودی" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                if (isVideo) "تماس تصویری ورودی" else "تماس صوتی ورودی",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(
                Modifier.padding(top = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                CallRoundButton("📞", MaterialTheme.colorScheme.error) { manager.reject() }
                CallRoundButton("📞", MaterialTheme.colorScheme.secondary) { doAnswer() }
            }
            Row(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                Text("رد", style = MaterialTheme.typography.bodySmall)
                Text("پاسخ", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun OngoingCallUi(manager: CallManager, state: CallState) {
    val peerName by manager.peerName.collectAsState()
    val isVideo by manager.isVideo.collectAsState()
    val muted by manager.muted.collectAsState()
    val speaker by manager.speaker.collectAsState()
    var elapsedSec by remember(state) { mutableIntStateOf(0) }

    LaunchedEffect(state) {
        while (state == CallState.CONNECTED) {
            val at = manager.connectedAtMs.value
            elapsedSec = if (at > 0) ((System.currentTimeMillis() - at) / 1000).toInt() else 0
            delay(500)
        }
    }

    val statusText = when (state) {
        CallState.CALLING -> "در حال تماس…"
        CallState.CONNECTING -> "در حال اتصال…"
        else -> FaText.digitsText(
            String.format(
                "%02d:%02d",
                elapsedSec / 60,
                elapsedSec % 60,
            )
        )
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            if (isVideo) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).apply { manager.attachRemote(this) }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(14.dp)
                        .size(width = 112.dp, height = 152.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceViewRenderer(ctx).apply { manager.attachLocal(this) }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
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
                    AvatarView(peerName, null, null, size = 110.dp)
                }
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    peerName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isVideo) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimary,
                )
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    Modifier.padding(top = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CallRoundButton(if (muted) "🔇" else "🎙️", MaterialTheme.colorScheme.surfaceVariant) {
                        manager.toggleMute()
                    }
                    CallRoundButton(if (speaker) "🔊" else "🔉", MaterialTheme.colorScheme.surfaceVariant) {
                        manager.toggleSpeaker()
                    }
                    // قطع: گوشی وارونه
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .size(68.dp)
                            .clickable { manager.hangUp() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                "📞",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.graphicsLayer { rotationZ = 135f },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallRoundButton(icon: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = color,
        modifier = Modifier
            .size(64.dp)
            .clickable { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(icon, style = MaterialTheme.typography.headlineSmall)
        }
    }
}
