package go.ogallery
import android.content.Context
import android.os.Build
import android.graphics.*
import android.util.AttributeSet
import android.view.View
class SubtitleViewCustom @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    var text: String = ""; var textSizeSp = 18f; var color = Color.WHITE
    var boldSize = 0; var outlineSize = 2; var bgSize = 8; var bgOpacity = 50; var bold = true; var bottomPercent = 8; var fontFile: String? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedFontPath: String? = null; private var cachedTypeface: Typeface? = null
    override fun onDraw(canvas: Canvas) {
        if (text.isEmpty()) return
        val d = resources.displayMetrics.density
        paint.textSize = textSizeSp * resources.displayMetrics.scaledDensity
        if (fontFile != cachedFontPath) { cachedFontPath = fontFile; cachedTypeface = fontFile?.let { try { Typeface.createFromFile(it) } catch (_: Exception) { null } } }
        val base = cachedTypeface ?: Typeface.DEFAULT
        val effectiveBold = when { boldSize > 0 -> boldSize; bold -> 1; else -> 0 }
        paint.isFakeBoldText = false
        paint.typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, intArrayOf(400,550,700,900)[effectiveBold], false)
            else Typeface.create(base, if (effectiveBold == 0) Typeface.NORMAL else Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        val lines = text.split("\n")
        val padH = bgSize * 1.5f * d; val padV = bgSize * 0.6f * d
        val lineH = paint.fontMetrics.let { it.descent - it.ascent }
        val maxW = lines.maxOf { paint.measureText(it) }
        val totalH = lineH * lines.size
        val bottom = height - height * bottomPercent / 100f
        val top = bottom - totalH
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(bgOpacity * 255 / 100, 0, 0, 0) }
        canvas.drawRoundRect(RectF(width/2f - maxW/2 - padH, top - padV, width/2f + maxW/2 + padH, bottom + padV), 8f*d, 8f*d, bg)
        lines.forEachIndexed { i, line ->
            val y = top - paint.fontMetrics.ascent + i * lineH
            if (outlineSize > 0) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = outlineSize * d
                paint.strokeJoin = Paint.Join.ROUND; paint.color = Color.BLACK
                canvas.drawText(line, width/2f, y, paint)
            }
            if (Build.VERSION.SDK_INT < 28 && effectiveBold >= 2) { paint.style = Paint.Style.FILL_AND_STROKE; paint.strokeWidth = (if (effectiveBold == 2) 0.4f else 0.9f) * d } else paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawText(line, width/2f, y, paint)
        }
    }
}
