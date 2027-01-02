package go.ogallery

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors

// Komponen bersama popup Sort by (Main, Settings, Doomscroll) agar tampilan konsisten.
object SortUi {
    val names = arrayOf("Date", "Name", "Size", "Duration")
    val pairs = arrayOf(
        arrayOf("Newest", "Oldest"), arrayOf("A to Z", "Z to A"),
        arrayOf("Largest", "Smallest"), arrayOf("Longest", "Shortest")
    )

    private fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    // Baris judul dialog: judul kiri, elemen kanan (toggle/pill) sejajar vertikal (Y sama).
    fun titleRow(c: Context, title: String, right: View? = null): LinearLayout {
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(c, 24), dp(c, 20), dp(c, 24), dp(c, 4))
            addView(TextView(c).apply {
                text = title; textSize = 22f
                setTextColor(MaterialColors.getColor(c, com.google.android.material.R.attr.colorOnSurface, Color.WHITE))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (right != null) addView(right)
        }
    }

    fun pill(c: Context): MaterialButton = MaterialButton(c).apply {
        maxLines = 1; ellipsize = null; isAllCaps = false
        setPadding(dp(c, 14), dp(c, 6), dp(c, 14), dp(c, 6))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    // Pill terpilih mengikuti warna toggle switch aktif di Pengaturan:
    // track switch = colorPrimaryContainer, teks = colorOnPrimaryContainer.
    fun stylePill(pill: MaterialButton, active: Boolean, text: String) {
        val c = pill.context
        pill.text = text
        pill.isEnabled = active
        pill.alpha = if (active) 1f else 0.55f
        val bg = MaterialColors.getColor(c,
            if (active) com.google.android.material.R.attr.colorPrimaryContainer
            else com.google.android.material.R.attr.colorSurfaceContainerHighest, Color.GRAY)
        val fg = MaterialColors.getColor(c,
            if (active) com.google.android.material.R.attr.colorOnPrimaryContainer
            else com.google.android.material.R.attr.colorOnSurfaceVariant, Color.DKGRAY)
        pill.backgroundTintList = ColorStateList.valueOf(bg)
        pill.setTextColor(fg)
    }

    // Label pill kecil (mis. "Custom") nempel kanan judul, ukuran teks sama baris sort.
    fun badge(c: Context, text: String): TextView {
        val bg = MaterialColors.getColor(c, com.google.android.material.R.attr.colorPrimaryContainer, Color.GRAY)
        val fg = MaterialColors.getColor(c, com.google.android.material.R.attr.colorOnPrimaryContainer, Color.DKGRAY)
        return TextView(c).apply {
            this.text = text; textSize = 14f; setTextColor(fg)
            setPadding(dp(c, 12), dp(c, 4), dp(c, 12), dp(c, 4))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(c, 16).toFloat(); setColor(bg)
            }
        }
    }

    fun row(c: Context, name: String, pill: MaterialButton, onRadio: () -> Unit): Pair<LinearLayout, RadioButton> {
        val radio = RadioButton(c).apply {
            id = View.generateViewId(); text = name
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onRadio() }
        }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(c, 4), 0, dp(c, 4))
            addView(radio); addView(pill)
        }
        return row to radio
    }

    fun body(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(c, 24), dp(c, 8), dp(c, 24), dp(c, 8))
    }
}
