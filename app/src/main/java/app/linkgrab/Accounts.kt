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

    /** The saved login as a browser would send it. */
    fun header(context: Context, site: Site): String? =
        file(context, site.name)?.let { header(it.readText(), site.domain, System.currentTimeMillis() / 1000) }

    /** yt-dlp rewrites the file after using it: it marks some lines "#HttpOnly_" and may add other domains. */
    fun header(cookieFile: String, domain: String, now: Long): String = cookieFile.lines()
        .map { it.removePrefix("#HttpOnly_").split('\t') }
        .filter { it.size == 7 && (it[0].removePrefix(".") == domain || it[0].endsWith(".$domain")) }
        .filter { val expires = it[4].toLongOrNull() ?: 0; expires == 0L || expires > now }
        .joinToString("; ") { "${it[5]}=${it[6]}" }

    /** What the Accounts page shows about a saved login. */
    class Status(val state: String, val name: String, val checked: Long)

    const val CONNECTED = "connected"
    const val LOGGED_OUT = "logged_out"
    const val ATTENTION = "attention"
    const val UNKNOWN = "unknown"

    fun status(context: Context, site: Site): Status {
        val prefs = Prefs.of(context)
        return Status(
            prefs.getString("account_state_${site.name}", "").orEmpty(),
            prefs.getString("account_name_${site.name}", "").orEmpty(),
            prefs.getLong("account_checked_${site.name}", 0),
        )
    }

    /** Asks the site and remembers the answer. Blocks. */
    fun check(context: Context, site: Site) {
        val answer = AccountCheck.ask(context, site)
        val edit = Prefs.of(context).edit().putLong("account_checked_${site.name}", System.currentTimeMillis())
        when (answer) {
            is AccountCheck.Connected -> edit.putString("account_state_${site.name}", CONNECTED).putString("account_name_${site.name}", answer.name)
            AccountCheck.LoggedOut -> edit.putString("account_state_${site.name}", LOGGED_OUT)
            AccountCheck.NeedsAttention -> edit.putString("account_state_${site.name}", ATTENTION)
            AccountCheck.Unknown -> edit.putString("account_state_${site.name}", UNKNOWN)
        }
        edit.apply()
        EventLog.add("${site.name} account: ${status(context, site).state}")
    }

    /** Makes the Accounts page ask again, because the login changed. */
    private fun forgetStatus(context: Context, site: Site) = Prefs.of(context).edit()
        .remove("account_state_${site.name}").remove("account_name_${site.name}").remove("account_checked_${site.name}").apply()

    fun save(context: Context, site: Site, cookies: String) {
        val target = path(context, site.name)
        target.parentFile?.mkdirs()
        target.writeText(toCookieFile(site.domain, cookies, System.currentTimeMillis() / 1000 + ONE_YEAR_SECONDS))
    }

    fun markLoggedOut(context: Context, site: Site) = Prefs.of(context).edit()
        .putString("account_state_${site.name}", LOGGED_OUT)
        .putLong("account_checked_${site.name}", System.currentTimeMillis()).apply()

    fun saveNew(context: Context, site: Site, cookies: String) {
        save(context, site, cookies)
        forgetStatus(context, site)
    }

    fun remove(context: Context, site: Site) {
        path(context, site.name).delete()
        forgetStatus(context, site)
    }

    /** Converts a browser's "name=value; name=value" into the file format yt-dlp reads. */
    fun toCookieFile(domain: String, cookies: String, expires: Long): String =
        split(cookies).joinToString("\n", prefix = "# Netscape HTTP Cookie File\n", postfix = "\n") { (name, value) ->
            listOf(".$domain", "TRUE", "/", "TRUE", expires.toString(), name, value).joinToString("\t")
        }

    fun split(cookies: String?): List<Pair<String, String>> =
        cookies.orEmpty().split(';').map { it.trim() }.filter { it.indexOf('=') > 0 }
            .map { it.substringBefore('=') to it.substringAfter('=') }
            .filter { (_, value) -> value.isNotEmpty() }

    private fun path(context: Context, siteName: String) = File(context.noBackupFilesDir, "accounts/$siteName.txt")

    private const val ONE_YEAR_SECONDS = 365L * 24 * 60 * 60
}
