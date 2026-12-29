package ir.javadxpro.volexturn.core

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** خطای API؛ پیام فارسیِ سرور عیناً به رابط کاربری می‌رسد. */
class ApiException(val code: Int, message: String) : Exception(message)

/**
 * بدنهٔ آپلود از روی Uri محتوا، به‌صورت جریانی (بدون بارکردن کل فایل در رم).
 * فایل ۵۰ مگابایتی نباید به خاطر این قابلیت رم را پر کند.
 */
class UriRequestBody(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val mime: String,
) : RequestBody() {

    override fun contentType(): MediaType = mime.toMediaType()
    override fun contentLength(): Long = -1L
    override fun isOneShot(): Boolean = true

    override fun writeTo(sink: BufferedSink) {
        val input = resolver.openInputStream(uri)
            ?: throw java.io.IOException("خواندن فایل ناموفق بود")
        input.use {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                sink.write(buffer, 0, read)
            }
        }
    }
}

/**
 * کلاینت REST سرور JVL (Node). احراز با هدر Bearer — همان هدر وب.
 *
 * به‌روزرسانی زنده در نیتیو با پولینگ سبک انجام می‌شود (هر ۳ ثانیه در گفتگوی باز):
 * برای ۶ کاربر هم روی شبکه و هم روی باتری ارزان‌تر از یک سوکت دائمی است و
 * وابستگی socket.io جاوا (قدیمی و با ریسک ناسازگاری پروتکل) را حذف می‌کند.
 * Trade-off صادقانه: نشان «در حال تایپ» و حضور لحظه‌ای در نیتیو نداریم.
 */
class ApiClient(var baseUrl: String, var token: String? = null) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    fun url(path: String): String = baseUrl.trimEnd('/') + path

    /**
     * قاعدهٔ سرور: GET /files/:kind/:name و file_path فقط نام فایل است.
     * kind برای چت «chat»، برای آواتار «profiles».
     */
    fun filesUrl(kind: String, name: String?): String? {
        val n = name?.substringAfterLast('/')?.takeIf { it.isNotEmpty() } ?: return null
        return url("/files/$kind/${Uri.encode(n)}")
    }

    /** بررسی زنده بودن سرور روی آدرس تازه (بدون توکن). */
    suspend fun health(base: String): Boolean {
        val target = (ServerUrl.normalize(base) ?: return false) + "/api/health"
        return try {
            val req = Request.Builder().url(target).get().build()
            withContext(Dispatchers.IO) {
                http.newCall(req).execute().use { it.isSuccessful }
            }
        } catch (e: Exception) {
            false
        }
    }

    suspend fun getObject(path: String): JSONObject =
        JSONObject(ensureSuccess(execute(Request.Builder().url(url(path)).get().authed().build())))

    suspend fun getArray(path: String): JSONArray =
        JSONArray(ensureSuccess(execute(Request.Builder().url(url(path)).get().authed().build())))

    suspend fun postJson(path: String, body: JSONObject = JSONObject()): JSONObject {
        val reqBody = body.toString().toRequestBodyJson()
        val req = Request.Builder().url(url(path)).post(reqBody).authed().build()
        return JSONObject(ensureSuccess(execute(req)))
    }

    suspend fun delete(path: String): JSONObject {
        val req = Request.Builder().url(url(path)).delete().authed().build()
        val text = ensureSuccess(execute(req))
        return runCatching { JSONObject(text) }.getOrDefault(JSONObject())
    }

    /**
     * آپلود چندبخشی. نام فیلد فایل روی سرور «file» است (upload.single('file')).
     * fileBody اگر null باشد فقط فیلدهای متنی فرستاده می‌شود (مثل ویرایش پروفایل).
     */
    suspend fun postMultipart(
        path: String,
        fields: Map<String, String>,
        fileBody: RequestBody? = null,
        fileName: String? = null,
    ): JSONObject {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
        for ((k, v) in fields) builder.addFormDataPart(k, v)
        if (fileBody != null && fileName != null) {
            builder.addFormDataPart("file", fileName, fileBody)
        }
        val req = Request.Builder().url(url(path)).post(builder.build()).authed().build()
        return JSONObject(ensureSuccess(execute(req)))
    }

    private fun Request.Builder.authed(): Request.Builder {
        token?.takeIf { it.isNotEmpty() }?.let { header("Authorization", "Bearer $it") }
        return this
    }

    private fun String.toRequestBodyJson(): RequestBody =
        okhttp3.RequestBody.create("application/json; charset=utf-8".toMediaType(), this)

    private suspend fun execute(req: Request): Pair<Int, String> = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.string().orEmpty())
        }
    }

    /** پاسخ خطا روی سرور JSON با فیلد message است؛ همان پیام به کاربر نشان داده می‌شود. */
    private fun ensureSuccess(pair: Pair<Int, String>): String {
        val (code, text) = pair
        if (code in 200..299) return text
        val msg = runCatching { JSONObject(text).optString("message") }
            .getOrDefault("").ifEmpty { "خطای سرور ($code)" }
        throw ApiException(code, msg)
    }
}

/**
 * بارگذار تصویر با کش درون‌حافظه‌ای و دان‌سمپل (کاهش رزولوشن هنگام دیکود).
 * کش سقف دارد و با فشار حافظه (onTrimMemory) خالی می‌شود — نشتی ندارد.
 */
object ImageLoader {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private const val CAPACITY = 48

    private val cache = object : LinkedHashMap<String, Bitmap>(CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>): Boolean =
            size > CAPACITY
    }

    fun clear() {
        synchronized(cache) { cache.clear() }
    }

    suspend fun load(url: String, token: String?, maxPx: Int = 512): Bitmap? =
        withContext(Dispatchers.IO) {
            synchronized(cache) { cache[url] }?.let { return@withContext it }
            try {
                val req = Request.Builder().url(url).get().apply {
                    token?.takeIf { it.isNotEmpty() }
                        ?.let { header("Authorization", "Bearer $it") }
                }.build()
                val bytes = http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.bytes() else null
                } ?: return@withContext null

                // اول فقط سربرگ، بعد دیکود با ضریب کاهش تا رم نسوزد.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                val biggest = maxOf(bounds.outWidth, bounds.outHeight)
                while (biggest / (sample * 2) >= maxPx && sample < 64) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (bmp != null) synchronized(cache) { cache[url] = bmp }
                bmp
            } catch (e: Exception) {
                null
            }
        }
}
