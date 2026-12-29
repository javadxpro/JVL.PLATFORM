package ir.javadxpro.volexturn.call

import android.content.Context
import android.media.AudioManager
import ir.javadxpro.volexturn.core.ApiClient
import ir.javadxpro.volexturn.core.JvlUser
import ir.javadxpro.volexturn.core.SocketManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.Camera2Enumerator
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.audio.JavaAudioDeviceModule
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.UUID

enum class CallState { IDLE, CALLING, INCOMING, CONNECTING, CONNECTED }

/**
 * تماس یک‌به‌یک نیتیو، هم‌گام با پروتکل وب (bindCallSignals در index.html):
 *
 * caller: call_offer → (جواب) call_accept → createOffer → call_signal(sdp)
 * callee: call_offer → call_accept → offer را جواب می‌دهد
 * ICE دوطرفه با call_signal(ice)؛ ردشدن با call_reject (reason=busy یعنی مشغول).
 *
 * رسانه P2P است (WebRTC) و فقط سیگنال روی سوکت می‌رود.
 * تاریخچه را مثل وب فقط تماس‌گیرنده ثبت می‌کند (POST /log_call)، با همان
 * نگاشت وضعیت و مدت از لحظهٔ اتصال رسانه.
 *
 * تفاوت مهم با کد قبلی مخزن: نامزدهای ICE تا setRemoteDescription در صف
 * می‌مانند (بدون صف، نامزدِ زودرس دور ریخته می‌شد و بعضی شبکه‌ها وصل نمی‌شدند).
 */
class CallManager(
    private val context: Context,
    private val api: ApiClient,
    private val socket: SocketManager,
) {
    companion object {
        val STUN = listOf(
            "stun:stun.l.google.com:19302",
            "stun:stun1.l.google.com:19302",
            "stun:stun.cloudflare.com:3478",
        )
        private const val RING_TIMEOUT_MS = 45_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(CallState.IDLE)
    val state = _state.asStateFlow()

    private val _peerName = MutableStateFlow("")
    val peerName = _peerName.asStateFlow()

    private val _isVideo = MutableStateFlow(false)
    val isVideo = _isVideo.asStateFlow()

    private val _muted = MutableStateFlow(false)
    val muted = _muted.asStateFlow()

    private val _speaker = MutableStateFlow(false)
    val speaker = _speaker.asStateFlow()

    /** لحظهٔ اتصال رسانه (میلی‌ثانیه)؛ صفر یعنی هنوز وصل نشده. مبنای مدت تماس. */
    val connectedAtMs = MutableStateFlow(0L)

    /** پیام پایان تماس برای نمایش کوتاه در رابط (مثل toast وب). */
    private val _endMessage = MutableStateFlow<String?>(null)
    val endMessage = _endMessage.asStateFlow()

    private val eglBase: EglBase by lazy { EglBase.create() }
    private val factory: PeerConnectionFactory by lazy {
        // مقداردهی سراسری WebRTC (در نسخه‌های جدید باید یک‌بار قبل از factory صدا شود)
        try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions
                    .builder(context)
                    .createInitializationOptions()
            )
        } catch (e: Exception) { /* اگر قبلاً مقداردهی شده باشد خطا طبیعی است */ }
        val audio = JavaAudioDeviceModule.builder(context).createAudioDeviceModule()
        val encoder = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoder = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        PeerConnectionFactory.builder()
            .setAudioDeviceModule(audio)
            .setVideoEncoderFactory(encoder)
            .setVideoDecoderFactory(decoder)
            .createPeerConnectionFactory()
    }

    private var pc: PeerConnection? = null
    private var localStream: MediaStream? = null
    private var capturer: org.webrtc.VideoCapturer? = null
    private var remoteVideoTrack: VideoTrack? = null

    private var peerId = 0
    private var callId = ""
    private var isCaller = false
    private var loggedFor: String? = null

    private var ringJob: Job? = null
    private var incomingJob: Job? = null

    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteDescSet = false

    private val audioManager: AudioManager
        get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    init {
        socket.onCallOffer = { onCallOffer(it) }
        socket.onCallAccept = { onCallAccept(it) }
        socket.onCallSignal = { onCallSignal(it) }
        socket.onCallReject = { onCallReject(it) }
        socket.onCallEnd = { onCallEnd(it) }
    }

    /* ───────── کنترل از رابط کاربری ───────── */

    /** تماس خروجی. مجوز میکروفون/دوربین باید قبل از این گرفته شده باشد. */
    fun startOutgoing(peer: JvlUser, video: Boolean) {
        if (_state.value != CallState.IDLE) return
        peerId = peer.id
        _peerName.value = peer.displayName
        _isVideo.value = video
        isCaller = true
        callId = UUID.randomUUID().toString()
        loggedFor = null
        _state.value = CallState.CALLING
        if (!prepare(video)) {
            failBeforeStart("دسترسی به میکروفون" + if (video) "/دوربین" else "" + " داده نشد")
            return
        }
        socket.emitCall(
            "call_offer",
            JSONObject().put("to", peerId).put("callId", callId).put("video", video),
        )
        ringJob?.cancel()
        ringJob = scope.launch {
            delay(RING_TIMEOUT_MS)
            if (_state.value == CallState.CALLING) {
                finishCall(logStatus = "missed", emitEnd = true, message = "پاسخی داده نشد")
            }
        }
    }

    /** پاسخ به تماس ورودی. مجوزها را UI قبلش گرفته است. */
    fun answer() {
        if (_state.value != CallState.INCOMING) return
        incomingJob?.cancel()
        _state.value = CallState.CONNECTING
        if (!prepare(_isVideo.value)) {
            failBeforeStart("دسترسی به میکروفون/دوربین داده نشد")
            return
        }
        socket.emitCall(
            "call_accept",
            JSONObject().put("to", peerId).put("callId", callId),
        )
    }

    fun reject() {
        if (_state.value != CallState.INCOMING) return
        socket.emitCall(
            "call_reject",
            JSONObject().put("to", peerId).put("callId", callId),
        )
        cleanup()
    }

    /** دکمهٔ قطع از سمت کاربر. */
    fun hangUp() {
        if (_state.value == CallState.IDLE || _state.value == CallState.INCOMING) return
        val status = if (connectedAtMs.value > 0) "answered" else "cancelled"
        finishCall(logStatus = status, emitEnd = true)
    }

    fun toggleMute(): Boolean {
        val track = localStream?.audioTracks?.firstOrNull() ?: return _muted.value
        track.setEnabled(!track.enabled())
        _muted.value = !track.enabled()
        return _muted.value
    }

    fun toggleSpeaker(): Boolean {
        val on = !audioManager.isSpeakerphoneOn
        audioManager.isSpeakerphoneOn = on
        _speaker.value = on
        return on
    }

    fun attachLocal(renderer: SurfaceViewRenderer) {
        try {
            renderer.init(eglBase.eglBaseContext, null)
            localStream?.videoTracks?.firstOrNull()?.addSink(renderer)
        } catch (e: Exception) { /* رندررِ خراب نباید تماس را بکشد */ }
    }

    fun attachRemote(renderer: SurfaceViewRenderer) {
        try {
            renderer.init(eglBase.eglBaseContext, null)
            remoteVideoTrack?.addSink(renderer)
        } catch (e: Exception) { /* رندررِ خراب نباید تماس را بکشد */ }
    }

    fun clearEndMessage() {
        _endMessage.value = null
    }

    /* ───────── سیگنال‌های ورودی (از سوکت) ───────── */

    private fun callIdMatches(json: JSONObject): Boolean {
        val incoming = json.optString("callId")
        return incoming.isEmpty() || callId.isEmpty() || incoming == callId
    }

    private fun onCallOffer(json: JSONObject) {
        val from = json.optInt("from")
        val cid = json.optString("callId")
        if (_state.value != CallState.IDLE) {
            // مثل وب: سرِ تماس دیگری هستیم؛ رد با دلیل مشغول.
            socket.emitCall(
                "call_reject",
                JSONObject().put("to", from).put("callId", cid).put("reason", "busy"),
            )
            return
        }
        peerId = from
        _peerName.value = json.optString("fromName")
        _isVideo.value = json.optBoolean("video", false)
        callId = cid
        isCaller = false
        loggedFor = null
        _state.value = CallState.INCOMING
        incomingJob?.cancel()
        incomingJob = scope.launch {
            delay(RING_TIMEOUT_MS)
            if (_state.value == CallState.INCOMING) reject()
        }
    }

    private fun onCallAccept(json: JSONObject) {
        if (!callIdMatches(json) || !isCaller || pc == null) return
        ringJob?.cancel()
        _state.value = CallState.CONNECTING
        createOffer()
    }

    private fun onCallSignal(json: JSONObject) {
        val peer = pc ?: return
        if (!callIdMatches(json)) return
        val from = json.optInt("from")
        if (from != 0 && peerId != 0 && from != peerId) return

        json.optJSONObject("sdp")?.let { sdp ->
            val isOffer = sdp.optString("type") == "offer"
            val type = if (isOffer) SessionDescription.Type.OFFER else SessionDescription.Type.ANSWER
            val desc = SessionDescription(type, sdp.optString("sdp"))
            val observer = object : SdpObserver {
                override fun onCreateSuccess(p0: SessionDescription?) {}
                override fun onSetSuccess() {
                    remoteDescSet = true
                    flushIce()
                    if (isOffer) createAnswer()
                }
                override fun onCreateFailure(p0: String?) {}
                override fun onSetFailure(p0: String?) {}
            }
            peer.setRemoteDescription(observer, desc)
        }

        json.optJSONObject("ice")?.let { ice ->
            val candidate = IceCandidate(
                ice.optString("sdpMid"),
                ice.optInt("sdpMLineIndex"),
                ice.optString("candidate"),
            )
            synchronized(pendingIce) {
                if (remoteDescSet) {
                    runCatching { peer.addIceCandidate(candidate) }
                } else {
                    pendingIce.add(candidate)
                }
            }
        }
    }

    private fun onCallReject(json: JSONObject) {
        if (!callIdMatches(json)) return
        val busy = json.optString("reason") == "busy"
        finishCall(
            logStatus = if (busy) "busy" else "rejected",
            emitEnd = false,
            message = if (busy) "${_peerName.value} مشغول است" else "تماس رد شد",
        )
    }

    private fun onCallEnd(json: JSONObject) {
        if (!callIdMatches(json)) return
        if (_state.value == CallState.INCOMING) {
            // تماس‌گیرنده منصرف شد؛ هنوز چیزی برای ثبت نیست.
            incomingJob?.cancel()
            cleanup()
            return
        }
        finishCall(
            logStatus = if (connectedAtMs.value > 0) "answered" else "missed",
            emitEnd = false,
        )
    }

    /* ───────── موتور WebRTC ───────── */

    private fun iceServers() =
        STUN.map { PeerConnection.IceServer.builder(it).createIceServer() }

    private fun mediaConstraints(): MediaConstraints = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mandatory.add(
            MediaConstraints.KeyValuePair(
                "OfferToReceiveVideo",
                _isVideo.value.toString(),
            )
        )
    }

    private fun prepare(video: Boolean): Boolean =
        try { prepareInner(video) } catch (e: Exception) { false }

    private fun prepareInner(video: Boolean): Boolean {
        // مسیر صدا را روی حالت تماس ببر؛ در ویدیو بلندگو، در صوتی گوشی.
        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = video
            _speaker.value = video
        } catch (e: Exception) { /* ignore */ }

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        val peer = factory.createPeerConnection(rtcConfig, pcObserver) ?: return false
        pc = peer
        remoteDescSet = false
        synchronized(pendingIce) { pendingIce.clear() }

        val stream = factory.createLocalMediaStream("jvl_local")
        stream.addTrack(
            factory.createAudioTrack(
                "jvl_audio",
                factory.createAudioSource(MediaConstraints()),
            )
        )
        if (video) {
            val enumerator = Camera2Enumerator(context)
            val device = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
            if (device != null) {
                val cap = enumerator.createCapturer(device, null)
                capturer = cap
                if (cap != null) {
                    val source = factory.createVideoSource(cap.isScreencast)
                    cap.initialize(
                        SurfaceTextureHelper.create("jvl_capture", eglBase.eglBaseContext),
                        context,
                        source.capturerObserver,
                    )
                    cap.startCapture(1280, 720, 30)
                    stream.addTrack(factory.createVideoTrack("jvl_video", source))
                }
            }
        }
        localStream = stream
        stream.audioTracks.forEach { peer.addTrack(it, listOf("jvl_local")) }
        stream.videoTracks.forEach { peer.addTrack(it, listOf("jvl_local")) }
        return true
    }

    private fun createOffer() {
        val peer = pc ?: return
        peer.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sd: SessionDescription) {
                peer.setLocalDescription(noopSdpObserver(), sd)
                emitSdp(sd)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, mediaConstraints())
    }

    private fun createAnswer() {
        val peer = pc ?: return
        peer.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(sd: SessionDescription) {
                peer.setLocalDescription(noopSdpObserver(), sd)
                emitSdp(sd)
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, mediaConstraints())
    }

    private fun emitSdp(sd: SessionDescription) {
        socket.emitCall(
            "call_signal",
            JSONObject()
                .put("to", peerId)
                .put("callId", callId)
                .put(
                    "sdp",
                    JSONObject()
                        .put("type", sd.type.canonicalForm())
                        .put("sdp", sd.description),
                ),
        )
    }

    private fun flushIce() {
        val peer = pc ?: return
        synchronized(pendingIce) {
            for (candidate in pendingIce) runCatching { peer.addIceCandidate(candidate) }
            pendingIce.clear()
        }
    }

    private fun noopSdpObserver() = object : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(p0: String?) {}
        override fun onSetFailure(p0: String?) {}
    }

    private fun markConnected() {
        if (connectedAtMs.value == 0L) {
            connectedAtMs.value = System.currentTimeMillis()
            ringJob?.cancel()
            if (_state.value == CallState.CALLING || _state.value == CallState.CONNECTING) {
                _state.value = CallState.CONNECTED
            }
        }
    }

    private val pcObserver = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) {
            socket.emitCall(
                "call_signal",
                JSONObject()
                    .put("to", peerId)
                    .put("callId", callId)
                    .put(
                        "ice",
                        JSONObject()
                            .put("candidate", candidate.sdp)
                            .put("sdpMid", candidate.sdpMid)
                            .put("sdpMLineIndex", candidate.sdpMLineIndex),
                    ),
            )
        }

        override fun onAddStream(stream: MediaStream) {
            remoteVideoTrack = stream.videoTracks.firstOrNull()
            markConnected()
        }

        override fun onAddTrack(
            receiver: org.webrtc.RtpReceiver?,
            streams: Array<out MediaStream>?,
        ) {
            val track = receiver?.track()
            if (track is VideoTrack) remoteVideoTrack = track
            markConnected()
        }

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
            when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> markConnected()
                PeerConnection.PeerConnectionState.FAILED -> {
                    if (_state.value != CallState.IDLE) {
                        finishCall(
                            logStatus = if (connectedAtMs.value > 0) "answered" else "failed",
                            emitEnd = true,
                            message = "اتصال برقرار نشد",
                        )
                    }
                }
                else -> {}
            }
        }

        override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
        override fun onIceConnectionReceivingChange(p0: Boolean) {}
        override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
        override fun onRemoveStream(p0: MediaStream?) {}
        override fun onDataChannel(p0: org.webrtc.DataChannel?) {}
        override fun onRenegotiationNeeded() {}
    }

    /* ───────── پایان و ثبت تاریخچه ───────── */

    private fun finishCall(logStatus: String?, emitEnd: Boolean, message: String? = null) {
        if (emitEnd && callId.isNotEmpty() && peerId != 0) {
            socket.emitCall(
                "call_end",
                JSONObject().put("to", peerId).put("callId", callId).put("reason", ""),
            )
        }
        logStatus?.let { logIfCaller(it) }
        if (message != null) _endMessage.value = message
        cleanup()
    }

    private fun failBeforeStart(message: String) {
        _endMessage.value = message
        cleanup()
    }

    /** فقط تماس‌گیرنده ثبت می‌کند؛ دقیقاً قاعدهٔ وب که هر تماس دوبار نیفتد. */
    private fun logIfCaller(status: String) {
        if (!isCaller || peerId == 0 || callId.isEmpty()) return
        if (loggedFor == callId) return
        loggedFor = callId
        val started = connectedAtMs.value
        val duration = if (started > 0) {
            ((System.currentTimeMillis() - started) / 1000).toInt().coerceAtLeast(0)
        } else 0
        val finalStatus = if (duration > 0) "answered" else status
        val pid = peerId
        val kind = if (_isVideo.value) "video" else "audio"
        scope.launch {
            runCatching {
                api.postJson(
                    "/log_call",
                    JSONObject()
                        .put("peer_id", pid)
                        .put("kind", kind)
                        .put("status", finalStatus)
                        .put("duration_sec", duration),
                )
            }
        }
    }

    private fun cleanup() {
        ringJob?.cancel()
        incomingJob?.cancel()
        ringJob = null
        incomingJob = null
        try { capturer?.stopCapture() } catch (e: Exception) { /* ignore */ }
        capturer = null
        try { pc?.close() } catch (e: Exception) { /* ignore */ }
        try { localStream?.dispose() } catch (e: Exception) { /* ignore */ }
        pc = null
        localStream = null
        remoteVideoTrack = null
        synchronized(pendingIce) { pendingIce.clear() }
        remoteDescSet = false
        try {
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = false
        } catch (e: Exception) { /* ignore */ }
        _muted.value = false
        _speaker.value = false
        connectedAtMs.value = 0L
        peerId = 0
        callId = ""
        isCaller = false
        _state.value = CallState.IDLE
    }
}
