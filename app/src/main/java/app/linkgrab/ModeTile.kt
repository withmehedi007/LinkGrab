package app.linkgrab

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** The on/off button in the notification panel. */
class ModeTile : TileService() {

    override fun onStartListening() {
        visible = this
        paint(GrabService.modeOn)
    }

    override fun onStopListening() {
        if (visible === this) visible = null
    }

    override fun onClick() {
        if (!Settings.canDrawOverlays(this)) return openApp()
        // Change the colour at once. The service confirms it a moment later through refresh().
        paint(!GrabService.modeOn)
        GrabService.toggle(this)
    }

    private fun paint(on: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        /** The button while the panel is open. Android asks for its state only when the panel opens. */
        @SuppressLint("StaticFieldLeak")
        private var visible: ModeTile? = null

        fun refresh() {
            visible?.paint(GrabService.modeOn)
        }
    }
}
