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

/** Runs yt-dlp on the phone. Every function here blocks, so call it from a background thread. */
object Engine {
    enum class Problem { LOGIN, ACCOUNT, BLOCKED, NETWORK, NO_VIDEO, SPACE, OTHER }
    class Failure(val problem: Problem, detail: String) : Exception(detail)

    sealed interface Result
    data class Saved(val videos: List<Video>) : Result
    data object AlreadyHave : Result

    /** A finished download, as shown in its notification. */
    class Video(val site: String, val account: String, val quality: String, val uri: Uri?, val picture: Bitmap?)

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
    fun download(context: Context, link: String, force: Boolean, onProgress: (Int) -> Unit, onSaving: () -> Unit): Result {
        val url = if (Links.needsResolving(link)) resolve(link) else link
        try {
            return attempt(context, url, null, force, onProgress, onSaving)
        } catch (e: Failure) {
            val login = Accounts.file(context, Links.siteName(url))
            if (login == null || e.problem == Problem.NETWORK || e.problem == Problem.SPACE) throw e
            EventLog.add("failed (${e.problem}), trying again with the account")
            try {
                return attempt(context, url, login, force, onProgress, onSaving)
            } catch (again: Failure) {
                // A login that expired or lacks access gives all kinds of errors, so name the account as the cause.
                val unrelated = again.problem == Problem.NETWORK || again.problem == Problem.SPACE
                throw if (unrelated || e.problem != Problem.LOGIN) again else Failure(Problem.ACCOUNT, again.message.orEmpty())
            }
        }
    }

    private fun attempt(
        context: Context, url: String, login: File?, force: Boolean, onProgress: (Int) -> Unit, onSaving: () -> Unit,
    ): Result {
        val folder = File(context.getExternalFilesDir(null) ?: context.filesDir, "working")
        folder.deleteRecursively()
        folder.mkdirs()
        val details = File(folder, "details.txt")
        try {
            val request = YoutubeDLRequest(url)
                .addOption("-f", "bv*+ba/b")
                .addOption("-S", sortOrder)
                .addOption("--merge-output-format", "mp4")
                .addOption("-o", folder.absolutePath + "/%(id)s.%(ext)s")
                .addOption("--no-mtime")
                .addOption("--socket-timeout", "20")
                .addOption("--retries", "5")
                .addOption("--concurrent-fragments", "4")
            if (!force) {
                request.addOption("--download-archive", File(context.filesDir, "downloaded.txt").absolutePath)
            }
            request.addCommands(
                listOf("--print-to-file", "after_move:%(.{id,extractor,uploader,channel})j", details.absolutePath),
            )
            if (login != null) request.addOption("--cookies", login.absolutePath)
            val started = System.currentTimeMillis()
            try {
                YoutubeDL.execute(request, null, false) { percent, _, _ ->
                    if (percent >= 0) onProgress(percent.toInt().coerceIn(0, 100))
                }
            } catch (e: YoutubeDLException) {
                throw Failure(classify(e.message.orEmpty()), errorLine(e.message.orEmpty()))
            }
            val files = folder.listFiles { f -> f.extension in videoTypes }.orEmpty()
            if (files.isEmpty()) return AlreadyHave
            onSaving()
            val facts = readFacts(details)
            val videos = files.map { file ->
                val about = facts[file.nameWithoutExtension]
                val site = Names.site(about?.optText("extractor") ?: "Video")
                val account = Names.account(site, about?.optText("uploader"), about?.optText("channel"))
                val look = describe(file)
                val uri = Gallery.save(context, file, Names.file(account, Date()))
                val seconds = (System.currentTimeMillis() - started) / 1000
                EventLog.add("saved $site · $account  ${look.size}  ${file.length() / 1024} KB  ${seconds}s")
                Video(site, account, look.quality, uri, look.picture)
            }
            return Saved(videos)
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

    private class Look(val quality: String, val size: String, val picture: Bitmap?)

    private fun describe(file: File): Look {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            val w = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            val h = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            val sound = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val frame = runCatching { reader.frameAtTime }.getOrNull()
            Look("${minOf(w, h)}p", "${w}x$h sound=$sound", frame?.let(::squarePicture))
        } catch (e: Exception) {
            Look("", "unreadable", null)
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

    /** One line of JSON per finished video, keyed by the video's id, which is also its working file name. */
    private fun readFacts(file: File): Map<String, JSONObject> =
        if (!file.exists()) emptyMap()
        else file.readLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.associateBy { it.optString("id") }

    private fun JSONObject.optText(key: String): String? = if (isNull(key)) null else optString(key)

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
