package ir.javadxpro.volexturn.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.javadxpro.volexturn.core.Poll

/**
 * حباب نظرسنجی — همان شکل پاسخ سرور (serializePoll) که وب هم رندر می‌کند.
 * نوار درصد متحرک، رأی من با تیک، دوباره‌زدن روی همان گزینه رأی را پس می‌گیرد
 * (منطق سرور)، بستن فقط برای سازنده.
 */
@Composable
fun PollBubble(
    poll: Poll,
    myId: Int,
    onVote: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            poll.question,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Row(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "📊 ${FaText.num(poll.voters)} نفر رأی دادند",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (poll.multi) {
                Text(
                    "چندگزینه‌ای",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            if (poll.closed) {
                Text(
                    "بسته شده",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        for ((index, option) in poll.options.withIndex()) {
            val count = poll.counts.getOrElse(index) { 0 }
            val fraction = if (poll.total > 0) count.toFloat() / poll.total.toFloat() else 0f
            val animated by animateFloatAsState(
                targetValue = fraction,
                animationSpec = tween(450),
                label = "poll-bar-$index",
            )
            val mine = index in poll.myVotes
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    )
                    .clickable(enabled = !poll.closed) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onVote(index)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (mine) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = "رأی من",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .height(18.dp),
                        )
                    }
                    Text(
                        option,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        FaText.num(count),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(7.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Transparent),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(animated.coerceIn(0f, 1f))
                            .height(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        if (!poll.closed && poll.creatorId == myId) {
            TextButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("بستن نظرسنجی")
            }
        }
    }
}

/** ساخت نظرسنجی: سؤال + گزینه‌های قابل افزودن/حذف + چندگزینه‌ای. */
@Composable
fun CreatePollDialog(
    onDismiss: () -> Unit,
    onCreate: (question: String, options: List<String>, multi: Boolean) -> Unit,
) {
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var multi by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val cleaned = options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        when {
            question.isBlank() -> error = "سؤال نظرسنجی لازم است"
            cleaned.size < 2 -> error = "حداقل دو گزینهٔ پرشده لازم است"
            cleaned.size > 10 -> error = "حداکثر ۱۰ گزینه"
            else -> onCreate(question.trim(), cleaned, multi)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("نظرسنجی تازه") },
        text = {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 420.dp),
            ) {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text("سؤال") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                options.forEachIndexed { index, value ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { options[index] = it },
                            label = { Text("گزینهٔ ${FaText.num(index + 1)}") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (options.size > 2) {
                            IconButton(onClick = { options.removeAt(index) }) {
                                Icon(Icons.Filled.Close, contentDescription = "حذف گزینه")
                            }
                        }
                    }
                }
                if (options.size < 10) {
                    TextButton(onClick = { options.add("") }) {
                        Text("+ گزینهٔ دیگر")
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("رأی چندگانه", Modifier.weight(1f))
                    Switch(checked = multi, onCheckedChange = { multi = it })
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit) { Text("ساخت") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("لغو") }
        },
    )
}
