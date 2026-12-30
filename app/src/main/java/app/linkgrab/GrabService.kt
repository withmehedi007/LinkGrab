package app.linkgrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds download mode: the popup, the queue and the notification. */
class GrabService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private var waiting = 0
    private var busy = false
    private var popup: Popup? = null
    private var failed: String? = null
    private val manager get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val mode = NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
            // Lowest importance: the list waits in the panel and never drops down over the video.
            val saved = NotificationChannel(SAVED, getString(R.string.channel_videos), NotificationManager.IMPORTANCE_MIN)
            manager.createNotificationChannels(listOf(mode, saved))
            manager.deleteNotificationChannel(OLD_VIDEOS)
        }
        scope.launch { for (url in queue) work(url) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION, notification(getString(R.string.st_waiting), Look.Idle), type)
        when (intent?.action) {
            ACTION_ON -> turnOn()
            ACTION_OFF -> turnOff()
            ACTION_DOWNLOAD -> intent.getStringExtra(EXTRA_URL)?.let(::add)
        }
        stopIfIdle()
        return START_NOT_STICKY
    }

    private fun turnOn() {
        if (modeOn || !Settings.canDrawOverlays(this)) return
        openPopup()
        popup?.watching = true
        if (!busy) say(Look.Idle, getString(R.string.st_waiting))
        tell(getString(R.string.st_waiting))
        setMode(true)
        EventLog.add("mode on")
    }

    private fun turnOff() {
        if (modeOn) EventLog.add("mode off")
        popup?.watching = false
        setMode(false)
        stopIfIdle()
    }

    /** Some phones freeze an app that has nothing on screen, so the popup also stays during any download. */
    private fun openPopup() {
        if (popup != null || !Settings.canDrawOverlays(this)) return
        popup = Popup(this, ::copied, ::retryFailed).also { it.show() }
    }

    private fun setMode(on: Boolean) {
        modeOn = on
        ModeTile.refresh()
        onModeChange?.invoke()
    }

    /** Downloads already queued finish even after the mode is turned off. */
    private fun stopIfIdle(showResultFirst: Boolean = false) {
        if (modeOn || busy || waiting > 0) return
        if (showResultFirst) {
            scope.launch {
                delay(RESULT_VISIBLE_MS)
                stopIfIdle()
            }
            return
        }
        popup?.hide()
        popup = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun copied(text: CharSequence, byTap: Boolean) {
        when (val found = Links.find(text)) {
            is Links.Video -> {
                if (!busy && waiting == 0) tell(getString(R.string.say_copied))
                add(found.url)
            }
            Links.NotVideo -> tell(getString(R.string.st_not_video))
            Links.Nothing -> if (byTap) tell(getString(R.string.st_no_link))
        }
    }

    private fun retryFailed(): Boolean {
        add(failed ?: return false)
        return true
    }

    private fun add(url: String) {
        failed = null
        waiting++
        EventLog.add("queued $url")
        openPopup()
        if (busy) {
            say(look, status)
            tell(getString(R.string.say_queue, waiting))
        }
        queue.trySend(url)
    }

    private suspend fun work(url: String) {
        waiting--
        busy = true
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "linkgrab:download")
        lock.acquire(20 * 60 * 1000L)
        try {
            say(Look.Working, getString(R.string.st_preparing))
            tell(getString(R.string.say_downloading))
            val result = withContext(Dispatchers.IO) {
                Engine.prepare(applicationContext) { post(Look.Working, getString(R.string.st_updating)) }
                post(Look.Working, getString(R.string.st_starting))
                Engine.download(
                    applicationContext, url,
                    onProgress = { post(Look.Percent(it), getString(R.string.st_progress, it)) },
                    onSaving = { post(Look.Working, getString(R.string.st_saving)) },
                ).also { if (it is Engine.Saved) remember(url, it.videos) }
            }
            when (result) {
                is Engine.Saved -> {
                    result.videos.forEach(::announce)
                    tell(getString(R.string.downloaded))
                    finish(Look.Done, getString(R.string.st_done, result.videos.first().quality))
                }
                is Engine.AlreadyHave -> {
                    val text = listOf(getString(R.string.st_already), result.quality).filter { it.isNotEmpty() }.joinToString(" · ")
                    EventLog.add(text)
                    tell(text)
                    finish(Look.Done, text)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val problem = (e as? Engine.Failure)?.problem ?: Problem.OTHER
            EventLog.add("failed ($problem): ${e.message}")
            if (problem == Problem.NO_VIDEO) return skip(url)
            failed = url
            withContext(Dispatchers.IO) { rememberFailure(url, problem) }
            tell(getString(R.string.say_failed, getString(reason(problem))))
            finish(Look.Failed, getString(R.string.st_failed, getString(reason(problem))))
        } finally {
            if (lock.isHeld) lock.release()
            busy = false
            stopIfIdle(showResultFirst = true)
        }
    }

    /** Photo and text posts are not failures, so they leave no trace. */
    private suspend fun skip(url: String) {
        withContext(Dispatchers.IO) { History.of(this@GrabService).forgetFailure(url) }
        tell(getString(R.string.say_no_video))
        finish(Look.Idle, getString(R.string.st_waiting))
    }

    private fun remember(url: String, videos: List<Engine.Video>) = History.of(this).add(
        url,
        videos.map {
            History.Entry(
                url, true, System.currentTimeMillis(), it.site, it.account, it.quality, it.uri?.toString().orEmpty(),
                id = it.id, side = it.side, offered = it.offered, withAccount = it.withAccount,
            )
        },
    )

    private fun rememberFailure(url: String, problem: Problem) = History.of(this).add(
        url, listOf(History.Entry(url, false, System.currentTimeMillis(), Links.siteName(url), problem = problem.name)),
    )

    private var lastPosted = ""

    /** Called from the download thread. Repeated identical progress is dropped. */
    private fun post(look: Look, text: String) {
        if (text == lastPosted) return
        lastPosted = text
        scope.launch { if (busy) say(look, text) }
    }

    private fun finish(look: Look, text: String) {
        busy = false
        lastPosted = ""
        say(look, text)
        scope.launch {
            delay(RESULT_VISIBLE_MS)
            if (!modeOn || busy || status != text) return@launch
            // The floating icon stays red so it can be tapped to try again. The status bar goes back to normal.
            if (look == Look.Failed) notifyStatus(text, Look.Idle) else say(Look.Idle, getString(R.string.st_waiting))
        }
    }

    private var look: Look = Look.Idle
    private var status = ""

    private fun say(look: Look, text: String) {
        this.look = look
        status = text
        val full = if (waiting > 0) getString(R.string.st_queue, text, waiting) else text
        popup?.setLook(look, waiting, full)
        notifyStatus(full, look)
    }

    private var shownIcon = 0
    private var shownAt = 0L

    /** Android ignores apps that update a notification too often, so plain progress is sent once a second. */
    private fun notifyStatus(text: String, look: Look) {
        val now = SystemClock.elapsedRealtime()
        if (statusIcon(look) == shownIcon && look is Look.Percent && now - shownAt < 1000) return
        shownIcon = statusIcon(look)
        shownAt = now
        manager.notify(NOTIFICATION, notification(text, look))
    }

    private fun statusIcon(look: Look) = when (look) {
        Look.Idle -> R.drawable.ic_tile
        Look.Working, is Look.Percent -> R.drawable.ic_stat_down
        Look.Done -> R.drawable.ic_stat_done
        Look.Failed -> R.drawable.ic_stat_failed
    }

    /** A few words next to the icon. Without permission to show the icon, a normal Android message. */
    private fun tell(text: String) {
        popup?.tell(text) ?: Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    /** A silent line in the panel per video, collected under "5 videos downloaded". Tapping one plays it. */
    private fun announce(video: Engine.Video) {
        val id = nextId++
        val open = if (video.uri == null) Intent(this, MainActivity::class.java) else openVideo(video.uri)
        val replaced = if (video.replaced.isEmpty()) "" else getString(R.string.replaced, video.replaced)
        val text = listOf(video.site, video.quality, replaced.ifEmpty { getString(R.string.tap_to_play) })
            .filter { it.isNotEmpty() }.joinToString(" · ")
        manager.notify(
            id,
            saved().setLargeIcon(video.picture).setContentTitle(video.account).setContentText(text)
                .setContentIntent(PendingIntent.getActivity(this, id, open, PendingIntent.FLAG_IMMUTABLE)).build(),
        )
        val others = manager.activeNotifications.filter { it.notification.group == SAVED && it.id != SUMMARY }.map { it.id }
        val count = (others + id).toSet().size
        manager.notify(
            SUMMARY,
            saved().setContentTitle(resources.getQuantityString(R.plurals.videos_saved, count, count))
                .setGroupSummary(true).setContentIntent(openApp()).build(),
        )
    }

    private fun saved() = NotificationCompat.Builder(this, SAVED)
        .setSmallIcon(R.drawable.ic_stat_done)
        .setGroup(SAVED)
        .setAutoCancel(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_MIN)

    private fun openApp() =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(text: String, look: Look): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, GrabService::class.java).setAction(ACTION_OFF), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(statusIcon(look))
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    override fun onDestroy() {
        popup?.hide()
        popup = null
        setMode(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "mode"
        private const val SAVED = "saved"
        private const val OLD_VIDEOS = "videos"
        private const val SUMMARY = 2
        private const val NOTIFICATION = 1
        private const val ACTION_ON = "app.linkgrab.ON"
        private const val ACTION_OFF = "app.linkgrab.OFF"
        private const val ACTION_DOWNLOAD = "app.linkgrab.DOWNLOAD"
        private const val EXTRA_URL = "url"
        private const val RESULT_VISIBLE_MS = 4000L

        @Volatile
        var modeOn = false
            private set
        var onModeChange: (() -> Unit)? = null

        /** Every video keeps its own notification, also after the app was closed in between. */
        private var nextId = (System.currentTimeMillis() / 1000).toInt()

        fun toggle(context: Context) = send(context, intentFor(context, if (modeOn) ACTION_OFF else ACTION_ON))

        fun download(context: Context, url: String) = send(context, intentFor(context, ACTION_DOWNLOAD, url))

        fun openVideo(uri: Uri): Intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

        fun reason(problem: Problem) = when (problem) {
            Problem.LOGIN -> R.string.err_login
            Problem.ACCOUNT -> R.string.err_account
            Problem.BLOCKED -> R.string.err_blocked
            Problem.NETWORK -> R.string.err_network
            Problem.NO_VIDEO -> R.string.err_no_video
            Problem.UNCLEAR -> R.string.err_unclear
            Problem.SPACE -> R.string.err_space
            Problem.OTHER -> R.string.err_other
        }

        private fun intentFor(context: Context, action: String, url: String? = null) =
            Intent(context, GrabService::class.java).setAction(action).putExtra(EXTRA_URL, url)

        private fun send(context: Context, intent: Intent) = ContextCompat.startForegroundService(context, intent)
    }
}
