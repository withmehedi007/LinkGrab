package app.linkgrab

import android.content.Context
import java.io.File

/**
 * Optional logins, used only for videos that a site refuses to give without one.
 * The password is typed on the site's own page and never kept. Only the login cookies are saved, in the
 * app's private storage.
 */
object Accounts {
    class Site(
        val name: String,
        val domain: String,
        val loginUrl: String,
        /** Cookies that exist only after a finished login. */
        private val proof: List<String>,
    ) {
        val home get() = "https://www.$domain/"
        fun loggedIn(cookies: String?): Boolean = names(cookies).containsAll(proof)
        private fun names(cookies: String?) = split(cookies).map { it.first }.toSet()
    }

    val sites = listOf(
        Site("TikTok", "tiktok.com", "https://www.tiktok.com/login/phone-or-email/email", listOf("sessionid")),
        Site("Instagram", "instagram.com", "https://www.instagram.com/accounts/login/", listOf("sessionid", "ds_user_id")),
        Site("Facebook", "facebook.com", "https://m.facebook.com/login/", listOf("c_user", "xs")),
    )

    fun site(name: String?): Site? = sites.find { it.name == name }

    /** The saved login for a site, or null when no account was added. */
    fun file(context: Context, siteName: String): File? = path(context, siteName).takeIf { it.exists() }

    fun save(context: Context, site: Site, cookies: String) {
        val target = path(context, site.name)
        target.parentFile?.mkdirs()
        target.writeText(toCookieFile(site.domain, cookies, System.currentTimeMillis() / 1000 + ONE_YEAR_SECONDS))
    }

    fun remove(context: Context, site: Site) = path(context, site.name).delete()

    /** Converts a browser's "name=value; name=value" into the file format yt-dlp reads. */
    fun toCookieFile(domain: String, cookies: String, expires: Long): String =
        split(cookies).joinToString("\n", prefix = "# Netscape HTTP Cookie File\n", postfix = "\n") { (name, value) ->
            listOf(".$domain", "TRUE", "/", "TRUE", expires.toString(), name, value).joinToString("\t")
        }

    private fun split(cookies: String?): List<Pair<String, String>> =
        cookies.orEmpty().split(';').map { it.trim() }.filter { it.indexOf('=') > 0 }
            .map { it.substringBefore('=') to it.substringAfter('=') }
            .filter { (_, value) -> value.isNotEmpty() }

    private fun path(context: Context, siteName: String) = File(context.noBackupFilesDir, "accounts/$siteName.txt")

    private const val ONE_YEAR_SECONDS = 365L * 24 * 60 * 60
}
