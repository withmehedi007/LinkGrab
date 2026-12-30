package app.linkgrab

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView

/**
 * A few small words that jump out of the icon and slip back in. The window ends at the icon's edge and
 * clips the text, which makes the text look as if it comes from inside the icon.
 */
class Bubble(
    private val context: Context,
    private val windows: WindowManager,
    private val icon: WindowManager.LayoutParams,
) {
    private val next = ArrayDeque<String>()
    private var showing = false
    private var attached = false

    private val label = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 12f
        maxLines = 1
        setPadding(dp(10), dp(5), dp(10), dp(5))
        setShadowLayer(dp(2).toFloat(), 0f, 0f, Color.BLACK)
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(Color.parseColor("#80202A27"))
        }
    }
    private val frame = FrameLayout(context).apply {
        addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    private val params = WindowManager.LayoutParams(
        0, 0, icon.type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = icon.gravity
        // Android lets touches pass through to the app below only when a window is less than 80% solid.
        alpha = 0.78f
        title = "LinkGrab text"
    }

    fun tell(text: String) {
        next.addLast(text)
        // Old news is not worth waiting for.
        while (next.size > MAX_WAITING) next.removeFirst()
        if (!showing) showNext()
    }

    fun hide() {
        next.clear()
        showing = false
        label.animate().cancel()
        label.removeCallbacks(goBack)
        if (attached) windows.removeView(frame)
        attached = false
    }

    private fun showNext() {
        val text = next.removeFirstOrNull() ?: return hide()
        showing = true
        label.text = text
        label.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        // Room for the little jump past the end position.
        val width = label.measuredWidth + dp(16)
        val screen = context.resources.displayMetrics.widthPixels
        val iconOnLeft = screen - icon.x - icon.width / 2 < screen / 2
        params.width = width
        params.height = label.measuredHeight
        params.x = if (iconOnLeft) (icon.x - width).coerceAtLeast(0) else icon.x + icon.width
        params.y = icon.y + (icon.height - label.measuredHeight) / 2
        (label.layoutParams as FrameLayout.LayoutParams).gravity = if (iconOnLeft) Gravity.START else Gravity.END
        hidden = if (iconOnLeft) -width.toFloat() else width.toFloat()
        label.translationX = hidden
        if (attached) windows.updateViewLayout(frame, params) else windows.addView(frame, params)
        attached = true
        label.requestLayout()
        label.post {
            label.animate().translationX(0f).setDuration(280).setInterpolator(OvershootInterpolator(1.6f)).withEndAction {
                label.postDelayed(goBack, STAY_MS)
            }
        }
    }

    private var hidden = 0f
    private val goBack = Runnable {
        label.animate().translationX(hidden).setDuration(180).setInterpolator(AccelerateInterpolator()).withEndAction {
            if (showing) showNext()
        }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val STAY_MS = 1000L
        const val MAX_WAITING = 2
    }
}
