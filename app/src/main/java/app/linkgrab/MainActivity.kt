package app.linkgrab

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Permissions, on/off, and the lists of downloaded and failed links. */
class MainActivity : Activity() {

    private enum class Tab { DONE, FAILED, LOG }

    private val scope = MainScope()
    @OptIn(ExperimentalCoroutinesApi::class)
    private val pictures = Dispatchers.IO.limitedParallelism(2)
    private var tab = Tab.DONE
    private var shown: List<History.Entry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val list = findViewById<ListView>(R.id.list)
        list.addHeaderView(layoutInflater.inflate(R.layout.main_header, list, false), null, false)
        list.adapter = rows
        list.setOnItemClickListener { _, _, position, _ ->
            shown.getOrNull(position - list.headerViewsCount)?.let(::open)
        }
        click(R.id.tab_done) { choose(Tab.DONE) }
        click(R.id.tab_failed) { choose(Tab.FAILED) }
        click(R.id.tab_log) { choose(Tab.LOG) }
        click(R.id.copy_all) { copy(shown.joinToString("\n") { it.url }) }
        val app = Uri.parse("package:$packageName")
        click(R.id.overlay) { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)) }
        click(R.id.notify) {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        click(R.id.storage) { requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1) }
        click(R.id.battery) { askBattery(app) }
        click(R.id.tile) { addTile() }
        click(R.id.accounts) { startActivity(Intent(this, AccountsActivity::class.java)) }
        click(R.id.mode) { GrabService.toggle(this) }
        click(R.id.update) { update() }
        findViewById<TextView>(R.id.version).text = getString(R.string.version, Updater.installedVersion(this))
        setUpVisibility()
        click(R.id.download) {
            when (val found = Links.find(findViewById<EditText>(R.id.link).text)) {
                is Links.Video -> GrabService.download(this, found.url)
                else -> toast(R.string.st_not_video)
            }
        }
    }

    private fun setUpVisibility() {
        val label = findViewById<TextView>(R.id.visibility_label)
        val bar = findViewById<SeekBar>(R.id.visibility)
        // The bar starts at the lowest allowed value. SeekBar itself can only start at 0 on older phones.
        bar.max = 100 - Prefs.LOWEST_VISIBILITY
        bar.progress = Prefs.visibility(this) - Prefs.LOWEST_VISIBILITY
        label.text = getString(R.string.visibility, Prefs.visibility(this))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, byUser: Boolean) {
                if (!byUser) return
                Prefs.setVisibility(this@MainActivity, value + Prefs.LOWEST_VISIBILITY)
                label.text = getString(R.string.visibility, Prefs.visibility(this@MainActivity))
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private fun update() {
        val button = findViewById<Button>(R.id.update)
        val line = findViewById<TextView>(R.id.version)
        val installed = Updater.installedVersion(this)
        button.isEnabled = false
        line.setText(R.string.update_checking)
        scope.launch {
            try {
                val release = withContext(Dispatchers.IO) { Updater.latest() }
                if (!Updater.isNewer(release.version, installed)) {
                    line.text = getString(R.string.update_none, installed)
                    return@launch
                }
                if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                    line.text = getString(R.string.version, installed)
                    toast(R.string.update_allow)
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                    return@launch
                }
                val file = withContext(Dispatchers.IO) {
                    Updater.download(applicationContext, release) { percent ->
                        line.post { line.text = getString(R.string.update_progress, release.version, percent) }
                    }
                }
                line.post { line.text = getString(R.string.update_installing, release.version) }
                withContext(Dispatchers.IO) { Updater.install(applicationContext, file) }
            } catch (e: IOException) {
                EventLog.add("update: $e")
                line.setText(R.string.update_failed)
            } finally {
                button.isEnabled = true
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        GrabService.onModeChange = ::refresh
        EventLog.onChange = ::refresh
        refresh()
    }

    override fun onPause() {
        GrabService.onModeChange = null
        EventLog.onChange = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) = refresh()

    private fun refresh() {
        val overlay = Settings.canDrawOverlays(this)
        show(R.id.overlay, !overlay)
        show(R.id.notify, Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS))
        show(R.id.storage, Build.VERSION.SDK_INT <= 28 && !has(Manifest.permission.WRITE_EXTERNAL_STORAGE))
        show(R.id.battery, !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
        val mode = findViewById<Button>(R.id.mode)
        mode.isEnabled = overlay
        mode.setText(if (GrabService.modeOn) R.string.mode_off else R.string.mode_on)
        refreshList()
    }

    private fun choose(choice: Tab) {
        tab = choice
        refreshList()
    }

    private fun refreshList() {
        val history = History.of(this)
        val done = history.list(ok = true)
        val failed = history.list(ok = false)
        tabButton(R.id.tab_done, getString(R.string.tab_done, done.size), Tab.DONE)
        tabButton(R.id.tab_failed, getString(R.string.tab_failed, failed.size), Tab.FAILED)
        tabButton(R.id.tab_log, getString(R.string.tab_log), Tab.LOG)
        shown = when (tab) {
            Tab.DONE -> done
            Tab.FAILED -> failed
            Tab.LOG -> emptyList()
        }
        val note = findViewById<TextView>(R.id.note)
        note.text = when (tab) {
            Tab.DONE -> getString(R.string.empty_done)
            Tab.FAILED -> getString(R.string.empty_failed)
            Tab.LOG -> EventLog.text().ifEmpty { getString(R.string.empty_log) }
        }
        note.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        show(R.id.copy_all, tab == Tab.FAILED && shown.size > 1)
        rows.notifyDataSetChanged()
    }

    private fun tabButton(id: Int, text: String, mine: Tab) {
        val button = findViewById<Button>(id)
        button.text = text
        button.isSelected = tab == mine
        button.alpha = if (tab == mine) 1f else 0.55f
        button.paint.isUnderlineText = tab == mine
    }

    private val rows = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, reuse: View?, parent: ViewGroup): View {
            val view = reuse ?: layoutInflater.inflate(R.layout.row, parent, false)
            val entry = shown[position]
            val time = DateUtils.formatDateTime(
                this@MainActivity, entry.time,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL,
            )
            val title = view.findViewById<TextView>(R.id.title)
            val detail = view.findViewById<TextView>(R.id.detail)
            title.maxLines = if (entry.ok) 1 else 2
            if (entry.ok) {
                title.text = listOf(entry.account, entry.quality).filter { it.isNotEmpty() }.joinToString(" · ")
                val account = if (entry.withAccount) getString(R.string.with_account) else ""
                detail.text = listOf(entry.site, time, account).filter { it.isNotEmpty() }.joinToString(" · ")
            } else {
                val problem = Problem.entries.find { it.name == entry.problem } ?: Problem.OTHER
                title.text = "${entry.site} · ${getString(GrabService.reason(problem))}"
                detail.text = "$time\n${entry.url.removePrefix("https://").removePrefix("www.")}"
            }
            val whenFailed = if (entry.ok) View.GONE else View.VISIBLE
            val retry = view.findViewById<View>(R.id.retry)
            retry.visibility = whenFailed
            retry.setOnClickListener { GrabService.download(this@MainActivity, entry.url) }
            val copy = view.findViewById<View>(R.id.copy)
            copy.visibility = whenFailed
            copy.setOnClickListener { copy(entry.url) }
            val thumb = view.findViewById<ImageView>(R.id.thumb)
            thumb.visibility = if (entry.ok) View.VISIBLE else View.GONE
            showThumb(thumb, entry.videoUri)
            return view
        }
    }

    private fun showThumb(view: ImageView, video: String) {
        // Rows are reused while scrolling, so remember which video this row is for now.
        view.tag = video
        val ready = Thumbs.cached(video)
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(ready)
        if (ready != null || video.isEmpty()) return
        scope.launch {
            val picture = withContext(pictures) { Thumbs.load(applicationContext, video) }
            if (view.tag != video) return@launch
            if (picture != null) {
                view.setImageBitmap(picture)
            } else {
                view.scaleType = ImageView.ScaleType.CENTER
                view.setImageResource(R.drawable.ic_gone)
            }
        }
    }

    /** The label tells the floating icon that this was copied here and is not a new link to download. */
    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(Popup.OWN_CLIP, text))
        // Newer Android shows by itself what was copied.
        if (Build.VERSION.SDK_INT < 33) toast(R.string.say_copied)
    }

    /** Plays a downloaded video, or shows a failed link in its own app. */
    private fun open(entry: History.Entry) {
        val intent = when {
            !entry.ok -> Intent(Intent.ACTION_VIEW, Uri.parse(entry.url))
            entry.videoUri.isEmpty() || !exists(Uri.parse(entry.videoUri)) -> return toast(R.string.video_gone)
            else -> GrabService.openVideo(Uri.parse(entry.videoUri))
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.cannot_open)
        }
    }

    private fun exists(video: Uri) =
        runCatching { contentResolver.openFileDescriptor(video, "r")?.close() != null }.getOrDefault(false)

    @SuppressLint("BatteryLife")
    private fun askBattery(app: Uri) =
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app))

    private fun addTile() {
        // Samsung drops an app's button at the very bottom of the panel, and then refuses to add it anywhere else.
        if (Build.MANUFACTURER.equals("samsung", ignoreCase = true)) {
            AlertDialog.Builder(this).setTitle(R.string.tile_steps_title).setMessage(R.string.tile_steps)
                .setPositiveButton(R.string.ok, null).show()
            return
        }
        if (Build.VERSION.SDK_INT < 33) return toast(R.string.add_tile_manual)
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, ModeTile::class.java),
            getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_tile),
            mainExecutor,
        ) { }
    }

    private fun has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    private fun show(id: Int, visible: Boolean) {
        findViewById<View>(id).visibility = if (visible) View.VISIBLE else View.GONE
    }
    private fun click(id: Int, action: () -> Unit) = findViewById<View>(id).setOnClickListener { action() }
    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
