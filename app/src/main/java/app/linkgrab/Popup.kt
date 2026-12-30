package app.linkgrab

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

/**
 * The small round floating icon, which is also how the app notices copied links.
 *
 * Since Android 10 only the app whose window has focus may read the clipboard. The icon normally
 * has no focus, so the app underneath works as usual. Shortly after the user touches the screen it
 * takes focus for an instant, checks whether something new was copied, and gives focus back.
 */
@SuppressLint("ViewConstructor")
class Popup(
    context: Context,
    private val onCopied: (text: CharSequence, byTap: Boolean) -> Unit,
    private val onTap: () -> Boolean,
) : View(context) {

    sealed interface Look
    data object Idle : Look
    data object Working : Look
    data class Percent(val value: Int) : Look
    data object Done : Look
    data object Failed : Look

    private val windows = context.getSystemService(WindowManager::class.java)
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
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
    private var look: Look = Idle
    private var waiting = 0
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    /** While false the icon only shows progress and never looks at the clipboard. */
    var watching = false
        set(value) {
            if (value && !field) lastSeen = System.currentTimeMillis()
            field = value
        }

    private var lastSeen = System.currentTimeMillis()
    private var checking = false
    private var checkByTap = false
    private var checkStarted = 0L
    private var attached = false

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false

    @Suppress("DEPRECATION")
    private val params = WindowManager.LayoutParams(
        dp(SIZE_DP),
        dp(SIZE_DP),
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE,
        RESTING,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dp(12)
        y = dp(120)
        title = "LinkGrab popup"
    }

    private val check = Runnable { startCheck(byTap = false) }
    private val giveUp = Runnable {
        // Normal while the notification panel is open. The next touch schedules new checks.
        if (checking) endCheck()
    }

    /** Before Android 10 copied text is announced to every app, so no focus trick is needed. */
    private val oldListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (watching) readClipboard(byTap = false)
    }

    init {
        contentDescription = context.getString(R.string.st_waiting)
        setOnClickListener { if (!onTap() && watching) startCheck(byTap = true) }
    }

    fun show() {
        windows.addView(this, params)
        attached = true
        if (Build.VERSION.SDK_INT < 29) clipboard.addPrimaryClipChangedListener(oldListener)
    }

    fun hide() {
        if (!attached) return
        attached = false
        if (Build.VERSION.SDK_INT < 29) clipboard.removePrimaryClipChangedListener(oldListener)
        removeCallbacks(check)
        removeCallbacks(giveUp)
        windows.removeView(this)
    }

    /** [description] is what a screen reader says, because the icon itself has no words. */
    fun setLook(look: Look, waiting: Int, description: String) {
        this.look = look
        this.waiting = waiting
        contentDescription = description
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = c - dp(3)
        fill.color = Color.parseColor(
            when (look) {
                Idle -> "#CC202A27"
                Working, is Percent -> "#E60B4F8A"
                Done -> "#E60B6E4F"
                Failed -> "#E6B3261E"
            },
        )
        canvas.drawCircle(c, c, r, fill)
        line.strokeWidth = r * 0.14f
        val s = r * 0.42f
        mark.rewind()
        when (val now = look) {
            Idle -> {
                mark.moveTo(c, c - s); mark.lineTo(c, c + s * 0.45f)
                mark.moveTo(c - s * 0.6f, c - s * 0.1f); mark.lineTo(c, c + s * 0.5f); mark.lineTo(c + s * 0.6f, c - s * 0.1f)
                mark.moveTo(c - s * 0.8f, c + s); mark.lineTo(c + s * 0.8f, c + s)
            }
            Working -> {
                arc(canvas, c, r, start = (SystemClock.uptimeMillis() % 1000) * 0.36f, sweep = 100f)
                postInvalidateOnAnimation()
            }
            is Percent -> {
                arc(canvas, c, r, start = -90f, sweep = 3.6f * now.value)
                text(canvas, now.value.toString(), c, c, r * 0.78f)
            }
            Done -> { mark.moveTo(c - s, c + s * 0.1f); mark.lineTo(c - s * 0.25f, c + s * 0.8f); mark.lineTo(c + s, c - s * 0.7f) }
            Failed -> { mark.moveTo(c, c - s); mark.lineTo(c, c + s * 0.25f); mark.moveTo(c, c + s); mark.lineTo(c, c + s + 0.1f) }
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

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> scheduleChecks()
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                startY = params.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                if (dragging) {
                    params.x = startX + dx.toInt()
                    params.y = startY + dy.toInt()
                    windows.updateViewLayout(this, params)
                }
            }
            MotionEvent.ACTION_UP -> if (!dragging) performClick()
        }
        return true
    }

    /** Apps often fetch a short link before copying it, so look more than once after the last touch. */
    private fun scheduleChecks() {
        if (Build.VERSION.SDK_INT < 29 || !watching) return
        removeCallbacks(check)
        for (delay in CHECK_AFTER_MS) postDelayed(check, delay)
    }

    private fun startCheck(byTap: Boolean) {
        if (!attached || checking) return
        checking = true
        checkByTap = byTap
        checkStarted = SystemClock.uptimeMillis()
        params.flags = CHECKING
        windows.updateViewLayout(this, params)
        postDelayed(giveUp, FOCUS_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus || !checking) return
        val byTap = checkByTap
        try {
            readClipboard(byTap)
        } finally {
            endCheck()
        }
    }

    private fun endCheck() {
        checking = false
        removeCallbacks(giveUp)
        if (!attached) return
        params.flags = RESTING
        windows.updateViewLayout(this, params)
    }

    private fun readClipboard(byTap: Boolean) {
        val about = clipboard.primaryClipDescription
        if (about == null) {
            if (byTap) onCopied("", true)
            return
        }
        // Looking at the description is silent. Only reading the text makes Android show its notice.
        if (Build.VERSION.SDK_INT >= 26) {
            if (!byTap && about.timestamp <= lastSeen) return
            lastSeen = about.timestamp
        }
        if (Build.VERSION.SDK_INT >= 33 && about.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context) ?: ""
        EventLog.add("read clipboard in ${SystemClock.uptimeMillis() - checkStarted} ms, tap=$byTap")
        onCopied(text, byTap)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val SIZE_DP = 42
        const val RESTING = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

        /** Has focus, but ALT_FOCUSABLE_IM leaves the keyboard with the app the user is typing in. */
        const val CHECKING = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        val CHECK_AFTER_MS = longArrayOf(700, 2000, 4500)
        const val FOCUS_TIMEOUT_MS = 500L
    }
}
