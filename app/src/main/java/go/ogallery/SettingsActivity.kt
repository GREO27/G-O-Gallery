package go.ogallery
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
class SettingsActivity : AppCompatActivity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s); setContentView(R.layout.activity_settings)
        val prefs = Prefs(this); val list = findViewById<LinearLayout>(R.id.settingsList)
        findViewById<ImageButton>(R.id.back).setOnClickListener { finish() }
        fun row(label: String, value: String, click: (TextView) -> Unit) {
            val d = resources.displayMetrics.density
            val tv = TextView(this).apply { text = "$label\n$value"; textSize = 16f; setPadding((24*d).toInt(),(8*d).toInt(),(24*d).toInt(),(8*d).toInt()); gravity = android.view.Gravity.CENTER_VERTICAL }
            val card = com.google.android.material.card.MaterialCardView(this).apply {
                radius = 16f * d; setCardBackgroundColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer, android.graphics.Color.GRAY)); cardElevation = 0f; strokeWidth = 0; preventCornerOverlap = false
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (56*d).toInt()).apply { bottomMargin = (8*d).toInt() }
                setOnClickListener { click(tv) }; addView(tv)
            }
            list.addView(card)
        }
        fun pick(title: String, items: Array<String>, cur: Int, tv: TextView, label: String, on: (Int) -> String) {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle(title).setSingleChoiceItems(items, cur) { d, j -> tv.text = "$label\n" + on(j); d.dismiss() }.show()
        }
        row("Theme", arrayOf("System","Light","Dark")[prefs.theme]) { tv -> pick("Theme", arrayOf("System","Light","Dark"), prefs.theme, tv, "Theme") { prefs.theme = it; androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(when(it){1->androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO;2->androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES;else->androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM}); arrayOf("System","Light","Dark")[it] } }
        row("Home screen", if (prefs.homeAll) "All media" else "Folders") { tv -> pick("Home screen", arrayOf("Folders","All media"), if (prefs.homeAll) 1 else 0, tv, "Home screen") { prefs.homeAll = it == 1; if (it == 1) "All media" else "Folders" } }
        row("View type", if (prefs.viewList) "List" else "Columns") { tv -> pick("View type", arrayOf("List","Columns"), if (prefs.viewList) 0 else 1, tv, "View type") { prefs.viewList = it == 0; arrayOf("List","Columns")[it] } }
        row("Sort", arrayOf("Date","Name","Size","Duration")[prefs.sort.coerceIn(0,3)]) { tv ->
            val names = arrayOf("Date","Name","Size","Duration")
            val pairs = arrayOf(arrayOf("Newest","Oldest"), arrayOf("A to Z","Z to A"), arrayOf("Largest","Smallest"), arrayOf("Longest","Shortest"))
            var selectedSort = prefs.sort.coerceIn(0,3)
            var selectedAsc = prefs.sortAsc
            var custom = prefs.folderSorts.isNotEmpty()
            val radioButtons = mutableListOf<android.widget.RadioButton>()
            val pillButtons = mutableListOf<com.google.android.material.button.MaterialButton>()
            fun updateSortRows() {
                radioButtons.forEachIndexed { idx, rb -> rb.isChecked = !custom && idx == selectedSort }
                pillButtons.forEachIndexed { idx, pill ->
                    val active = !custom && idx == selectedSort
                    pill.text = pairs[idx][if (selectedAsc) 1 else 0]
                    pill.isEnabled = active
                    pill.alpha = if (active) 1f else 0.55f
                    pill.setTextColor(if (active) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#333333"))
                    pill.backgroundTintList = android.content.res.ColorStateList.valueOf(
                        android.graphics.Color.parseColor(if (active) "#2196F3" else "#E0E2E8"))
                }
            }
            val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48,16,48,0) }
            val group = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            names.forEachIndexed { i, name ->
                val rowLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(0,8,0,8) }
                val radio = android.widget.RadioButton(this).apply {
                    id = android.view.View.generateViewId(); text = name
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        selectedSort = i; custom = false
                        prefs.sort = i; prefs.sortAsc = selectedAsc; prefs.folderSorts = ""; prefs.folderOrder = ""
                        tv.text = "Sort\n" + name; updateSortRows()
                    }
                }
                radioButtons.add(radio); rowLayout.addView(radio)
                val pill = com.google.android.material.button.MaterialButton(this).apply {
                    maxLines = 1; ellipsize = null; setPadding(14,6,14,6)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    setOnClickListener {
                        if (custom || i != selectedSort) return@setOnClickListener
                        selectedAsc = !selectedAsc; prefs.sortAsc = selectedAsc; updateSortRows()
                    }
                }
                pillButtons.add(pill); rowLayout.addView(pill)
                group.addView(rowLayout)
            }
            updateSortRows()
            layout.addView(group)
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this).setTitle(if (custom) "Sort    Custom" else "Sort").setView(layout).show()
        }
        row("Decoder bawaan", when(prefs.defaultDecoder){"hw"->"HW Direct";"sw"->"SW";else->"HW Copy"}) { tv -> pick("Decoder bawaan", arrayOf("HW Direct","HW Copy","SW"), listOf("hw","hw_plus","sw").indexOf(prefs.defaultDecoder), tv, "Decoder bawaan") { prefs.defaultDecoder = listOf("hw","hw_plus","sw")[it]; arrayOf("HW Direct","HW Copy","SW")[it] } }
        row("Double tap seek", "${prefs.tapSeconds} seconds") { tv -> pick("Double tap seek", arrayOf("5","10","15","30","60"), listOf(5,10,15,30,60).indexOf(prefs.tapSeconds).coerceAtLeast(0), tv, "Double tap seek") { prefs.tapSeconds = listOf(5,10,15,30,60)[it]; "${prefs.tapSeconds} seconds" } }
        fun sw(label: String, cur: Boolean, on: (Boolean) -> Unit) {
            val d = resources.displayMetrics.density
            val card = com.google.android.material.card.MaterialCardView(this).apply {
                radius = 16f*d; cardElevation=0f; strokeWidth=0; preventCornerOverlap=false
                setCardBackgroundColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer, android.graphics.Color.GRAY))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply{ bottomMargin=(8*d).toInt() }
                addView(com.google.android.material.materialswitch.MaterialSwitch(this@SettingsActivity).apply { text=label; isChecked=cur; setPadding((24*resources.displayMetrics.density).toInt(),20,24,20); setOnCheckedChangeListener{_,v->on(v)} })
            }
            list.addView(card)
        }
        sw("Immersive view", prefs.immersive) { prefs.immersive = it }
        sw("Background play", prefs.backgroundPlay) { prefs.backgroundPlay = it }
        sw("Hide gradient (top & bottom)", prefs.hideFade) { prefs.hideFade = it }
        sw("Hold sides for 2x", prefs.holdSpeed) { prefs.holdSpeed = it }
        sw("Tap sides for next/prev", prefs.tapSide) { prefs.tapSide = it }
        sw("Swipe volume & brightness", prefs.swipeVolumeBrightness) { prefs.swipeVolumeBrightness = it }
        sw("Crash log", prefs.crashLog) { prefs.crashLog = it }
    }
}
