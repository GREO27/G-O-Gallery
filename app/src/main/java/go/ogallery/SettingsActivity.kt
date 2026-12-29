package go.ogallery
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val prefs = Prefs(this)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 24, 0, 24) }
        fun title(t: String) = TextView(this).apply { text = t; textSize = 24f; setPadding(48, 24, 48, 16) }
        fun section(t: String) = TextView(this).apply { text = t; textSize = 14f; setPadding(48, 32, 48, 8) }
        fun row(label: String, value: String, click: (() -> Unit)? = null): View {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 16)
                minimumHeight = (48 * resources.displayMetrics.density).toInt()
                if (click != null) { isClickable = true; setOnClickListener { click() } }
            }
            box.addView(TextView(this).apply { text = label; textSize = 16f })
            box.addView(TextView(this).apply { text = value; textSize = 13f; alpha = 0.7f })
            return box
        }
        layout.addView(title("Settings"))
        layout.addView(section("General"))
        layout.addView(row("Theme", "System"))
        layout.addView(row("Language", "English"))
        layout.addView(section("Folder view"))
        layout.addView(row("View type", if (prefs.viewList) "List" else "Grid") {
            prefs.viewList = !prefs.viewList; recreate()
        })
        layout.addView(row("Columns", prefs.columns.toString()) {
            val items = arrayOf("2","3","4","5","6","7","8")
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Columns")
                .setSingleChoiceItems(items, prefs.columns - 2) { d, i -> prefs.columns = i + 2; d.dismiss(); recreate() }.show()
        })
        layout.addView(row("Sort by", arrayOf("Date","Name","Size","Duration")[prefs.sort]) {
            val items = arrayOf("Date","Name","Size","Duration")
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Sort by")
                .setSingleChoiceItems(items, prefs.sort) { d, i -> prefs.sort = i; d.dismiss(); recreate() }.show()
        })
        layout.addView(section("Video player"))
        layout.addView(row("Autoplay", "On"))
        layout.addView(row("Subtitle size", "${prefs.subSize} sp"))
        layout.addView(row("Subtitle bottom distance", "${prefs.subBottom}%"))
        layout.addView(section("Slideshow"))
        layout.addView(row("Animation", "Fade"))
        layout.addView(row("Interval", "Video length"))
        layout.addView(section("About"))
        layout.addView(row("Version", "1.0.6"))
        layout.addView(Switch(this).apply {
            text = "Crash log"; isChecked = prefs.crashLog; setPadding(48, 16, 48, 16)
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _, c -> prefs.crashLog = c }
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }
}
