package app.linkgrab

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Gets new versions of this app from its GitHub releases. Everything here blocks except [isNewer]. */
object Updater {
    class Release(val version: String, val url: String, val sha256: String)

    private const val LATEST = "https://api.github.com/repos/withmehedi007/LinkGrab/releases/latest"
    private const val APK = "LinkGrab.apk"

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    fun latest(): Release {
        val connection = open(LATEST)
        try {
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            return parse(connection.inputStream.bufferedReader().readText())
        } finally {
            connection.disconnect()
        }
    }

    fun parse(answer: String): Release {
        val json = JSONObject(answer)
        val files = json.getJSONArray("assets")
        val apk = (0 until files.length()).map { files.getJSONObject(it) }.find { it.getString("name") == APK }
            ?: throw IOException("the release has no $APK")
        val digest = apk.optString("digest")
        if (!digest.startsWith("sha256:")) throw IOException("the release has no checksum")
        return Release(json.getString("tag_name").removePrefix("v"), apk.getString("browser_download_url"), digest.removePrefix("sha256:"))
    }

    /** Compares number by number, so 0.10 is newer than 0.9. */
    fun isNewer(candidate: String, installed: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    fun download(context: Context, release: Release, onProgress: (Int) -> Unit): File {
        val file = File(context.cacheDir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(release.url)
        try {
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            val total = connection.contentLength.toLong()
            var done = 0L
            connection.inputStream.use { input ->
                DigestOutputStream(file.outputStream(), digest).use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        done += count
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
            file.delete()
            throw IOException("the downloaded update is damaged")
        }
        return file
    }

    /** Hands the file to Android, which checks that it is signed with the same key and asks the user. */
    fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("update", 0, file.length()).use { output ->
                file.inputStream().use { it.copyTo(output, 1 shl 16) }
                session.fsync(output)
            }
            // Android adds the result to this intent, so it has to be changeable.
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags)
            session.commit(result.intentSender)
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "LinkGrab")
    }
}
