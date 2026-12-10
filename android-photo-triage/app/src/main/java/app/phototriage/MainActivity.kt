package app.phototriage

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import app.phototriage.reminder.Notifications
import app.phototriage.ui.AppRoot
import app.phototriage.ui.PhotoTriageTheme

/** AppCompatActivity so the per-app language works the same on Android 11–15. */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Re-label the notification channel in the current app language.
        Notifications.ensureChannel(this)
        setContent { PhotoTriageTheme { AppRoot(application as PhotoTriageApp) } }
    }
}
