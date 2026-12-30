package app.linkgrab

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Remembers which links were downloaded and which failed, newest first. */
class History(private val file: File) {

    data class Entry(
        val url: String,
        val ok: Boolean,
        val time: Long,
        val site: String,
        val account: String = "",
        val quality: String = "",
        val videoUri: String = "",
        val problem: String = "",
    )

    private var entries: List<Entry> = read()

    @Synchronized
    fun list(ok: Boolean): List<Entry> = entries.filter { it.ok == ok }

    /** A new result for a link replaces its earlier failure, so a link that worked leaves the failed list. */
    @Synchronized
    fun add(url: String, results: List<Entry>) {
        entries = (results + entries.filterNot { it.url == url && !it.ok }).take(MAX)
        val fresh = File(file.path + ".new")
        fresh.writeText(entries.joinToString("\n") { write(it) })
        if (!fresh.renameTo(file)) throw java.io.IOException("could not save the history")
    }

    private fun read(): List<Entry> =
        if (!file.exists()) emptyList()
        else file.readLines().mapNotNull { line -> runCatching { parse(JSONObject(line)) }.getOrNull() }

    private fun write(entry: Entry) = JSONObject()
        .put("url", entry.url).put("ok", entry.ok).put("time", entry.time).put("site", entry.site)
        .put("account", entry.account).put("quality", entry.quality)
        .put("video", entry.videoUri).put("problem", entry.problem).toString()

    private fun parse(json: JSONObject) = Entry(
        json.getString("url"), json.getBoolean("ok"), json.getLong("time"), json.optString("site"),
        json.optString("account"), json.optString("quality"), json.optString("video"), json.optString("problem"),
    )

    companion object {
        private const val MAX = 1000
        private var shared: History? = null

        @Synchronized
        fun of(context: Context): History =
            shared ?: History(File(context.applicationContext.filesDir, "history.txt")).also { shared = it }
    }
}
