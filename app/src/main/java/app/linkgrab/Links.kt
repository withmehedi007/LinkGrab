package app.linkgrab

import java.net.URI
import java.net.URLDecoder

/** Finds TikTok, Instagram and Facebook video links inside copied text. */
object Links {
    sealed interface Found
    data class Video(val url: String) : Found
    data object NotVideo : Found
    data object Nothing : Found

    private val urlPattern = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    fun find(text: CharSequence): Found {
        val ours = urlPattern.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', '!', '?') }
            .filter { site(it) != null }
            .toList()
        val video = ours.firstOrNull { looksLikeVideo(it) }
        return when {
            video != null -> Video(video)
            ours.isNotEmpty() -> NotVideo
            else -> Nothing
        }
    }

    /** Facebook share links and fb.watch hide the real address, which the engine needs. */
    fun needsResolving(url: String): Boolean {
        val uri = parse(url) ?: return false
        return hostIs(uri, "fb.watch") || (uri.path ?: "").startsWith("/share/")
    }

    /** When a site redirects to its login page, the real address is in the "next" parameter. */
    fun unwrapLogin(url: String): String {
        val uri = parse(url) ?: return url
        if (!(uri.path ?: "").contains("login")) return url
        val next = (uri.rawQuery ?: "").split('&').firstOrNull { it.startsWith("next=") } ?: return url
        val real = URLDecoder.decode(next.removePrefix("next="), "UTF-8")
        return if (site(real) != null) real else url
    }

    fun siteName(url: String): String = when (site(url)) {
        "tiktok" -> "TikTok"
        "instagram" -> "Instagram"
        "facebook" -> "Facebook"
        else -> "Video"
    }

    private fun looksLikeVideo(url: String): Boolean {
        val uri = parse(url) ?: return false
        val path = (uri.path ?: "") + "/"
        return when (site(url)) {
            "tiktok" -> uri.host.startsWith("vm.") || uri.host.startsWith("vt.") ||
                path.startsWith("/t/") || "/video/" in path || path.startsWith("/v/")
            "instagram" -> listOf("/reel/", "/reels/", "/p/", "/tv/", "/share/").any { it in path }
            "facebook" -> hostIs(uri, "fb.watch") ||
                listOf("/reel/", "/watch/", "/videos/", "/share/", "/posts/", "/video.php/",
                    "/permalink.php/", "/story.php/").any { it in path }
            else -> false
        }
    }

    private fun site(url: String): String? {
        val uri = parse(url) ?: return null
        return when {
            hostIs(uri, "tiktok.com") -> "tiktok"
            hostIs(uri, "instagram.com") -> "instagram"
            hostIs(uri, "facebook.com") || hostIs(uri, "fb.watch") || hostIs(uri, "fb.com") -> "facebook"
            else -> null
        }
    }

    private fun hostIs(uri: URI, domain: String): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return host == domain || host.endsWith(".$domain")
    }

    private fun parse(url: String): URI? = runCatching { URI(url) }.getOrNull()
}
