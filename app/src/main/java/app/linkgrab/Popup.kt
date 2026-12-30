package app.linkgrab

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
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
) : IconView(context) {

    private val windows = context.getSystemService(WindowManager::class.java)
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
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
        // Measured from the right edge, so the icon stays there when the phone is turned.
        gravity = Gravity.TOP or Gravity.END
        x = dp(8)
        y = dp(120)
        title = "LinkGrab popup"
    }

    private val bubble = Bubble(context, windows, params)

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
        bubble.hide()
        windows.removeView(this)
    }

    /** Lets a few words jump out of the icon for a moment. */
    fun tell(text: String) {
        if (attached) bubble.tell(text)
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
                    params.x = (startX - dx.toInt()).coerceAtLeast(0)
                    params.y = (startY + dy.toInt()).coerceAtLeast(0)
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
        if (!byTap && about.label == OWN_CLIP) return
        if (Build.VERSION.SDK_INT >= 33 && about.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context) ?: ""
        EventLog.add("read clipboard in ${SystemClock.uptimeMillis() - checkStarted} ms, tap=$byTap")
        onCopied(text, byTap)
    }

    companion object {
        /** Marks links copied from this app's own list. */
        const val OWN_CLIP = "LinkGrab"

        private const val SIZE_DP = 42
        private const val RESTING = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

        /** Has focus, but ALT_FOCUSABLE_IM leaves the keyboard with the app the user is typing in. */
        private const val CHECKING = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        private val CHECK_AFTER_MS = longArrayOf(700, 2000, 4500)
        private const val FOCUS_TIMEOUT_MS = 500L
    }
}
