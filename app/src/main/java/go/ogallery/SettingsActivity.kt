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
        val d = resources.displayMetrics.density; fun dp(v:Int)=(v*d).toInt()
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(24)) }
        fun title(t: String) = TextView(this).apply { text = t; textSize = 24f; setPadding(48, 24, 48, 16) }
        fun section(t: String) = TextView(this).apply { text = t; textSize = 17f; setPadding(dp(16), dp(24), dp(16), dp(12)); ; typeface = android.graphics.Typeface.DEFAULT_BOLD }
        fun row(label: String, value: String, click: (() -> Unit)? = null): View {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)); background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(android.graphics.Color.parseColor("#1C1C1E")) }; layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
                minimumHeight = dp(56)
                if (click != null) { isClickable = true; setBackgroundResource(android.R.attr.selectableItemBackground.let { a -> val tv = android.util.TypedValue(); theme.resolveAttribute(a, tv, true); tv.resourceId }); setOnClickListener { click() } }
            }
            box.addView(TextView(this).apply { text = label; textSize = 16f })
            box.addView(TextView(this).apply { text = value; textSize = 13f; alpha = 0.7f })
            return box
        }
        fun picker(label: String, items: Array<String>, current: Int, onPick: (Int) -> Unit) {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle(label)
                .setSingleChoiceItems(items, current) { d, i -> onPick(i); d.dismiss(); recreate() }.show()
        }
        layout.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; addView(android.widget.ImageButton(this@SettingsActivity).apply { setImageResource(R.drawable.ic_back); background = null; setPadding(dp(12),dp(12),dp(12),dp(12)); setOnClickListener { finish() } }); addView(title("Settings")) })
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
        layout.addView(row("Double tap seek", "${prefs.tapSeconds} seconds") {
            picker("Double tap seek", arrayOf("5","10","15","30","60"), listOf(5,10,15,30,60).indexOf(prefs.tapSeconds).coerceAtLeast(0)) { i ->
                prefs.tapSeconds = listOf(5,10,15,30,60)[i]
            }
        })
        layout.addView(row("Default repeat", arrayOf("Off","One","All","Shuffle")[prefs.repeatDefault]) {
            picker("Default repeat", arrayOf("Off","One","All","Shuffle"), prefs.repeatDefault) { i -> prefs.repeatDefault = i }
        })
        layout.addView(Switch(this).apply {
            text = "Immersive view\nHide system bars"; isChecked = prefs.immersive; setPadding(dp(16), dp(16), dp(16), dp(16)); minimumHeight = dp(56)
            setOnCheckedChangeListener { _, c -> prefs.immersive = c }
        })
        layout.addView(Switch(this).apply {
            text = "Background play\nKeep playing in background"; isChecked = prefs.backgroundPlay; setPadding(dp(16), dp(16), dp(16), dp(16)); minimumHeight = dp(56)
            setOnCheckedChangeListener { _, c -> prefs.backgroundPlay = c }
        })
        layout.addView(Switch(this).apply {
            text = "Hide fade effect\nRemove bar fade"; isChecked = prefs.hideFade; setPadding(dp(16), dp(16), dp(16), dp(16)); minimumHeight = dp(56)
            setOnCheckedChangeListener { _, c -> prefs.hideFade = c }
        })
        layout.addView(Switch(this).apply {
            text = "Hold sides for 2x\nHold left or right side"; isChecked = prefs.holdSpeed; setPadding(dp(16), dp(16), dp(16), dp(16)); minimumHeight = dp(56)
            setOnCheckedChangeListener { _, c -> prefs.holdSpeed = c }
        })
        layout.addView(section("About"))
        layout.addView(row("Version", try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }))
        layout.addView(Switch(this).apply {
            text = "Crash log\nSave crash reports"; isChecked = prefs.crashLog; setPadding(dp(16), dp(16), dp(16), dp(16))
            minimumHeight = dp(56)
            setOnCheckedChangeListener { _, c -> prefs.crashLog = c }
        })
        setContentView(ScrollView(this).apply { clipToPadding = false; addView(layout) })
    }
}
