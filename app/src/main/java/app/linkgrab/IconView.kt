package app.linkgrab

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View

/** What the round icon is showing. */
sealed interface Look {
    data object Idle : Look
    data object Working : Look
    data class Percent(val value: Int) : Look
    data object Done : Look
    data object Failed : Look
}

/** Draws the round icon. It is see-through while waiting and solid while it has something to say. */
open class IconView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val ring = RectF()
    private val mark = Path()
    private var look: Look = Look.Idle
    private var waiting = 0

    /** Kept in a field, because Android itself does not hold on to this listener. */
    private val onSetting = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Prefs.of(context).registerOnSharedPreferenceChangeListener(onSetting)
    }

    override fun onDetachedFromWindow() {
        Prefs.of(context).unregisterOnSharedPreferenceChangeListener(onSetting)
        super.onDetachedFromWindow()
    }

    /** [description] is what a screen reader says, because the icon itself has no words. */
    fun setLook(look: Look, waiting: Int, description: String) {
        this.look = look
        this.waiting = waiting
        contentDescription = description
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (look != Look.Idle) return paint(canvas)
        val layer = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Prefs.visibility(context) * 255 / 100)
        paint(canvas)
        canvas.restoreToCount(layer)
    }

    private fun paint(canvas: Canvas) {
        val c = width / 2f
        val r = c - dp(3)
        fill.color = Color.parseColor(
            when (look) {
                Look.Idle -> "#202A27"
                Look.Working, is Look.Percent -> "#E60B4F8A"
                Look.Done -> "#E60B6E4F"
                Look.Failed -> "#E6B3261E"
            },
        )
        canvas.drawCircle(c, c, r, fill)
        line.strokeWidth = r * 0.14f
        val s = r * 0.42f
        mark.rewind()
        when (val now = look) {
            Look.Idle -> {
                mark.moveTo(c, c - s); mark.lineTo(c, c + s * 0.45f)
                mark.moveTo(c - s * 0.6f, c - s * 0.1f); mark.lineTo(c, c + s * 0.5f); mark.lineTo(c + s * 0.6f, c - s * 0.1f)
                mark.moveTo(c - s * 0.8f, c + s); mark.lineTo(c + s * 0.8f, c + s)
            }
            Look.Working -> {
                arc(canvas, c, r, start = (SystemClock.uptimeMillis() % 1000) * 0.36f, sweep = 100f)
                postInvalidateOnAnimation()
            }
            is Look.Percent -> {
                arc(canvas, c, r, start = -90f, sweep = 3.6f * now.value)
                text(canvas, now.value.toString(), c, c, r * 0.78f)
            }
            Look.Done -> { mark.moveTo(c - s, c + s * 0.1f); mark.lineTo(c - s * 0.25f, c + s * 0.8f); mark.lineTo(c + s, c - s * 0.7f) }
            Look.Failed -> { mark.moveTo(c, c - s); mark.lineTo(c, c + s * 0.25f); mark.moveTo(c, c + s); mark.lineTo(c, c + s + 0.1f) }
        }
        canvas.drawPath(mark, line)
        if (waiting > 0) {
            val badge = r * 0.42f
            val x = width - badge
            fill.color = Color.parseColor("#FFB26A00")
            canvas.drawCircle(x, badge, badge, fill)
            text(canvas, if (waiting > 9) "9+" else waiting.toString(), x, badge, badge * 1.3f)
        }
    }

    private fun arc(canvas: Canvas, c: Float, r: Float, start: Float, sweep: Float) {
        val inset = r - line.strokeWidth * 1.3f
        ring.set(c - inset, c - inset, c + inset, c + inset)
        canvas.drawArc(ring, start, sweep, false, line)
    }

    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float) {
        words.textSize = size
        canvas.drawText(value, x, y - (words.ascent() + words.descent()) / 2, words)
    }

    protected fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
