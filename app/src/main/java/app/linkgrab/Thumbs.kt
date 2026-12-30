package app.linkgrab

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size

/** Small pictures of saved videos, taken from the videos on the phone. */
object Thumbs {
    private const val SIZE = 168
    private val ready = LruCache<String, Bitmap>(80)

    fun cached(video: String): Bitmap? = ready.get(video)

    /** Returns null when the video is no longer on the phone. Blocks. */
    fun load(context: Context, video: String): Bitmap? {
        cached(video)?.let { return it }
        if (!Gallery.exists(context, video)) return null
        val picture = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                context.contentResolver.loadThumbnail(Uri.parse(video), Size(SIZE, SIZE), null)
            } else {
                firstFrame(context, video)
            }
        }.getOrNull() ?: return null
        ready.put(video, picture)
        return picture
    }

    private fun firstFrame(context: Context, video: String): Bitmap? {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, Uri.parse(video))
            val frame = reader.frameAtTime ?: return null
            val scale = SIZE.toFloat() / minOf(frame.width, frame.height)
            return Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true)
        } finally {
            reader.release()
        }
    }
}
