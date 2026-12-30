package app.linkgrab

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Short history shown on the main screen, so a failed test can be read without a PC. */
object EventLog {
    private const val MAX = 60
    private val main = Handler(Looper.getMainLooper())
    private val lines = ArrayDeque<String>()
    var onChange: (() -> Unit)? = null

    fun add(message: String) {
        Log.i("LinkGrab", message)
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(lines) {
            lines.addFirst("$time  $message")
            while (lines.size > MAX) lines.removeLast()
        }
        main.post { onChange?.invoke() }
    }

    fun text(): String = synchronized(lines) { lines.joinToString("\n") }
}
