package ir.javadxpro.volexturn.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import ir.javadxpro.volexturn.BuildConfig
import ir.javadxpro.volexturn.call.CallManager
import ir.javadxpro.volexturn.core.ApiClient
import ir.javadxpro.volexturn.core.JvlUser
import ir.javadxpro.volexturn.core.NotifyChannels
import ir.javadxpro.volexturn.core.SessionStore
import ir.javadxpro.volexturn.core.SocketManager
import ir.javadxpro.volexturn.core.UnreadPolling

/**
 * ریشهٔ برنامه: سه وضعیت دارد — آدرس سرور نامشخص (تنظیم)، ورودنشده، و داخل برنامه.
 * بخش‌ها در نوار بالای خودِ برنامه‌اند (همان قرارداد رابط وب)، نه نوار پایین.
 */
@Composable
fun AppRoot(store: SessionStore) {
    var screen by remember {
        mutableStateOf(
            when {
                store.serverUrl == null -> "setup"
                store.token == null -> "auth"
                else -> "main"
            }
        )
    }
    var serverUrl by remember {
        mutableStateOf<String>(store.serverUrl ?: BuildConfig.DEFAULT_SERVER_URL)
    }
    var tier by remember {
        mutableStateOf<QualityTier>(
            runCatching { QualityTier.valueOf(store.qualityTier) }
                .getOrDefault(QualityTier.BALANCED)
        )
    }
    var currentUser by remember {
        mutableStateOf<JvlUser?>(store.currentUserJson()?.let { JvlUser.fromJson(it) })
    }
    var showPlayground by remember { mutableStateOf(false) }

    val quality = remember(tier) { QualityConfig.of(tier) }
    val api = remember(serverUrl) {
        ApiClient(serverUrl, store.token)
    }

    val context = LocalContext.current
    val socketManager = remember { SocketManager() }
    val callManager = remember(api, socketManager) {
        CallManager(context.applicationContext, api, socketManager)
    }
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // چرخهٔ سوکت + اعلان پس‌زمینه: فقط وقتی وارد شده‌ایم وصل/فعال‌اند.
    LaunchedEffect(screen, currentUser?.id, serverUrl) {
        val meId = currentUser?.id
        if (screen == "main" && meId != null) {
            socketManager.connect(serverUrl, meId)
            socketManager.onBanned = { _ ->
                store.logout()
                api.token = null
                currentUser = null
                screen = "auth"
            }
            runCatching { NotifyChannels.ensure(context) }
            runCatching { UnreadPolling.start(context) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            socketManager.disconnect()
            UnreadPolling.stop(context)
        }
    }

    fun applyTier(next: QualityTier) {
        tier = next
        store.qualityTier = next.name
    }

    JvlTheme(quality = quality) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(
                Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when {
                        showPlayground && screen == "main" -> PlaygroundScreen(
                            tier = tier,
                            onTierChange = ::applyTier,
                            onBack = { showPlayground = false },
                        )
                        screen == "setup" -> ServerSetupScreen(
                            initialUrl = BuildConfig.DEFAULT_SERVER_URL,
                            checker = api,
                        ) { url ->
                            store.serverUrl = url
                            serverUrl = url
                            screen = "auth"
                        }
                        screen == "auth" -> AuthScreen(api = api) { userJson, token ->
                            store.saveSession(token, userJson)
                            api.token = token
                            currentUser = JvlUser.fromJson(userJson)
                            screen = "main"
                        }
                        else -> {
                            val me = currentUser
                            if (me == null) {
                                screen = "auth"
                            } else {
                                Box(Modifier.fillMaxSize()) {
                                MainScreen(
                                    api = api,
                                    me = me,
                                    socketManager = socketManager,
                                    callManager = callManager,
                                    tier = tier,
                                    onTierChange = ::applyTier,
                                    onOpenPlayground = { showPlayground = true },
                                    onUserUpdated = { updated ->
                                        currentUser = updated
                                        store.userJson = updated.toJson().toString()
                                    },
                                    onServerChanged = { url ->
                                        store.serverUrl = url
                                        store.logout()
                                        api.token = null
                                        currentUser = null
                                        serverUrl = url
                                        screen = "auth"
                                    },
                                    onLogout = {
                                        store.logout()
                                        api.token = null
                                        currentUser = null
                                        screen = "auth"
                                    },
                                )
                                CallOverlay(callManager)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    api: ApiClient,
    me: JvlUser,
    socketManager: SocketManager,
    callManager: CallManager,
    tier: QualityTier,
    onTierChange: (QualityTier) -> Unit,
    onOpenPlayground: () -> Unit,
    onUserUpdated: (JvlUser) -> Unit,
    onServerChanged: (String) -> Unit,
    onLogout: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val messageTick by socketManager.newMessageTick.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var openChat by remember { mutableStateOf<ChatTarget?>(null) }
    val tabs = listOf("چت‌ها", "تماس‌ها", "رویدادها", "پروفایل")

    BackHandler(enabled = openChat != null) { openChat = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("JVL پلتفرم") },
                actions = {
                    IconButton(onClick = onOpenPlayground) {
                        Icon(Icons.Filled.Settings, contentDescription = "آزمایشگاه رابط کاربری")
                    }
                },
            )
        },
    ) { contentPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            val target = openChat
            if (target != null) {
                ChatScreen(
                    api = api, me = me, target = target,
                    socketManager = socketManager, callManager = callManager,
                    tick = messageTick,
                    onBack = { openChat = null },
                )
            } else {
                TabRow(
                    selectedTabIndex = tab,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    tabs.forEachIndexed { index, label ->
                        Tab(
                            selected = tab == index,
                            onClick = {
                                tab = index
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                        ) {
                            Text(label, Modifier.padding(vertical = 12.dp))
                        }
                    }
                }
                Spacer(Modifier.fillMaxWidth())
                when (tab) {
                    0 -> ChatListScreen(api = api, me = me, tick = messageTick, onOpen = { openChat = it })
                    1 -> CallsScreen(api = api)
                    2 -> EventsScreen(api = api, meId = me.id)
                    else -> ProfileScreen(
                        api = api,
                        me = me,
                        tier = tier,
                        onTierChange = onTierChange,
                        onOpenPlayground = onOpenPlayground,
                        onUserUpdated = onUserUpdated,
                        onServerChanged = onServerChanged,
                        onLogout = onLogout,
                    )
                }
            }
        }
    }
}
