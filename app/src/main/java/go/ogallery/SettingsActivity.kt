package go.ogallery
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val prefs = Prefs(this)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 24, 0, 24) }
        fun title(t: String) = TextView(this).apply { text = t; textSize = 24f; setPadding(48, 24, 48, 16) }
        fun section(t: String) = TextView(this).apply { text = t; textSize = 14f; setPadding(48, 32, 48, 8); alpha = 0.7f }
        fun row(label: String, value: String, click: (() -> Unit)? = null): View {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 16)
                minimumHeight = (48 * resources.displayMetrics.density).toInt()
                if (click != null) { isClickable = true; setBackgroundResource(android.R.drawable.list_selector_background); setOnClickListener { click() } }
            }
            box.addView(TextView(this).apply { text = label; textSize = 16f })
            box.addView(TextView(this).apply { text = value; textSize = 13f; alpha = 0.7f })
            return box
        }
        fun picker(label: String, items: Array<String>, current: Int, onPick: (Int) -> Unit) {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle(label)
                .setSingleChoiceItems(items, current) { d, i -> onPick(i); d.dismiss(); recreate() }.show()
        }
        layout.addView(title("Settings"))
        layout.addView(section("General"))
        layout.addView(row("Theme", arrayOf("System", "Light", "Dark")[prefs.theme]) {
            picker("Theme", arrayOf("System", "Light", "Dark"), prefs.theme) { i ->
                prefs.theme = i
                AppCompatDelegate.setDefaultNightMode(when (i) {
                    1 -> AppCompatDelegate.MODE_NIGHT_NO
                    2 -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                })
            }
        })
        layout.addView(row("Home screen", if (prefs.homeAll) "All media" else "Folders") {
            picker("Home screen", arrayOf("Folders", "All media"), if (prefs.homeAll) 1 else 0) { i -> prefs.homeAll = i == 1 }
        })
        layout.addView(section("Folder view"))
        layout.addView(row("View type", if (prefs.viewList) "List" else "Columns") {
            picker("View type", arrayOf("List", "Columns"), if (prefs.viewList) 0 else 1) { i -> prefs.viewList = i == 0 }
        })
        layout.addView(row("Columns", prefs.columns.toString()) {
            picker("Columns", arrayOf("2","3","4","5","6","7","8"), prefs.columns - 2) { i -> prefs.columns = i + 2 }
        })
        layout.addView(row("Sort by", arrayOf("Date","Name","Size","Duration")[prefs.sort]) {
            picker("Sort by", arrayOf("Date","Name","Size","Duration"), prefs.sort) { i -> prefs.sort = i }
        })
        layout.addView(section("Video player"))
        layout.addView(Switch(this).apply {
            text = "Autoplay"; isChecked = prefs.autoplay; setPadding(48, 16, 48, 16)
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _, c -> prefs.autoplay = c }
        })
        layout.addView(row("Subtitle size", "${prefs.subSize} sp") {
            picker("Subtitle size", arrayOf("14","16","18","20","24","28"), listOf(14,16,18,20,24,28).indexOf(prefs.subSize).coerceAtLeast(0)) { i ->
                prefs.subSize = listOf(14,16,18,20,24,28)[i]
            }
        })
        layout.addView(row("Subtitle bottom distance", "${prefs.subBottom}%") {
            picker("Subtitle bottom distance", arrayOf("0%","4%","8%","14%","20%","30%"), listOf(0,4,8,14,20,30).indexOf(prefs.subBottom).coerceAtLeast(0)) { i ->
                prefs.subBottom = listOf(0,4,8,14,20,30)[i]
            }
        })
        layout.addView(row("Double tap seek", "${prefs.tapSeconds} seconds") {
            picker("Double tap seek", arrayOf("5","10","15","30","60"), listOf(5,10,15,30,60).indexOf(prefs.tapSeconds).coerceAtLeast(0)) { i ->
                prefs.tapSeconds = listOf(5,10,15,30,60)[i]
            }
        })
        layout.addView(row("Default decoder", arrayOf("HW","HW+","SW","SW+")[prefs.decoderMode]) {
            picker("Default decoder", arrayOf("HW","HW+","SW","SW+"), prefs.decoderMode) { i -> prefs.decoderMode = i }
        })
        layout.addView(row("Default repeat", arrayOf("Off","One","All","Shuffle")[prefs.repeatDefault]) {
            picker("Default repeat", arrayOf("Off","One","All","Shuffle"), prefs.repeatDefault) { i -> prefs.repeatDefault = i }
        })
        layout.addView(Switch(this).apply {
            text = "Immersive view"; isChecked = prefs.immersive; setPadding(48, 16, 48, 16)
            setOnCheckedChangeListener { _, c -> prefs.immersive = c }
        })
        layout.addView(section("Slideshow"))
        layout.addView(row("Animation", "Fade"))
        layout.addView(row("Interval", "Video length"))
        layout.addView(section("About"))
        layout.addView(row("Version", "1.0.8"))
        layout.addView(Switch(this).apply {
            text = "Crash log"; isChecked = prefs.crashLog; setPadding(48, 16, 48, 16)
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnCheckedChangeListener { _, c -> prefs.crashLog = c }
        })
        setContentView(ScrollView(this).apply { addView(layout) })
    }
}
