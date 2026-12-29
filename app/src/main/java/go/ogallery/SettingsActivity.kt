package go.ogallery
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val prefs = Prefs(this)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 48, 48, 48) }
        layout.addView(TextView(this).apply { text = "Settings"; textSize = 24f; setPadding(0, 0, 0, 32) })
        layout.addView(TextView(this).apply { text = "General"; textSize = 18f })
        layout.addView(TextView(this).apply { text = "Theme follows system"; setPadding(0, 8, 0, 24) })
        layout.addView(TextView(this).apply { text = "Folder view"; textSize = 18f })
        layout.addView(TextView(this).apply { text = "Columns: ${prefs.columns}"; setPadding(0, 8, 0, 24) })
        layout.addView(TextView(this).apply { text = "Video player"; textSize = 18f })
        layout.addView(TextView(this).apply { text = "Autoplay on open"; setPadding(0, 8, 0, 24) })
        layout.addView(TextView(this).apply { text = "Slideshow"; textSize = 18f })
        layout.addView(TextView(this).apply { text = "Fade before video ends"; setPadding(0, 8, 0, 24) })
        layout.addView(TextView(this).apply { text = "About"; textSize = 18f })
        layout.addView(TextView(this).apply { text = "Version 1.0.0"; setPadding(0, 8, 0, 8) })
        layout.addView(Switch(this).apply {
            text = "Crash log"; isChecked = prefs.crashLog
            setOnCheckedChangeListener { _, c -> prefs.crashLog = c }
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }
}
