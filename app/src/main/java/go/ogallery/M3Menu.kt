package go.ogallery
import android.content.Context
import android.view.*
import android.widget.*
import com.google.android.material.card.MaterialCardView
object M3Menu {
    fun show(ctx: Context, anchor: View, items: List<Pair<String, () -> Unit>>, dark: Boolean = false, onDismiss: (() -> Unit)? = null) {
        val d = ctx.resources.displayMetrics.density
        val isDark = dark || (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val card = MaterialCardView(ctx).apply {
            radius = 16f*d; cardElevation = 6f*d; strokeWidth = 0; preventCornerOverlap = false; clipToOutline = true
            setCardBackgroundColor(android.graphics.Color.parseColor(if (isDark) "#1D1F24" else "#F7F8FA"))
            minimumWidth = (180*d).toInt()
        }
        val layout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((6*d).toInt(),(6*d).toInt(),(6*d).toInt(),(6*d).toInt()) }
        lateinit var pw: PopupWindow
        items.forEach { (label, action) ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (48*d).toInt(); setPadding((12*d).toInt(),0,(12*d).toInt(),0)
                val tv = android.util.TypedValue(); ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true); setBackgroundResource(tv.resourceId)
                clipToOutline = true
            }
            row.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_more); layoutParams = LinearLayout.LayoutParams((20*d).toInt(),(20*d).toInt()).apply{ rightMargin=(12*d).toInt() } })
            row.addView(TextView(ctx).apply { text=label; textSize=14f; maxLines=1; setTextColor(android.graphics.Color.parseColor(if(isDark)"#FFFFFF" else "#1C1B1F")); layoutParams=LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f) })
            row.setOnClickListener { pw.dismiss(); action() }
            layout.addView(row)
        }
        card.addView(layout)
        pw = PopupWindow(card, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable=true; setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            setOnDismissListener { onDismiss?.invoke() }
        }
        card.alpha=0f; card.scaleX=0.96f; card.scaleY=0.96f
        pw.showAsDropDown(anchor,0,(4*d).toInt(),Gravity.END)
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start()
    }
}
