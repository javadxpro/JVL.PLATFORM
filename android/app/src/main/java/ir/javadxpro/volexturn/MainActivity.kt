package ir.javadxpro.volexturn

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ir.javadxpro.volexturn.core.SessionStore
import ir.javadxpro.volexturn.ui.AppRoot

/**
 * تنها اکتیویتی برنامه: رابط کاملاً Compose است و استیتِ ناوبری داخل
 * خودِ AppRoot نگه داشته می‌شود (بدون اکتیویتی دوم و بدون کتابخانهٔ Navigation).
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = SessionStore(this)
        setContent { AppRoot(store) }
    }
}
