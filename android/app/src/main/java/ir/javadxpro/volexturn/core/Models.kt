package ir.javadxpro.volexturn.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/*
 * مدل‌های سمت کلاینت نیتیو. شکل‌ها دقیقاً از توابع serialize سرور آمده‌اند
 * (server/services.js و فایل‌های routes) تا کلاینت روی API خیالی ساخته نشود.
 * همهٔ پارسِرها مداراگراند: فیلد جاافتاده یعنی مقدار پیش‌فرض، نه کرش.
 */

internal fun JSONObject.strOrNull(key: String): String? {
    if (isNull(key)) return null
    val v = optString(key, "")
    return v.ifEmpty { null }
}

internal fun JSONArray.strings(): List<String> =
    (0 until length()).map { optString(it) }

internal fun JSONArray.ints(): List<Int> =
    (0 until length()).map { optInt(it) }

data class JvlUser(
    val id: Int,
    val username: String,
    val fullName: String,
    val bio: String = "",
    val avatar: String? = null,
    val role: String = "user",
    val isOnline: Boolean = false,
) {
    /** نام نمایشی: full_name اگر بود، وگرنه یوزرنیم. */
    val displayName: String get() = fullName.ifEmpty { username }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("username", username)
        .put("full_name", fullName)
        .put("bio", bio)
        .put("avatar", avatar ?: JSONObject.NULL)
        .put("role", role)
        .put("is_online", isOnline)

    companion object {
        fun fromJson(o: JSONObject): JvlUser = JvlUser(
            id = o.optInt("id"),
            username = o.optString("username"),
            fullName = o.optString("full_name"),
            bio = o.optString("bio"),
            avatar = o.strOrNull("avatar"),
            role = o.optString("role", "user"),
            isOnline = o.optBoolean("is_online", false),
        )
    }
}

data class GroupInfo(
    val id: Int,
    val name: String,
    val membersCount: Int = 0,
    val isPublic: Boolean = false,
    val myRole: String = "",
    val unread: Int = 0,
    val lastContent: String = "",
) {
    companion object {
        fun fromJson(o: JSONObject): GroupInfo = GroupInfo(
            id = o.optInt("id"),
            name = o.optString("name"),
            membersCount = o.optInt("members_count"),
            isPublic = o.optInt("is_public") != 0,
            myRole = o.optString("my_role"),
            unread = o.optInt("unread"),
            lastContent = o.optString("last_content"),
        )
    }
}

data class Poll(
    val id: Int,
    val question: String,
    val options: List<String>,
    val counts: List<Int>,
    val total: Int,
    val voters: Int,
    val multi: Boolean,
    val closed: Boolean,
    val creatorId: Int,
    val myVotes: List<Int>,
) {
    companion object {
        fun fromJson(o: JSONObject): Poll = Poll(
            id = o.optInt("id"),
            question = o.optString("question"),
            options = o.optJSONArray("options")?.strings() ?: emptyList(),
            counts = o.optJSONArray("counts")?.ints() ?: emptyList(),
            total = o.optInt("total"),
            voters = o.optInt("voters"),
            multi = o.optBoolean("multi", false),
            closed = o.optBoolean("closed", false),
            creatorId = o.optInt("creator_id"),
            myVotes = o.optJSONArray("my_votes")?.ints() ?: emptyList(),
        )
    }
}

data class ChatMessage(
    val id: Int,
    val senderId: Int,
    val senderName: String,
    val content: String,
    val filePath: String? = null,
    val fileName: String? = null,
    val fileType: String? = null,
    val timestamp: String? = null,
    val seen: Boolean = false,
    val poll: Poll? = null,
) {
    companion object {
        fun fromJson(o: JSONObject): ChatMessage = ChatMessage(
            id = o.optInt("id"),
            senderId = o.optInt("sender_id"),
            senderName = o.optString("sender_name"),
            content = o.optString("content"),
            filePath = o.strOrNull("file_path"),
            fileName = o.strOrNull("file_name"),
            fileType = o.strOrNull("file_type"),
            timestamp = o.strOrNull("timestamp"),
            seen = o.optBoolean("seen", false),
            poll = if (o.optString("file_type") == "poll" && !o.isNull("poll")) {
                o.optJSONObject("poll")?.let { Poll.fromJson(it) }
            } else null,
        )
    }
}

data class CallEntry(
    val id: Int,
    val peerId: Int,
    val peerName: String,
    val direction: String,
    val kind: String,
    val status: String,
    val durationSec: Int,
    val createdAt: String,
) {
    companion object {
        fun fromJson(o: JSONObject): CallEntry = CallEntry(
            id = o.optInt("id"),
            peerId = o.optInt("peer_id"),
            peerName = o.optString("peer_name"),
            direction = o.optString("direction"),
            kind = o.optString("kind", "audio"),
            status = o.optString("status"),
            durationSec = o.optInt("duration_sec"),
            createdAt = o.optString("created_at"),
        )
    }
}

data class JvlEvent(
    val id: Int,
    val title: String,
    val description: String,
    val place: String,
    val startsAt: String,
    val hostName: String,
    val isPublic: Boolean,
    val going: Int,
    val maybe: Int,
    val myRsvp: String?,
    val isPast: Boolean,
) {
    companion object {
        fun fromJson(o: JSONObject): JvlEvent = JvlEvent(
            id = o.optInt("id"),
            title = o.optString("title"),
            description = o.optString("description"),
            place = o.optString("place"),
            startsAt = o.optString("starts_at"),
            hostName = o.optString("host_name"),
            isPublic = o.optBoolean("is_public", false),
            going = o.optInt("going_count"),
            maybe = o.optInt("maybe_count"),
            myRsvp = o.strOrNull("my_rsvp"),
            isPast = o.optBoolean("is_past", false),
        )
    }
}

/**
 * هش شمارهٔ تلفن، دقیقاً هم‌گام با وب (static/js/mqtt-backend.js):
 * نرمال‌سازی (۹۸…) بعد 'p' + بیست‌وچهار کاراکتر اول SHA-256 از "jvl-phone:<digits>".
 * شمارهٔ خام هیچ‌وقت از گوشی بیرون نمی‌رود.
 */
object PhoneHashing {

    fun normalizePhone(raw: String?): String {
        var d = (raw ?: "").filter { it.isDigit() }
        if (d.isEmpty()) return ""
        if (d.startsWith("00")) d = d.substring(2)
        if (d.length == 11 && d.startsWith("0")) d = "98" + d.substring(1)
        if (d.length == 10 && d.startsWith("9")) d = "98$d"
        return d
    }

    fun phoneHash(raw: String?): String {
        val d = normalizePhone(raw)
        if (d.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("jvl-phone:$d".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "p" + hex.substring(0, 24)
    }
}
