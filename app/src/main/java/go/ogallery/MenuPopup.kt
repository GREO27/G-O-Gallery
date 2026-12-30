package go.ogallery

import android.content.Context
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.google.android.material.card.MaterialCardView

object MenuPopup {
    fun show(context: Context, anchor: View, items: List<String>, onClick: (String) -> Unit) {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val card = MaterialCardView(context).apply {
            radius = dp(16).toFloat()
            cardElevation = dp(6).toFloat()
            preventCornerOverlap = true
            setCardBackgroundColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainer))
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        card.addView(list)
        val popup = PopupWindow(card, dp(240), LinearLayout.LayoutParams.WRAP_CONTENT, true).apply {
            elevation = dp(6).toFloat()
            isOutsideTouchable = true
        }
        items.forEach { title ->
            list.addView(TextView(context).apply {
                text = title
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), 0, dp(20), 0)
                minHeight = dp(52)
                background = context.getDrawable(R.drawable.menu_item_ripple)
                setOnClickListener { popup.dismiss(); onClick(title) }
            })
        }
        popup.showAsDropDown(anchor, -dp(192), 0, Gravity.END)
    }
}
