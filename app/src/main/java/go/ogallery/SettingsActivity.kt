package go.ogallery
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val prefs = Prefs(this)
        val d = resources.displayMetrics.density; fun dp(v:Int)=(v*d).toInt()
        fun card(title: String, sub: String, click: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16)); minimumHeight = dp(72)
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(android.graphics.Color.parseColor("#161618")) }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
                isClickable = true; setOnClickListener { click() }
                addView(ImageView(this@SettingsActivity).apply { setImageResource(android.R.drawable.ic_menu_preferences); layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) } })
                addView(LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    addView(TextView(this@SettingsActivity).apply { text = title; textSize = 16f; setTextColor(android.graphics.Color.WHITE) })
                    addView(TextView(this@SettingsActivity).apply { text = sub; textSize = 13f; setTextColor(android.graphics.Color.parseColor("#8E8E93")) })
                })
                addView(TextView(this@SettingsActivity).apply { text = ">"; textSize = 20f; setTextColor(android.graphics.Color.parseColor("#8E8E93")) })
            }
        }
        fun picker(label: String, items: Array<String>, current: Int, onPick: (Int) -> Unit) {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(items, current) { dlg, i -> onPick(i); dlg.dismiss(); recreate() }.show()
        }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(28)); setBackgroundColor(android.graphics.Color.BLACK) }
        layout.addView(LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56)
            addView(ImageButton(this@SettingsActivity).apply { setImageResource(R.drawable.ic_back); background = null; setPadding(dp(12),dp(12),dp(12),dp(12)); setOnClickListener { finish() } })
            addView(TextView(this@SettingsActivity).apply { text = "Settings"; textSize = 20f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(android.graphics.Color.WHITE) })
        })
        layout.addView(card("General", "Theme, home screen") { picker("Theme", arrayOf("System","Light","Dark"), prefs.theme) { prefs.theme = it } })
        layout.addView(card("Folder view", "View type, columns, sort by") { picker("View type", arrayOf("List","Columns"), if (prefs.viewList) 0 else 1) { prefs.viewList = it == 0 } })
        layout.addView(card("Video player", "Seek, repeat, immersive, background play") { picker("Double tap seek", arrayOf("5","10","15","30","60"), 0) { prefs.tapSeconds = listOf(5,10,15,30,60)[it] } })
        layout.addView(TextView(this).apply { text = "About"; textSize = 13f; setTextColor(android.graphics.Color.parseColor("#34D399")); setPadding(dp(6), dp(16), 0, dp(8)) })
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
        layout.addView(card("About", "Version $ver, crash log") {})
        setContentView(ScrollView(this).apply { clipToPadding = false; setBackgroundColor(android.graphics.Color.BLACK); addView(layout) })
    }
}
