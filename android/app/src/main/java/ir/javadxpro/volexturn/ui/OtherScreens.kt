package ir.javadxpro.volexturn.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ir.javadxpro.volexturn.core.ApiClient
import ir.javadxpro.volexturn.core.ApiException
import ir.javadxpro.volexturn.core.CallEntry
import ir.javadxpro.volexturn.core.JvlEvent
import ir.javadxpro.volexturn.core.JvlUser
import ir.javadxpro.volexturn.core.ServerUrl
import ir.javadxpro.volexturn.core.UriRequestBody
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun errText(e: Exception, fallback: String): String =
    (e as? ApiException)?.message ?: fallback

/* ───────────────── رویدادها ───────────────── */

@Composable
fun EventsScreen(api: ApiClient, meId: Int) {
    val scope = rememberCoroutineScope()
    var events by remember { mutableStateOf<List<JvlEvent>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            val arr = api.getArray("/events")
            events = (0 until arr.length()).map { JvlEvent.fromJson(arr.getJSONObject(it)) }
            error = null
        } catch (e: Exception) {
            error = errText(e, "بارگیری رویدادها ناموفق بود")
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        load()
        while (true) {
            delay(15000)
            load()
        }
    }

    fun rsvp(id: Int, status: String) {
        scope.launch {
            try {
                // وضعیت خالی یعنی لغو حضور (قرارداد سرور).
                api.postJson("/event_rsvp/$id", JSONObject().put("status", status))
                load()
            } catch (e: Exception) {
                error = errText(e, "ثبت حضور ناموفق بود")
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "رویدادهای آینده اول می‌آیند.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { showCreate = true }) { Text("+ رویداد تازه") }
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
        when {
            loading && events.isEmpty() -> LoadingBox()
            events.isEmpty() -> EmptyState("📅", "هنوز رویدادی نیست.\nاولی را تو بساز.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(events, key = { it.id }) { ev ->
                    GlassCard(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                ev.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            if (ev.isPast) {
                                Text(
                                    "تمام شده",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            "🕐 ${FaText.digitsText(ev.startsAt)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (ev.place.isNotBlank()) {
                            Text(
                                "📍 ${ev.place}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Text(
                            "میزبان: ${ev.hostName}" +
                                (if (ev.isPublic) " • عمومی" else " • خصوصی"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (ev.description.isNotBlank()) {
                            Text(
                                ev.description,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        Text(
                            "✓ می‌آیند: ${FaText.num(ev.going)}   •   شاید: ${FaText.num(ev.maybe)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        if (!ev.isPast) {
                            Row(Modifier.padding(top = 8.dp)) {
                                if (ev.myRsvp == "going") {
                                    Button(onClick = { rsvp(ev.id, "going") }) { Text("می‌آیم ✓") }
                                } else {
                                    OutlinedButton(onClick = { rsvp(ev.id, "going") }) { Text("می‌آیم") }
                                }
                                Spacer(Modifier.size(8.dp))
                                if (ev.myRsvp == "maybe") {
                                    Button(onClick = { rsvp(ev.id, "maybe") }) { Text("شاید ✓") }
                                } else {
                                    OutlinedButton(onClick = { rsvp(ev.id, "maybe") }) { Text("شاید") }
                                }
                                if (ev.myRsvp != null) {
                                    Spacer(Modifier.size(8.dp))
                                    TextButton(onClick = { rsvp(ev.id, "") }) { Text("لغو حضور") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        CreateEventDialog(
            api = api,
            onDismiss = { showCreate = false },
            onCreated = {
                showCreate = false
                scope.launch { load() }
            },
        )
    }
}

@Composable
private fun CreateEventDialog(
    api: ApiClient,
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var startsAt by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("رویداد تازه") },
        text = {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(max = 440.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("توضیح (اختیاری)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = place,
                    onValueChange = { place = it },
                    label = { Text("مکان (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = startsAt,
                    onValueChange = { startsAt = it },
                    label = { Text("زمان شروع") },
                    placeholder = { Text("2026-11-01 18:00:00") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("عمومی باشد", Modifier.weight(1f))
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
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
            TextButton(
                enabled = !busy && title.isNotBlank() && startsAt.isNotBlank(),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val resp = api.postJson(
                                "/create_event",
                                JSONObject()
                                    .put("title", title.trim())
                                    .put("description", description.trim())
                                    .put("place", place.trim())
                                    .put("starts_at", startsAt.trim())
                                    .put("is_public", isPublic),
                            )
                            if (resp.optBoolean("success", false)) onCreated()
                            else error = resp.optString("message").ifEmpty { "ساخت رویداد ناموفق بود" }
                        } catch (e: Exception) {
                            error = errText(e, "ساخت رویداد ناموفق بود")
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("ساخت") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("لغو") }
        },
    )
}

/* ───────────────── تاریخچهٔ تماس ───────────────── */

@Composable
fun CallsScreen(api: ApiClient) {
    val scope = rememberCoroutineScope()
    var calls by remember { mutableStateOf<List<CallEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    suspend fun load() {
        try {
            val arr = api.getArray("/call_history?limit=100")
            calls = (0 until arr.length()).map { CallEntry.fromJson(arr.getJSONObject(it)) }
            error = null
        } catch (e: Exception) {
            error = errText(e, "بارگیری تاریخچه ناموفق بود")
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        GlassCard(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Text(
                "📞 تماس‌گرفتن در اپ نیتیو هنوز فعال نیست. این فهرست، تماس‌هایی است " +
                    "که از نسخهٔ وب ثبت شده‌اند؛ هرکس فقط تاریخچهٔ خودش را می‌بیند و پاک می‌کند.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "تاریخچهٔ تماس‌های من",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (calls.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("پاک‌کردن همه") }
            }
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        when {
            loading && calls.isEmpty() -> LoadingBox()
            calls.isEmpty() -> EmptyState("📞", "هنوز تماسی ثبت نشده.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(calls, key = { it.id }) { call ->
                    GlassCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (call.kind == "video") "🎥" else "🎙️",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Column(
                                Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp),
                            ) {
                                Text(
                                    call.peerName.ifBlank { "کاربر ${FaText.num(call.peerId)}" },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    buildString {
                                        append(if (call.direction == "out") "خروجی" else "ورودی")
                                        append(" • ")
                                        append(FaText.callStatus(call.status))
                                        if (call.status == "answered" && call.durationSec > 0) {
                                            append(" • ")
                                            append(FaText.duration(call.durationSec))
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                FaText.dateOf(call.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        try {
                                            api.delete("/call_history/${call.id}")
                                            load()
                                        } catch (e: Exception) {
                                            error = errText(e, "حذف ناموفق بود")
                                        }
                                    }
                                },
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "حذف این ردیف")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("پاک‌کردن همه؟") },
            text = { Text("تاریخچهٔ تماس‌های من کامل پاک می‌شود. تاریخچهٔ طرف مقابل دست نمی‌خورد.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        scope.launch {
                            try {
                                api.delete("/call_history")
                                load()
                            } catch (e: Exception) {
                                error = errText(e, "پاک‌کردن ناموفق بود")
                            }
                        }
                    },
                ) { Text("پاک کن") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("لغو") }
            },
        )
    }
}

/* ───────────────── پروفایل ───────────────── */

@Composable
fun ProfileScreen(
    api: ApiClient,
    me: JvlUser,
    tier: QualityTier,
    onTierChange: (QualityTier) -> Unit,
    onOpenPlayground: () -> Unit,
    onUserUpdated: (JvlUser) -> Unit,
    onServerChanged: (String) -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(me.id) { mutableStateOf(me.fullName) }
    var bio by remember(me.id) { mutableStateOf(me.bio) }
    var serverUrl by remember { mutableStateOf(api.baseUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }

    suspend fun refreshMe(fallbackName: String, fallbackBio: String) {
        try {
            val arr = api.getArray("/users")
            val fresh = (0 until arr.length())
                .map { JvlUser.fromJson(arr.getJSONObject(it)) }
                .firstOrNull { it.id == me.id }
            if (fresh != null) onUserUpdated(fresh)
            else onUserUpdated(me.copy(fullName = fallbackName, bio = fallbackBio))
        } catch (e: Exception) {
            onUserUpdated(me.copy(fullName = fallbackName, bio = fallbackBio))
        }
    }

    fun saveProfile() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                api.postMultipart(
                    "/update_profile",
                    mapOf("full_name" to name.trim(), "bio" to bio.trim()),
                )
                refreshMe(name.trim(), bio.trim())
                saved = true
                error = null
            } catch (e: Exception) {
                error = errText(e, "ذخیره ناموفق بود")
            } finally {
                busy = false
            }
        }
    }

    val avatarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val resolver = context.contentResolver
                    var fileName = "avatar.jpg"
                    resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) {
                            val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) it.getString(idx)?.let { n -> fileName = n }
                        }
                    }
                    val mime = resolver.getType(uri) ?: "image/*"
                    api.postMultipart(
                        "/update_profile",
                        mapOf("full_name" to name.trim(), "bio" to bio.trim()),
                        UriRequestBody(resolver, uri, mime),
                        fileName,
                    )
                    refreshMe(name.trim(), bio.trim())
                    saved = true
                    error = null
                } catch (e: Exception) {
                    error = errText(e, "آپلود عکس ناموفق بود")
                } finally {
                    busy = false
                }
            }
        }
    }

    fun changeServer() {
        val normalized = ServerUrl.normalize(serverUrl)
        if (normalized == null || !ServerUrl.isValidHttp(normalized)) {
            error = "آدرس سرور معتبر نیست"
            return
        }
        busy = true
        scope.launch {
            val ok = api.health(normalized)
            busy = false
            if (ok) onServerChanged(normalized)
            else error = "سرور روی این آدرس پاسخ نداد"
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarView(
                me.displayName,
                api.filesUrl("profiles", me.avatar),
                api.token,
                size = 72.dp,
                modifier = Modifier.clickable { avatarLauncher.launch("image/*") },
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text(me.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("@${me.username}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (me.role == "admin") "🛡️ مدیر" else "کاربر",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(
            "برای تغییر عکس پروفایل روی آن بزن.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        SectionHeader("ویرایش پروفایل")
        OutlinedTextField(
            value = name,
            onValueChange = { name = it; saved = false },
            label = { Text("نام نمایشی") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = bio,
            onValueChange = { bio = it; saved = false },
            label = { Text("بیو") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        )
        Button(
            onClick = ::saveProfile,
            enabled = !busy && name.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .height(48.dp),
        ) { Text(if (busy) "در حال ذخیره…" else "ذخیره تغییرات") }

        SectionHeader("کیفیت رندر")
        QualitySelector(tier, onTierChange)
        Text(
            "سبک یعنی بدون بلور و با سایهٔ کم؛ فوق‌العاده یعنی بلور و گرادیان متحرک کامل. " +
                "روی گوشی‌های ضعیف‌تر سبک را انتخاب کن.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = onOpenPlayground,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) { Text("🧪 آزمایشگاه رابط کاربری") }

        SectionHeader("سرور")
        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            label = { Text("آدرس سرور") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = ::changeServer,
            enabled = !busy,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .height(48.dp),
        ) { Text("ذخیره آدرس و اتصال دوباره") }
        Text(
            "با تغییر آدرس سرور از حساب فعلی خارج می‌شوی (توکن سرور قبلی روی سرور تازه معتبر نیست).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        if (saved) {
            Text(
                "ذخیره شد ✓",
                color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        TextButton(
            onClick = onLogout,
            modifier = Modifier.padding(top = 20.dp),
        ) {
            Text("خروج از حساب", color = MaterialTheme.colorScheme.error)
        }
    }
}

/** کلیک‌پذیرکردن آواتار بدون تحمیل شکل خاص. */
private fun Modifier.clickableAvatar(onClick: () -> Unit): Modifier =
    this.then(androidx.compose.foundation.clickable { onClick() })
