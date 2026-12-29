package ir.javadxpro.volexturn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import ir.javadxpro.volexturn.core.ApiClient
import ir.javadxpro.volexturn.core.ApiException
import ir.javadxpro.volexturn.core.ServerUrl
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * تنظیم آدرس سرور — چون آدرس تونل ترموکس هر بار عوض می‌شود، آدرس داخل
 * خودِ برنامه ذخیره می‌شود، نه موقع ساخت APK.
 */
@Composable
fun ServerSetupScreen(
    initialUrl: String,
    checker: ApiClient,
    onSaved: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(initialUrl) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun connect() {
        val normalized = ServerUrl.normalize(url)
        if (normalized == null || !ServerUrl.isValidHttp(normalized)) {
            error = "آدرس معتبر نیست؛ مثل این بنویس: https://….trycloudflare.com یا 192.168.1.5:3000"
            return
        }
        scope.launch {
            busy = true
            error = null
            val ok = checker.health(normalized)
            busy = false
            if (ok) onSaved(normalized)
            else error = "سرور روی این آدرس پاسخ نداد. روشن بودن سرور و درست بودن آدرس را بررسی کن."
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Spacer(Modifier.weight(1f))
        Text("JVL پلتفرم", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "اول آدرس سرور را بده تا برنامه به آن وصل شود.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it; error = null },
                label = { Text("آدرس سرور") },
                placeholder = { Text("https://example.trycloudflare.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { connect() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
            )
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Button(
            onClick = ::connect,
            enabled = !busy,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .height(52.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Text("بررسی اتصال و ذخیره")
            }
        }
        Text(
            "روی شبیه‌ساز، همان کامپیوترِ اجراکنندهٔ سرور با 10.0.2.2:3000 در دسترس است. " +
                "روی گوشی واقعی، آدرس تونل ترموکس یا IP سرور روی شبکهٔ خانگی را بزن.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp),
        )
        Spacer(Modifier.weight(1f))
    }
}

private fun JSONObject.credentials(username: String, password: String): JSONObject =
    put("username", username).put("password", password)

/** ورود/ثبت‌نام. ثبت‌نام توکن نمی‌دهد (قرارداد سرور)، پس بلافاصله ورود می‌شود. */
@Composable
fun AuthScreen(
    api: ApiClient,
    onLoggedIn: (userJson: JSONObject, token: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loginMode by remember { mutableStateOf(true) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy) return
        scope.launch {
            busy = true
            error = null
            try {
                if (!loginMode) {
                    val reg = api.postJson("/register", JSONObject().credentials(username.trim(), password))
                    if (!reg.optBoolean("success", false)) {
                        error = reg.optString("message").ifEmpty { "ثبت‌نام ناموفق بود" }
                        return@launch
                    }
                }
                val res = api.postJson("/login", JSONObject().credentials(username.trim(), password))
                val token = res.optString("token")
                val user = res.optJSONObject("user")
                if (!res.optBoolean("success", false) || token.isEmpty() || user == null) {
                    error = res.optString("message").ifEmpty { "ورود ناموفق بود" }
                } else {
                    onLoggedIn(user, token)
                }
            } catch (e: ApiException) {
                error = e.message
            } catch (e: Exception) {
                error = "اتصال به سرور ناموفق بود؛ آدرس سرور در تنظیمات پروفایل را بررسی کن."
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
    ) {
        Spacer(Modifier.weight(1f))
        Text("JVL پلتفرم", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "گفتگو، نظرسنجی، رویداد و تماسِ جمعِ خودمان.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )

        Row(Modifier.padding(top = 28.dp)) {
            Segment("ورود", loginMode) { loginMode = true; error = null }
            Segment("ثبت‌نام", !loginMode) { loginMode = false; error = null }
        }

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("نام کاربری") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("رمز عبور") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            )
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        Button(
            onClick = ::submit,
            enabled = !busy && username.isNotBlank() && password.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .height(52.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Text(if (loginMode) "ورود" else "ساخت حساب و ورود")
            }
        }
        Text(
            "نام کاربری: ۳ تا ۳۲ کاراکتر انگلیسی، رمز حداقل ۴ کاراکتر. اولین کاربری که روی سرور ثبت‌نام کند مدیر می‌شود.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 16.dp),
        )
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun Segment(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .padding(end = 8.dp)
            .clip(RoundedCornerShape(50))
            .clickable { onClick() },
    ) {
        Text(
            text,
            color = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}
