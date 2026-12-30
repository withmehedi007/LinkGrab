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
        /** The site's own id for the video. Empty for entries made before version 0.3. */
        val id: String = "",
        /** Shorter side of the saved picture in pixels, and the size the site said it offered. */
        val side: Int = 0,
        val offered: Int = 0,
        /** Whether the user's account was needed to download it. */
        val withAccount: Boolean = false,
    )

    private var entries: List<Entry> = read()

    @Synchronized
    fun list(ok: Boolean): List<Entry> = entries.filter { it.ok == ok }

    @Synchronized
    fun find(site: String, id: String): Entry? = entries.find { it.ok && it.id.isNotEmpty() && it.id == id && it.site == site }

    /**
     * A new result for a link replaces its earlier failure, so a link that worked leaves the failed list.
     * A new copy of a video replaces the entry of its older copy.
     */
    @Synchronized
    fun add(url: String, results: List<Entry>) {
        val fresh = results.filter { it.ok && it.id.isNotEmpty() }.map { it.site to it.id }.toSet()
        save(results + entries.filterNot { (it.url == url && !it.ok) || (it.ok && (it.site to it.id) in fresh) })
    }

    /** Takes a link off the failed list. */
    fun forgetFailure(url: String) = add(url, emptyList())

    /** Notes what the site offers now, so the same offer is not tried again. */
    @Synchronized
    fun setOffered(entry: Entry, offered: Int) = save(entries.map { if (it == entry) it.copy(offered = offered) else it })

    private fun save(list: List<Entry>) {
        entries = list.take(MAX)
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
        .put("video", entry.videoUri).put("problem", entry.problem)
        .put("id", entry.id).put("side", entry.side).put("offered", entry.offered).put("with_account", entry.withAccount).toString()

    private fun parse(json: JSONObject) = Entry(
        json.getString("url"), json.getBoolean("ok"), json.getLong("time"), json.optString("site"),
        json.optString("account"), json.optString("quality"), json.optString("video"), json.optString("problem"),
        json.optString("id"), json.optInt("side"), json.optInt("offered"),
        json.optBoolean("with_account"),
    )

    companion object {
        private const val MAX = 1000
        private var shared: History? = null

        @Synchronized
        fun of(context: Context): History =
            shared ?: History(File(context.applicationContext.filesDir, "history.txt")).also { shared = it }
    }
}
