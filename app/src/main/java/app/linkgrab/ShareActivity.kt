package app.linkgrab

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** Receives a link from another app's Share menu and closes at once. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        take(intent)
    }

    /** A second link can arrive before the first one has finished closing this screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        when (val found = Links.find(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())) {
            is Links.Video -> GrabService.download(this, found.url)
            Links.NotVideo -> Toast.makeText(this, R.string.st_not_video, Toast.LENGTH_LONG).show()
            Links.Nothing -> Toast.makeText(this, R.string.st_no_link, Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
