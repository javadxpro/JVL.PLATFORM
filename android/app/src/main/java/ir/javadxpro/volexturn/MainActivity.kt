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
 *
 * پرچم foreground را هم این اکتیویتی می‌گذارد تا WorkManager اعلان را
 * وقتی برنامه جلوی چشم است تکرار نکند.
 */
class MainActivity : ComponentActivity() {

    private lateinit var store: SessionStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = SessionStore(this)
        setContent { AppRoot(store) }
    }

    override fun onStart() {
        super.onStart()
        if (::store.isInitialized) store.foreground = true
    }

    override fun onStop() {
        if (::store.isInitialized) store.foreground = false
        super.onStop()
    }
}
