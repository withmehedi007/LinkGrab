package app.linkgrab

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Decides what a downloaded video is called. */
object Names {
    /** Android allows 255 bytes in a file name. This leaves room for the date, the ending and "(1)". */
    private const val MAX_BYTES = 180

    fun site(extractor: String): String = when {
        extractor.startsWith("tiktok", ignoreCase = true) -> "TikTok"
        extractor.startsWith("instagram", ignoreCase = true) -> "Instagram"
        extractor.startsWith("facebook", ignoreCase = true) -> "Facebook"
        else -> extractor
    }

    /**
     * The account's display name, such as "Stove On". On TikTok yt-dlp puts it in "channel" and the
     * username in "uploader". On Instagram it is the other way round, and Facebook only has "uploader".
     */
    fun account(site: String, uploader: String?, channel: String?): String {
        val order = if (site == "TikTok") listOf(channel, uploader) else listOf(uploader, channel)
        return order.firstNotNullOfOrNull { name -> clean(name.orEmpty()).ifEmpty { null } } ?: site
    }

    /** For example "Stove On 30 Dec 11-42". File names cannot contain ":", so the time uses "-". */
    fun file(account: String, time: Date): String =
        "$account ${SimpleDateFormat("d MMM HH-mm", Locale.US).format(time)}"

    /** Drops characters that files cannot have and shortens without cutting a letter in half. */
    private fun clean(name: String): String {
        val safe = name.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim(' ', '.')
        val result = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < safe.length) {
            val letter = String(Character.toChars(safe.codePointAt(i)))
            bytes += letter.toByteArray().size
            if (bytes > MAX_BYTES) break
            result.append(letter)
            i += letter.length
        }
        return result.trim().toString()
    }
}
