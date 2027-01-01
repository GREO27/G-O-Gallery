package go.ogallery
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import com.google.android.material.card.MaterialCardView
object M3Menu {
    fun show(ctx: Context, anchor: View, items: List<Pair<String, () -> Unit>>, dark: Boolean = false, onDismiss: (() -> Unit)? = null) {
        val d = ctx.resources.displayMetrics.density
        val isDark = dark || (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val card = MaterialCardView(ctx).apply {
            radius = 16f*d; cardElevation = 0f; strokeWidth = 0; preventCornerOverlap = false
            setCardBackgroundColor(Color.parseColor(if (isDark) "#1D1F24" else "#F7F8FA"))
            minimumWidth = (240*d).toInt(); layoutParams = ViewGroup.LayoutParams((240*d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val layout = LinearLayout(ctx).apply { orientation=LinearLayout.VERTICAL; setPadding((6*d).toInt(),(6*d).toInt(),(6*d).toInt(),(6*d).toInt()); layoutParams=LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
        lateinit var pw: PopupWindow
        items.forEach { (label, action) ->
            val mask = GradientDrawable().apply { cornerRadius=12f*d; setColor(Color.WHITE) }
            val ripple = RippleDrawable(android.content.res.ColorStateList.valueOf(Color.parseColor(if(isDark)"#22FFFFFF" else "#14000000")), null, mask)
            val row = LinearLayout(ctx).apply {
                orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; minimumHeight=(48*d).toInt()
                setPadding((12*d).toInt(),0,(12*d).toInt(),0); background=ripple
                layoutParams=LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            row.addView(TextView(ctx).apply { text=label; textSize=14f; maxLines=1; setTextColor(Color.parseColor(if(isDark)"#F2F2F7" else "#1C1B1F")); layoutParams=LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
            row.setOnClickListener { pw.dismiss(); action() }
            layout.addView(row)
        }
        card.addView(ScrollView(ctx).apply { addView(layout) }); val wrapper = android.widget.FrameLayout(ctx).apply { setPadding(0,0,(12*d).toInt(),0); addView(card) }
        pw = PopupWindow(wrapper, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isFocusable=true; isOutsideTouchable=true; setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setOnDismissListener { onDismiss?.invoke() }
        }
        if (dark && android.os.Build.VERSION.SDK_INT < 30) pw.isFocusable=false
        pw.showAsDropDown(anchor,0,(4*d).toInt(),Gravity.END)
        if (dark && android.os.Build.VERSION.SDK_INT < 30) { pw.isFocusable=true; pw.update() }
    }
}
