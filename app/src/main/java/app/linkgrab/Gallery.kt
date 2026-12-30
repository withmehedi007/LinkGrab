package app.linkgrab

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Puts a finished video in Movies/LinkGrab, where gallery apps find it. */
object Gallery {
    private const val FOLDER = "LinkGrab"

    /** Returns the saved video's address for opening it, or null when the phone did not give one. */
    fun save(context: Context, file: File, name: String): Uri? {
        val type = when (file.extension) {
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            else -> "video/mp4"
        }
        return if (Build.VERSION.SDK_INT >= 29) saveNew(context, file, name, type) else saveOld(context, file, name, type)
    }

    /** False when the user deleted the video or moved it to the bin. */
    fun exists(context: Context, video: String): Boolean = video.isNotEmpty() && runCatching {
        context.contentResolver.query(Uri.parse(video), arrayOf(MediaStore.Video.Media._ID), null, null, null)
            ?.use { it.moveToFirst() }
    }.getOrNull() == true

    /** Android only lets the app delete videos that it saved itself. */
    fun delete(context: Context, video: String): Boolean =
        runCatching { context.contentResolver.delete(Uri.parse(video), null, null) > 0 }.getOrDefault(false)

    /** The very first version put the video's id in the file name. */
    fun hasFileNamed(context: Context, id: String): Boolean = runCatching {
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID),
            "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("%$id%"), null,
        )?.use { it.moveToFirst() }
    }.getOrNull() == true

    private fun saveNew(context: Context, file: File, name: String, type: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.${file.extension}")
            put(MediaStore.Video.Media.MIME_TYPE, type)
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("gallery refused the file")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("gallery file did not open")).use { out ->
                file.inputStream().use { it.copyTo(out, 1 shl 16) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    private fun saveOld(context: Context, file: File, name: String, type: String): Uri? {
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot create $folder")
        val target = generateSequence(0) { it + 1 }
            .map { File(folder, name + (if (it == 0) "" else " ($it)") + "." + file.extension) }
            .first { !it.exists() }
        file.copyTo(target)
        var uri: Uri? = null
        val scanned = CountDownLatch(1)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(type)) { _, found ->
            uri = found
            scanned.countDown()
        }
        scanned.await(5, TimeUnit.SECONDS)
        return uri
    }
}
