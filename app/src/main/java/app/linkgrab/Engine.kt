package app.linkgrab

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Date
import kotlin.math.abs

/** Runs yt-dlp on the phone. Every function here blocks, so call it from a background thread. */
object Engine {
    enum class Problem { LOGIN, ACCOUNT, BLOCKED, NETWORK, NO_VIDEO, SPACE, OTHER }
    class Failure(val problem: Problem, detail: String) : Exception(detail)

    sealed interface Result
    data class Saved(val videos: List<Video>) : Result
    data class AlreadyHave(val quality: String) : Result

    /** A finished download, as shown in its notification. */
    class Video(
        val site: String, val account: String, val quality: String, val uri: Uri?, val picture: Bitmap?,
        val id: String, val side: Int, val offered: Int,
        /** Quality of the older copy that was deleted, or empty. */
        val replaced: String,
    )

    private const val FACTS = "%(.{id,extractor,uploader,channel,width,height,duration})j"

    private const val UPDATE_EVERY_MS = 24 * 60 * 60 * 1000L
    private const val BROWSER =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"

    private var ready = false

    fun prepare(context: Context, onUpdating: () -> Unit) {
        if (!ready) {
            YoutubeDL.init(context)
            FFmpeg.init(context)
            ready = true
        }
        val prefs = context.getSharedPreferences("engine", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("checked", 0) < UPDATE_EVERY_MS) return
        onUpdating()
        try {
            val version = update(context, prefs.getString("version", null))
            prefs.edit().putLong("checked", now).putString("version", version).apply()
            EventLog.add("yt-dlp $version")
        } catch (e: Exception) {
            // The version already on the phone still works, so a failed update must not stop a download.
            EventLog.add("yt-dlp update failed: ${e.toString().take(160)}")
        }
    }

    /**
     * Replaces yt-dlp with the newest release and returns its version. The library has its own updater,
     * but it can wait forever on a bad connection and deletes the old copy before the new one is in place.
     */
    private fun update(context: Context, installed: String?): String {
        val releases = "https://github.com/yt-dlp/yt-dlp/releases"
        val latest = open("$releases/latest", follow = false).let {
            try { it.getHeaderField("Location") } finally { it.disconnect() }
        }?.substringAfterLast('/')?.takeIf { it.startsWith("20") } ?: throw IOException("no release found")
        if (latest == installed) return latest

        val expected = open("$releases/download/$latest/SHA2-256SUMS").inputStream.bufferedReader().useLines { lines ->
            lines.first { it.endsWith(" yt-dlp") }.substringBefore(' ')
        }
        val folder = File(context.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}")
        val fresh = File(folder, "new")
        val digest = MessageDigest.getInstance("SHA-256")
        open("$releases/download/$latest/yt-dlp").inputStream.use { input ->
            DigestOutputStream(fresh.outputStream(), digest).use { input.copyTo(it) }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected || !fresh.renameTo(File(folder, YoutubeDL.ytdlpBin))) {
            fresh.delete()
            throw IOException("downloaded yt-dlp is damaged")
        }
        return latest
    }

    private fun open(url: String, follow: Boolean = true) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = follow
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", BROWSER)
        }

    /** Tries without a login first. The user's account is used only when that fails. */
    fun download(context: Context, link: String, onProgress: (Int) -> Unit, onSaving: () -> Unit): Result {
        val url = if (Links.needsResolving(link)) resolve(link) else link
        try {
            return fetch(context, url, null, onProgress, onSaving)
        } catch (e: Failure) {
            val login = Accounts.file(context, Links.siteName(url))
            if (login == null || e.problem == Problem.NETWORK || e.problem == Problem.SPACE) throw e
            EventLog.add("failed (${e.problem}), trying again with the account")
            try {
                return fetch(context, url, login, onProgress, onSaving)
            } catch (again: Failure) {
                // A login that expired or lacks access gives all kinds of errors, so name the account as the cause.
                val unrelated = again.problem == Problem.NETWORK || again.problem == Problem.SPACE
                throw if (unrelated || e.problem != Problem.LOGIN) again else Failure(Problem.ACCOUNT, again.message.orEmpty())
            }
        }
    }

    /** New videos download at once. For a known one, first look whether downloading it again is any use. */
    private fun fetch(context: Context, url: String, login: File?, onProgress: (Int) -> Unit, onSaving: () -> Unit): Result {
        val sameLink = History.of(context).list(ok = true).any { it.url == url && it.id.isNotEmpty() }
        if (!sameLink) attempt(context, url, login, skipKnown = true, onProgress, onSaving)?.let { return it }
        val offers = lookUp(context, url, login)
        val useful = offers.filter { isUseful(context, it) }
        EventLog.add("known video, offered ${offers.map { it.side }}, download again: ${useful.isNotEmpty()}")
        if (useful.isEmpty()) {
            return AlreadyHave(offers.firstNotNullOfOrNull { History.of(context).find(it.site, it.id)?.quality }.orEmpty())
        }
        return attempt(context, url, login, skipKnown = false, onProgress, onSaving) ?: AlreadyHave("")
    }

    /** What the site says about a video, before or after downloading it. */
    private class Facts(json: JSONObject) {
        val id: String = json.optString("id")
        val site = Names.site(json.optString("extractor"))
        val account = Names.account(site, json.optText("uploader"), json.optText("channel"))
        val side = minOf(json.optInt("width"), json.optInt("height"))
        val seconds = json.optDouble("duration", 0.0)

        private fun JSONObject.optText(key: String): String? = if (isNull(key)) null else optString(key)
    }

    private fun isUseful(context: Context, offer: Facts): Boolean {
        val had = History.of(context).find(offer.site, offer.id)
        if (had != null) {
            return !Gallery.exists(context, had.videoUri) || Copies.offersBetter(maxOf(had.side, had.offered), offer.side)
        }
        return !Gallery.hasFileNamed(context, offer.id) && !savedByEarlierVersion(context, offer)
    }

    /** Version 0.2 kept no video ids, so its videos are recognised by account and length. */
    private fun savedByEarlierVersion(context: Context, offer: Facts): Boolean =
        History.of(context).list(ok = true).any {
            it.id.isEmpty() && it.site == offer.site && it.account == offer.account &&
                Gallery.exists(context, it.videoUri) && abs(secondsOf(context, it.videoUri) - offer.seconds) <= 1.0
        }

    private fun secondsOf(context: Context, video: String): Double {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(context, Uri.parse(video))
            (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDouble() ?: -1000.0) / 1000
        } catch (e: Exception) {
            -1.0
        } finally {
            reader.release()
        }
    }

    private fun request(context: Context, url: String, login: File?): YoutubeDLRequest {
        val request = YoutubeDLRequest(url)
            .addOption("-f", "bv*+ba/b")
            .addOption("-S", sortOrder)
            .addOption("--socket-timeout", "20")
            .addOption("--retries", "5")
        if (login != null) request.addOption("--cookies", login.absolutePath)
        return request
    }

    private fun run(request: YoutubeDLRequest, onProgress: (Int) -> Unit = {}): String = try {
        YoutubeDL.execute(request, null, false) { percent, _, _ ->
            if (percent >= 0) onProgress(percent.toInt().coerceIn(0, 100))
        }.out
    } catch (e: YoutubeDLException) {
        throw Failure(classify(e.message.orEmpty()), errorLine(e.message.orEmpty()))
    }

    private fun lookUp(context: Context, url: String, login: File?): List<Facts> =
        readFacts(run(request(context, url, login).addOption("--print", FACTS)).lines())

    /** One line of JSON per video. */
    private fun readFacts(lines: List<String>): List<Facts> =
        lines.mapNotNull { line -> runCatching { Facts(JSONObject(line)) }.getOrNull() }

    /** Returns null when [skipKnown] is set and everything behind the link was downloaded before. */
    private fun attempt(
        context: Context, url: String, login: File?, skipKnown: Boolean, onProgress: (Int) -> Unit, onSaving: () -> Unit,
    ): Result? {
        val folder = File(context.getExternalFilesDir(null) ?: context.filesDir, "working")
        folder.deleteRecursively()
        folder.mkdirs()
        val details = File(folder, "details.txt")
        try {
            val request = request(context, url, login)
                .addOption("--merge-output-format", "mp4")
                .addOption("-o", folder.absolutePath + "/%(id)s.%(ext)s")
                .addOption("--no-mtime")
                .addOption("--concurrent-fragments", "4")
                .addCommands(listOf("--print-to-file", "after_move:$FACTS", details.absolutePath))
            if (skipKnown) {
                request.addOption("--download-archive", File(context.filesDir, "downloaded.txt").absolutePath)
            }
            val started = System.currentTimeMillis()
            run(request, onProgress)
            val files = folder.listFiles { f -> f.extension in videoTypes }.orEmpty()
            if (files.isEmpty()) return null
            onSaving()
            val facts = readFacts(if (details.exists()) details.readLines() else emptyList())
            var kept = ""
            val videos = files.mapNotNull { file ->
                val about = facts.find { it.id == file.nameWithoutExtension }
                val site = about?.site ?: Links.siteName(url)
                val account = about?.account ?: site
                val offered = about?.side ?: 0
                val picture = describe(file)
                val old = about?.let { History.of(context).find(it.site, it.id) }?.takeIf { Gallery.exists(context, it.videoUri) }
                if (old != null && !Copies.replaces(old.side, picture.side)) {
                    EventLog.add("kept the ${old.quality} copy, the new one is ${picture.side}p")
                    History.of(context).setOffered(old, offered)
                    kept = old.quality
                    return@mapNotNull null
                }
                val uri = Gallery.save(context, file, Names.file(account, Date()))
                // Only now is the better copy safe, so only now may the old one go.
                val replaced = old != null && uri != null && Gallery.delete(context, old.videoUri)
                val seconds = (System.currentTimeMillis() - started) / 1000
                val note = if (replaced) "  replaced ${old?.quality}" else ""
                EventLog.add("saved $site · $account  ${picture.size}  ${file.length() / 1024} KB  ${seconds}s$note")
                Video(
                    site, account, picture.quality, uri, picture.thumbnail,
                    about?.id.orEmpty(), picture.side, offered, if (replaced) old?.quality.orEmpty() else "",
                )
            }
            return if (videos.isEmpty()) AlreadyHave(kept) else Saved(videos)
        } finally {
            folder.deleteRecursively()
        }
    }

    /** Biggest picture first, then frame rate. AV1 loses ties on phones that cannot decode it in hardware. */
    private val sortOrder: String by lazy {
        if (hasHardwareDecoder("video/av01")) "res,fps" else "res,fps,vcodec:vp9.2"
    }

    private fun hasHardwareDecoder(type: String): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            !codec.isEncoder && codec.supportedTypes.any { it.equals(type, ignoreCase = true) } &&
                if (Build.VERSION.SDK_INT >= 29) codec.isHardwareAccelerated
                else !codec.name.startsWith("OMX.google.") && !codec.name.startsWith("c2.android.")
        }

    private class Picture(val side: Int, val size: String, val thumbnail: Bitmap?) {
        val quality get() = if (side > 0) "${side}p" else ""
    }

    private fun describe(file: File): Picture {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            val w = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            val h = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            val sound = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val frame = runCatching { reader.frameAtTime }.getOrNull()
            Picture(minOf(w, h), "${w}x$h sound=$sound", frame?.let(::squarePicture))
        } catch (e: Exception) {
            Picture(0, "unreadable", null)
        } finally {
            reader.release()
        }
    }

    /** Notifications show a small square, so send only that instead of a full-size frame. */
    private fun squarePicture(frame: Bitmap): Bitmap {
        val side = minOf(frame.width, frame.height)
        val square = Bitmap.createBitmap(frame, (frame.width - side) / 2, (frame.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(square, 256, 256, true)
    }

    private fun resolve(link: String): String {
        var current = link
        try {
            repeat(6) {
                val connection = open(current, follow = false)
                val next = try {
                    if (connection.responseCode in 300..399) connection.getHeaderField("Location") else null
                } finally {
                    connection.disconnect()
                }
                if (next == null) return Links.unwrapLogin(current)
                current = Links.unwrapLogin(URL(URL(current), next).toString())
                if (!Links.needsResolving(current)) return current
            }
        } catch (e: IOException) {
            throw Failure(Problem.NETWORK, e.toString())
        }
        return current
    }

    private fun errorLine(stderr: String) =
        (stderr.lines().lastOrNull { it.startsWith("ERROR") } ?: stderr.takeLast(300)).take(300)

    private fun classify(stderr: String): Problem {
        val text = errorLine(stderr).lowercase()
        return when {
            "no space left" in text -> Problem.SPACE
            "ip address is blocked" in text || "http error 403" in text || "http error 429" in text -> Problem.BLOCKED
            "login" in text || "logged-in" in text || "log in" in text || "cookies" in text || "private" in text -> Problem.LOGIN
            "timed out" in text || "resolve" in text || "unreachable" in text || "connection" in text ||
                "no address associated" in text -> Problem.NETWORK
            "unsupported url" in text || "no video" in text -> Problem.NO_VIDEO
            else -> Problem.OTHER
        }
    }

    private val videoTypes = setOf("mp4", "mkv", "webm", "mov")
}
