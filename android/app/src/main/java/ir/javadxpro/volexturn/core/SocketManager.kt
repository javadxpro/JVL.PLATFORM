package ir.javadxpro.volexturn.core

import io.socket.client.IO
import io.socket.client.Socket
import io.socket.emitter.Emitter
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** یک رویداد تایپینگ از سرور؛ ChatScreen خودش تشخیص می‌دهد مال گفتگوی باز هست یا نه. */
data class TypingEvent(
    val from: Int,
    val to: Int,
    val scope: String,
    val name: String,
    val atMs: Long,
)

/**
 * سوکت بلادرنگ نیتیو روی همان قرارداد وب/سرور (server/realtime.js):
 *
 * احراز سوکت روی سرور با لفظ «join» و user_id است (توکن در هندشیک نیست)،
 * پس همین کلاینت جاوای socket.io هم بی‌تغییر کار می‌کند.
 *
 * نقش‌ها: پیام تازه (new_message/message_updated)، حضور (user_status)،
 * تایپینگ، و سیگنال تماس. اگر سوکت قطع باشد پولینگ REST ادامه می‌دهد —
 * سوکت «لایهٔ سرعت» است نه تنها مسیر. قطع‌و‌وصل خودکار را خود کلاینت می‌کند.
 */
class SocketManager {

    private var socket: Socket? = null

    /** وصل است؟ فقط برای نمایش وضعیت؛ منطق برنامه به آن گره نخورده. */
    val connectedFlow = MutableStateFlow(false)

    /** شناسه‌های آنلاین از آخرین user_status سرور. */
    val onlineIdsFlow = MutableStateFlow<Set<Int>>(emptySet())

    /** با هر پیام تازه بالا می‌رود؛ صفحه‌ها با این به‌روز می‌شوند. */
    val newMessageTick = MutableStateFlow(0)

    /** آخرین رویداد تایپینگ (هر فرستنده‌ای؛ مصرف‌کننده فیلتر می‌کند). */
    val typingFlow = MutableStateFlow<TypingEvent?>(null)

    /* هندلرهای تماس را CallManager پر می‌کند. */
    var onCallOffer: ((JSONObject) -> Unit)? = null
    var onCallAccept: ((JSONObject) -> Unit)? = null
    var onCallSignal: ((JSONObject) -> Unit)? = null
    var onCallReject: ((JSONObject) -> Unit)? = null
    var onCallEnd: ((JSONObject) -> Unit)? = null
    var onBanned: ((String) -> Unit)? = null

    @Synchronized
    fun connect(baseUrl: String, userId: Int) {
        disconnect()
        try {
            val opts = IO.Options().apply {
                forceNew = true
                transports = arrayOf("websocket")
                reconnection = true
                reconnectionAttempts = 30
                reconnectionDelay = 2000
            }
            val s = IO.socket(baseUrl, opts)
            socket = s

            s.on(Socket.EVENT_CONNECT, Emitter.Listener {
                try {
                    s.emit("join", JSONObject().put("user_id", userId))
                } catch (e: Exception) { /* ignore */ }
                connectedFlow.value = true
            })
            s.on(Socket.EVENT_DISCONNECT, Emitter.Listener {
                connectedFlow.value = false
            })
            s.on(Socket.EVENT_CONNECT_ERROR, Emitter.Listener {
                connectedFlow.value = false
            })
            s.on("new_message", Emitter.Listener {
                newMessageTick.value += 1
            })
            s.on("message_updated", Emitter.Listener {
                newMessageTick.value += 1
            })
            s.on("user_status", Emitter.Listener { args ->
                val obj = args.firstOrNull() as? JSONObject ?: return@Listener
                val arr = obj.optJSONArray("online") ?: return@Listener
                val ids = mutableSetOf<Int>()
                for (i in 0 until arr.length()) ids.add(arr.optInt(i))
                onlineIdsFlow.value = ids
            })
            s.on("typing", Emitter.Listener { args ->
                val obj = args.firstOrNull() as? JSONObject ?: return@Listener
                typingFlow.value = TypingEvent(
                    from = obj.optInt("from"),
                    to = obj.optInt("to"),
                    scope = obj.optString("scope", "user"),
                    name = obj.optString("name"),
                    atMs = System.currentTimeMillis(),
                )
            })
            s.on("banned", Emitter.Listener { args ->
                val obj = args.firstOrNull() as? JSONObject
                onBanned?.invoke(obj?.optString("message")?.ifEmpty { null } ?: "حساب کاربری تو مسدود شده است")
            })
            // سیگنال‌های تماس؛ CallManager در صورت نصب‌بودن هندلر مصرفشان می‌کند.
            s.on("call_offer", Emitter.Listener { args ->
                (args.firstOrNull() as? JSONObject)?.let { onCallOffer?.invoke(it) }
            })
            s.on("call_accept", Emitter.Listener { args ->
                (args.firstOrNull() as? JSONObject)?.let { onCallAccept?.invoke(it) }
            })
            s.on("call_signal", Emitter.Listener { args ->
                (args.firstOrNull() as? JSONObject)?.let { onCallSignal?.invoke(it) }
            })
            s.on("call_reject", Emitter.Listener { args ->
                (args.firstOrNull() as? JSONObject)?.let { onCallReject?.invoke(it) }
            })
            s.on("call_end", Emitter.Listener { args ->
                (args.firstOrNull() as? JSONObject)?.let { onCallEnd?.invoke(it) }
            })

            s.connect()
        } catch (e: Exception) {
            // سوکت لایهٔ سرعت است؛ پولینگ REST مسیر را نگه می‌دارد.
            socket = null
            connectedFlow.value = false
        }
    }

    @Synchronized
    fun disconnect() {
        try {
            socket?.disconnect()
            socket?.close()
        } catch (e: Exception) { /* ignore */ }
        socket = null
        connectedFlow.value = false
        onlineIdsFlow.value = emptySet()
    }

    /** تایپینگ را به مخاطب/گروه رله کن (همان شکل وب). */
    fun emitTyping(from: Int, to: Int, scope: String, name: String) {
        try {
            socket?.emit(
                "typing",
                JSONObject()
                    .put("from", from)
                    .put("to", to)
                    .put("scope", scope)
                    .put("name", name),
            )
        } catch (e: Exception) { /* ignore */ }
    }

    /** هر رویداد تماسی (call_offer/accept/signal/reject/end) با بدنهٔ JSON خودش. */
    fun emitCall(event: String, payload: JSONObject) {
        try {
            socket?.emit(event, payload)
        } catch (e: Exception) { /* ignore */ }
    }
}
