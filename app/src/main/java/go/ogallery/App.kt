package go.ogallery
import android.app.Application
import com.google.android.material.color.DynamicColors
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val theme = getSharedPreferences("prefs", MODE_PRIVATE).getInt("theme", 0)
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(when (theme) {
            1 -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
            2 -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
            else -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        })
        DynamicColors.applyToActivitiesIfAvailable(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                if (getSharedPreferences("prefs", MODE_PRIVATE).getBoolean("crashLog", true)) {
                    val dir = java.io.File(getExternalFilesDir(null), "crash"); dir.mkdirs()
                    java.io.File(dir, "crash.txt").appendText(java.util.Date().toString() + "\n" + android.util.Log.getStackTraceString(e) + "\n---\n")
                }
            } catch (_: Exception) {}
            prev?.uncaughtException(t, e)
        }
    }
}
