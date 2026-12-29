package ir.javadxpro.volexturn.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import ir.javadxpro.volexturn.call.CallManager
import ir.javadxpro.volexturn.core.ApiClient
import ir.javadxpro.volexturn.core.ApiException
import ir.javadxpro.volexturn.core.ChatMessage
import ir.javadxpro.volexturn.core.GroupInfo
import ir.javadxpro.volexturn.core.JvlUser
import ir.javadxpro.volexturn.core.PhoneHashing
import ir.javadxpro.volexturn.core.SocketManager
import ir.javadxpro.volexturn.core.UriRequestBody
import ir.javadxpro.volexturn.core.strOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** مقصد گفتگو: یک نفر یا یک گروه. */
sealed interface ChatTarget {
    data class Peer(val user: JvlUser) : ChatTarget
    data class Group(val group: GroupInfo) : ChatTarget

    fun title(): String = when (this) {
        is Peer -> user.displayName
        is Group -> group.name
    }
}

private fun errText(e: Exception, fallback: String): String =
    (e as? ApiException)?.message ?: fallback

/* ───────────────── فهرست گفتگوها ───────────────── */

@Composable
fun ChatListScreen(
    api: ApiClient,
    me: JvlUser,
    tick: Int,
    onOpen: (ChatTarget) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<JvlUser>>(emptyList()) }
    var groups by remember { mutableStateOf<List<GroupInfo>>(emptyList()) }
    var unread by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var showCreateGroup by remember { mutableStateOf(false) }
    var syncMatches by remember { mutableStateOf<List<JvlUser>?>(null) }
    var syncing by remember { mutableStateOf(false) }

    suspend fun loadAll(showLoading: Boolean = true) {
        if (showLoading) loading = true
        try {
            val us = api.getArray("/users")
            users = (0 until us.length())
                .map { JvlUser.fromJson(us.getJSONObject(it)) }
                .filter { it.id != me.id }
            val gs = api.getArray("/my_groups")
            groups = (0 until gs.length()).map { GroupInfo.fromJson(gs.getJSONObject(it)) }
            val un = api.getObject("/unread_counts/${me.id}")
            val map = mutableMapOf<Int, Int>()
            val keyIter = un.keys()
            while (keyIter.hasNext()) {
                val key = keyIter.next().toString()
                map[key.toIntOrNull() ?: 0] = un.optInt(key)
            }
            unread = map
            error = null
        } catch (e: Exception) {
            error = errText(e, "بارگیری ناموفق بود")
        } finally {
            loading = false
        }
    }

    suspend fun syncContacts() {
        syncing = true
        try {
            val hashes = withContext(Dispatchers.IO) {
                val numbers = mutableListOf<String>()
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    null, null, null,
                )?.use { cursor ->
                    val idx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    if (idx >= 0) {
                        while (cursor.moveToNext()) {
                            cursor.getString(idx)?.let { numbers.add(it) }
                        }
                    }
                }
                // فقط هش از گوشی بیرون می‌رود، دقیقاً مثل وب.
                numbers.map { PhoneHashing.phoneHash(it) }.filter { it.isNotEmpty() }.distinct()
            }
            if (hashes.isEmpty()) {
                error = "شماره‌ای در مخاطبین پیدا نشد"
                syncMatches = emptyList()
            } else {
                val resp = api.postJson(
                    "/contacts_lookup",
                    JSONObject().put("hashes", JSONArray(hashes)),
                )
                val arr = resp.optJSONArray("matches")
                syncMatches = if (arr == null) emptyList() else (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    JvlUser(
                        id = o.optInt("id"),
                        username = o.optString("username"),
                        fullName = o.optString("full_name"),
                        avatar = o.strOrNull("avatar"),
                        isOnline = o.optBoolean("is_online", false),
                    )
                }
            }
        } catch (e: Exception) {
            error = errText(e, "همگام‌سازی ناموفق بود")
        } finally {
            syncing = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) scope.launch { syncContacts() }
        else error = "دسترسی به مخاطبین داده نشد"
    }

    LaunchedEffect(Unit) {
        loadAll()
        // فهرست هر ۸ ثانیه تازه می‌شود؛ در گفتگوی باز این فاصله ۳ ثانیه است.
        while (true) {
            delay(8000)
            loadAll(showLoading = false)
        }
    }

    // پیام تازه از سوکت رسید؟ فهرست را همان لحظه تازه کن (پولینگ پشتیبان می‌ماند).
    LaunchedEffect(tick) {
        if (tick > 0) loadAll(showLoading = false)
    }

    val filteredUsers = if (query.isBlank()) users else users.filter {
        it.displayName.contains(query, ignoreCase = true) ||
            it.username.contains(query, ignoreCase = true)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("جستجو") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { scope.launch { loadAll(false) } }) {
                Icon(Icons.Filled.Refresh, contentDescription = "تازه‌سازی")
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showCreateGroup = true }) { Text("+ گروه تازه") }
            TextButton(
                onClick = {
                    if (ContextCompat.checkSelfPermission(
                            context, Manifest.permission.READ_CONTACTS,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        scope.launch { syncContacts() }
                    } else {
                        permissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                    }
                },
            ) {
                Text(if (syncing) "در حال بررسی…" else "👥 همگام‌سازی مخاطبین گوشی")
            }
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        syncMatches?.let { matches ->
            SectionHeader("از مخاطبین گوشی در JVL")
            if (matches.isEmpty()) {
                Text(
                    "هیچ‌کدام از مخاطبین گوشی‌ات در JVL حساب ندارند.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    for (user in matches) {
                        UserRow(user, 0, api) { onOpen(ChatTarget.Peer(user)) }
                    }
                }
            }
        }

        when {
            loading && users.isEmpty() && groups.isEmpty() -> LoadingBox()
            users.isEmpty() && groups.isEmpty() && query.isBlank() && syncMatches == null ->
                EmptyState("🗨", "هنوز کسی اینجا نیست.\nبا یکی از کاربران گفتگو را شروع کن.")
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (groups.isNotEmpty()) {
                    item { SectionHeader("گروه‌های من") }
                    items(groups, key = { "g${it.id}" }) { group ->
                        GroupRow(group, api) { onOpen(ChatTarget.Group(group)) }
                    }
                }
                if (filteredUsers.isNotEmpty()) {
                    item { SectionHeader("کاربران") }
                    items(filteredUsers, key = { "u${it.id}" }) { user ->
                        UserRow(user, unread[user.id] ?: 0, api) { onOpen(ChatTarget.Peer(user)) }
                    }
                }
                if (filteredUsers.isEmpty() && query.isNotBlank()) {
                    item {
                        Text(
                            "کسی با این نام پیدا نشد.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }
    }

    if (showCreateGroup) {
        CreateGroupDialog(
            api = api,
            users = users,
            onDismiss = { showCreateGroup = false },
            onCreated = {
                showCreateGroup = false
                scope.launch { loadAll(false) }
            },
        )
    }
}

@Composable
private fun UserRow(user: JvlUser, unreadCount: Int, api: ApiClient, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarView(user.displayName, api.filesUrl("profiles", user.avatar), api.token)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(
                user.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "@${user.username}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (user.isOnline) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF34D399)),
            )
        }
        if (unreadCount > 0) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(
                    FaText.num(unreadCount),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun GroupRow(group: GroupInfo, api: ApiClient, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarView(group.name, null, null)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(
                group.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${FaText.num(group.membersCount)} عضو" +
                    if (group.lastContent.isNotBlank()) " • ${group.lastContent}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (group.unread > 0) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(
                    FaText.num(group.unread),
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun CreateGroupDialog(
    api: ApiClient,
    users: List<JvlUser>,
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<Int>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("گروه تازه") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("نام گروه") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(
                    Modifier
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                ) {
                    for (user in users) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (user.id in selected) selected.remove(user.id)
                                    else selected.add(user.id)
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = user.id in selected,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        if (user.id !in selected) selected.add(user.id)
                                    } else {
                                        selected.remove(user.id)
                                    }
                                },
                            )
                            Text(user.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && name.isNotBlank(),
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val resp = api.postJson(
                                "/create_group",
                                JSONObject()
                                    .put("name", name.trim())
                                    .put("members", JSONArray(selected.toList()))
                                    .put("is_public", false),
                            )
                            if (resp.optBoolean("success", false)) onCreated()
                            else error = resp.optString("message").ifEmpty { "ساخت گروه ناموفق بود" }
                        } catch (e: Exception) {
                            error = errText(e, "ساخت گروه ناموفق بود")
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

/* ───────────────── گفتگو ───────────────── */

@Composable
fun ChatScreen(
    api: ApiClient,
    me: JvlUser,
    target: ChatTarget,
    socketManager: SocketManager,
    callManager: CallManager,
    tick: Int,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember(target) { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var input by remember(target) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showPoll by remember { mutableStateOf(false) }
    var playing by remember(target) { mutableStateOf<Pair<String, String>?>(null) }
    var lastTypingSent by remember(target) { mutableStateOf(0L) }
    val listState = rememberLazyListState()

    val stickToBottom by remember(target) {
        derivedStateOf {
            messages.isEmpty() || listState.firstVisibleItemIndex >= messages.size - 2
        }
    }

    suspend fun load() {
        try {
            val arr = when (target) {
                is ChatTarget.Peer -> api.getArray("/messages/${me.id}/${target.user.id}")
                is ChatTarget.Group -> api.getArray("/group_messages/${target.group.id}")
            }
            val list = (0 until arr.length()).map { ChatMessage.fromJson(arr.getJSONObject(it)) }
            messages = list
            if (target is ChatTarget.Peer &&
                list.any { it.senderId == target.user.id && !it.seen }
            ) {
                runCatching { api.postJson("/seen_messages/${target.user.id}") }
            }
        } catch (e: Exception) {
            if (messages.isEmpty()) error = errText(e, "بارگیری پیام‌ها ناموفق بود")
        }
    }

    LaunchedEffect(target) {
        load()
        while (true) {
            delay(3000)
            load()
        }
    }

    LaunchedEffect(messages.size) {
        if (stickToBottom && messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    // پیام تازه از سوکت: همین گفتگو را همان لحظه تازه کن.
    LaunchedEffect(tick) {
        if (tick > 0) load()
    }

    fun destinationFields(): MutableMap<String, String> {
        val fields = mutableMapOf<String, String>()
        when (target) {
            is ChatTarget.Peer -> fields["receiver_id"] = target.user.id.toString()
            is ChatTarget.Group -> fields["group_id"] = target.group.id.toString()
        }
        return fields
    }

    fun appendFrom(resp: JSONObject) {
        val msg = resp.optJSONObject("message")?.let { ChatMessage.fromJson(it) }
        if (msg != null) messages = messages + msg else scope.launch { load() }
    }

    fun sendText() {
        if (sending || input.isBlank()) return
        val text = input
        input = ""
        sending = true
        scope.launch {
            try {
                val fields = destinationFields()
                fields["content"] = text
                val resp = api.postMultipart("/send_message", fields)
                appendFrom(resp)
            } catch (e: Exception) {
                error = errText(e, "ارسال ناموفق بود")
                input = text
            } finally {
                sending = false
            }
        }
    }

    val attachLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null && !sending) {
            sending = true
            scope.launch {
                try {
                    val (fileName, mime) = fileInfo(context, uri)
                    val body = UriRequestBody(context.contentResolver, uri, mime)
                    val fields = destinationFields()
                    fields["content"] = input.trim()
                    val resp = api.postMultipart("/send_message", fields, body, fileName)
                    appendFrom(resp)
                    input = ""
                } catch (e: Exception) {
                    error = errText(e, "آپلود ناموفق بود")
                } finally {
                    sending = false
                }
            }
        }
    }

    fun vote(pollId: Int, option: Int) {
        scope.launch {
            try {
                // نام فیلد روی سرور «option» است، نه option_idx.
                api.postJson("/poll_vote/$pollId", JSONObject().put("option", option))
                load()
            } catch (e: Exception) {
                error = errText(e, "ثبت رأی ناموفق بود")
            }
        }
    }

    fun closePoll(pollId: Int) {
        scope.launch {
            try {
                api.postJson("/close_poll/$pollId")
                load()
            } catch (e: Exception) {
                error = errText(e, "بستن نظرسنجی ناموفق بود")
            }
        }
    }

    var pendingVideoCall by remember { mutableStateOf<Boolean?>(null) }
    val callPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val video = pendingVideoCall
        pendingVideoCall = null
        val peer = (target as? ChatTarget.Peer)?.user
        if (video != null && peer != null) {
            if (result.values.all { it }) callManager.startOutgoing(peer, video)
            else error = "دسترسی میکروفون/دوربین داده نشد"
        }
    }

    fun tryStartCall(video: Boolean) {
        val peer = (target as? ChatTarget.Peer)?.user ?: return
        if (!peer.isOnline) {
            error = "${peer.displayName} الان آفلاین است"
            return
        }
        val wanted = if (video) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) callManager.startOutgoing(peer, video)
        else {
            pendingVideoCall = video
            callPermLauncher.launch(missing.toTypedArray())
        }
    }

    val typingEvent by socketManager.typingFlow.collectAsState()
    val peerTyping = typingEvent?.let { ev ->
        (System.currentTimeMillis() - ev.atMs < 4000) && when (target) {
            is ChatTarget.Peer -> ev.from == target.user.id && ev.scope == "user"
            is ChatTarget.Group -> ev.scope == "group" && ev.to == target.group.id && ev.from != me.id
        }
    } ?: false

    val subtitle = if (peerTyping) "در حال نوشتن…" else when (target) {
        is ChatTarget.Peer ->
            if (target.user.isOnline) "آنلاین" else "@${target.user.username}"
        is ChatTarget.Group -> "${FaText.num(target.group.membersCount)} عضو"
    }

    val playingNow = playing
    if (playingNow != null) {
        VideoPlayerScreen(url = playingNow.first, title = playingNow.second, onBack = { playing = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "بازگشت",
                    // در چیدمان راست‌به‌چپ جهت پیکان خودکار برعکس می‌شود.
                )
            }
            AvatarView(
                target.title(),
                avatarUrl = if (target is ChatTarget.Peer) {
                    api.filesUrl("profiles", target.user.avatar)
                } else null,
                token = api.token,
                size = 40.dp,
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    target.title(),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (target is ChatTarget.Peer) {
                IconButton(onClick = { tryStartCall(false) }) { Text("📞") }
                IconButton(onClick = { tryStartCall(true) }) { Text("🎥") }
            }
        }
        HorizontalDivider()
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    msg = msg,
                    mine = msg.senderId == me.id,
                    myId = me.id,
                    isGroup = target is ChatTarget.Group,
                    api = api,
                    onVote = { idx -> msg.poll?.let { vote(it.id, idx) } },
                    onClosePoll = { msg.poll?.let { closePoll(it.id) } },
                    onOpenFile = {
                        val url = api.filesUrl("chat", msg.filePath)
                        if (msg.fileType == "video" && url != null) {
                            playing = url to (msg.fileName ?: "ویدیو")
                        } else {
                            openExternal(context, url)
                        }
                    },
                )
            }
        }
        if (showPoll) {
            CreatePollDialog(
                onDismiss = { showPoll = false },
                onCreate = { question, options, multi ->
                    scope.launch {
                        try {
                            val body = JSONObject()
                                .put("question", question)
                                .put("options", JSONArray(options))
                                .put("multi", multi)
                            when (target) {
                                is ChatTarget.Peer -> body.put("receiver_id", target.user.id)
                                is ChatTarget.Group -> body.put("group_id", target.group.id)
                            }
                            api.postJson("/create_poll", body)
                            showPoll = false
                            load()
                        } catch (e: Exception) {
                            error = errText(e, "ساخت نظرسنجی ناموفق بود")
                        }
                    }
                },
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { attachLauncher.launch("*/*") }) {
                Icon(Icons.Filled.AttachFile, contentDescription = "پیوست فایل")
            }
            IconButton(onClick = { showPoll = true }) {
                Text("📊")
            }
            OutlinedTextField(
                value = input,
                onValueChange = { value ->
                    input = value
                    error = null
                    val now = System.currentTimeMillis()
                    if (value.isNotEmpty() && now - lastTypingSent > 2500) {
                        lastTypingSent = now
                        val (toId, scope) = when (target) {
                            is ChatTarget.Peer -> target.user.id to "user"
                            is ChatTarget.Group -> target.group.id to "group"
                        }
                        socketManager.emitTyping(me.id, toId, scope, me.fullName)
                    }
                },
                placeholder = { Text("پیام بنویس…") },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = { sendText() },
                ),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = ::sendText,
                enabled = !sending && input.isNotBlank(),
            ) {
                if (sending) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "ارسال")
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(
    msg: ChatMessage,
    mine: Boolean,
    myId: Int,
    isGroup: Boolean,
    api: ApiClient,
    onVote: (Int) -> Unit,
    onClosePoll: () -> Unit,
    onOpenFile: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp, topEnd = 16.dp,
                bottomStart = if (mine) 4.dp else 16.dp,
                bottomEnd = if (mine) 16.dp else 4.dp,
            ),
            color = if (mine) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Column(Modifier.padding(10.dp)) {
                if (!mine && isGroup && msg.senderName.isNotBlank()) {
                    Text(
                        msg.senderName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                val poll = msg.poll
                if (poll != null) {
                    PollBubble(poll, myId, onVote, onClosePoll)
                } else if (msg.fileType == "image" && msg.filePath != null) {
                    val url = api.filesUrl("chat", msg.filePath)
                    if (url != null) {
                        RemoteBitmap(
                            url,
                            api.token,
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
                        )
                    }
                    if (msg.content.isNotBlank()) {
                        Text(
                            msg.content,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                } else if (msg.filePath != null && msg.fileType != null) {
                    FileTile(msg, onOpenFile)
                    if (msg.content.isNotBlank()) {
                        Text(
                            msg.content,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                } else if (msg.content.isNotBlank()) {
                    Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        FaText.timeOf(msg.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (mine) {
                        Text(
                            if (msg.seen) "✓✓" else "✓",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (msg.seen) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileTile(msg: ChatMessage, onOpen: () -> Unit) {
    val (icon, label) = when (msg.fileType) {
        "video" -> "🎬" to "ویدیو"
        "audio" -> "🎵" to "فایل صوتی"
        "image" -> "🖼" to "عکس"
        else -> "📄" to "فایل"
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() },
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(icon, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    msg.fileName ?: "فایل",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("باز کردن", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun fileInfo(context: Context, uri: Uri): Pair<String, String> {
    var name = "file"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) {
            val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) it.getString(idx)?.takeIf { n -> n.isNotBlank() }?.let { name = it }
        }
    }
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    return name to mime
}

private fun openExternal(context: Context, url: String?) {
    if (url.isNullOrEmpty()) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        // برنامه‌ای برای بازکردن نیست؛ ساکت می‌مانیم تا کرش نشود.
    }
}
