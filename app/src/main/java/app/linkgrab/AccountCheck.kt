package app.linkgrab

import android.content.Context
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Asks a site whose account the saved login belongs to. One request, and only when the user wants to know. */
object AccountCheck {
    sealed interface Answer
    data class Connected(val name: String) : Answer
    data object LoggedOut : Answer
    /** The site wants the user to confirm something, such as a security check. */
    data object NeedsAttention : Answer
    data object Unknown : Answer

    private const val DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
    private const val MAX_PAGE = 3_000_000

    fun ask(context: Context, site: Accounts.Site): Answer {
        val cookies = Accounts.header(context, site)
        if (!site.loggedIn(cookies)) return LoggedOut
        return try {
            when (site.name) {
                "TikTok" -> get("https://www.tiktok.com/passport/web/account/info/", cookies).let { readTikTok(it.body) }
                "Instagram" -> get(
                    "https://www.instagram.com/api/v1/accounts/edit/web_form_data/", cookies, "X-IG-App-ID" to "936619743392459",
                ).let { readInstagram(it.goesTo, it.body) }
                else -> get(
                    "https://www.facebook.com/", cookies, "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Site" to "none",
                    "Sec-Fetch-Dest" to "document", "Accept" to "text/html",
                ).let { readFacebook(it.goesTo, it.body) }
            }
        } catch (e: IOException) {
            EventLog.add("${site.name} account check: $e")
            Unknown
        }
    }

    fun readTikTok(body: String): Answer {
        val json = json(body) ?: return Unknown
        val data = json.optJSONObject("data") ?: return Unknown
        val name = data.optString("username").ifEmpty { data.optString("screen_name") }
        return when {
            json.optString("message") == "success" && name.isNotEmpty() -> Connected("@$name")
            data.optString("name") == "session_expired" -> LoggedOut
            else -> Unknown
        }
    }

    fun readInstagram(goesTo: String, body: String): Answer {
        moved(goesTo)?.let { return it }
        val json = json(body) ?: return Unknown
        val name = json.optJSONObject("form_data")?.optString("username").orEmpty()
        return when {
            name.isNotEmpty() -> Connected("@$name")
            "checkpoint" in body || "challenge" in body -> NeedsAttention
            json.optBoolean("require_login") || json.optString("message") == "login_required" -> LoggedOut
            else -> Unknown
        }
    }

    fun readFacebook(goesTo: String, body: String): Answer {
        moved(goesTo)?.let { return it }
        val start = body.indexOf("\"CurrentUserInitialData\",[],")
        if (start < 0) return Unknown
        val user = runCatching {
            JSONTokener(body.substring(start + "\"CurrentUserInitialData\",[],".length)).nextValue() as JSONObject
        }.getOrNull() ?: return Unknown
        val name = user.optString("NAME")
        return when {
            user.optString("USER_ID") == "0" -> LoggedOut
            name.isNotEmpty() -> Connected(name)
            else -> Unknown
        }
    }

    private fun moved(goesTo: String): Answer? = when {
        "checkpoint" in goesTo || "challenge" in goesTo -> NeedsAttention
        "login" in goesTo -> LoggedOut
        else -> null
    }

    /** Sites answer an expired login by deleting its cookie, for example "sessionid=deleted". */
    fun endsLogin(setCookies: List<String>): Boolean = setCookies.any { line ->
        val (name, value) = line.substringBefore(';').let { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }
        name in listOf("sessionid", "c_user", "xs") && value in listOf("", "\"\"", "deleted")
    }

    private fun json(body: String) = runCatching { JSONObject(body) }.getOrNull()

    /**
     * Whether everybody can see a Facebook post. Public posts carry a title for previews. Private and
     * deleted posts do not.
     */
    fun isPublicFacebookPost(url: String): Boolean = try {
        "property=\"og:title\"" in get(
            url, null, "Sec-Fetch-Mode" to "navigate", "Sec-Fetch-Site" to "none", "Sec-Fetch-Dest" to "document", "Accept" to "text/html",
        ).body
    } catch (e: IOException) {
        false
    }

    private class Reply(val goesTo: String, val body: String)

    private fun get(address: String, cookies: String?, vararg headers: Pair<String, String>): Reply {
        var url = address
        repeat(5) {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", DESKTOP)
                connection.setRequestProperty("Accept-Language", "en-US")
                if (cookies != null) connection.setRequestProperty("Cookie", cookies)
                for ((name, value) in headers) connection.setRequestProperty(name, value)
                val code = connection.responseCode
                if (cookies != null && endsLogin(connection.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten())) {
                    return Reply("login", "")
                }
                val target = if (code in 300..399) connection.getHeaderField("Location").orEmpty() else ""
                if (target.isEmpty() || moved(target) != null) {
                    val stream = if (code < 400) connection.inputStream else connection.errorStream
                    return Reply(target, stream?.use { read(it) }.orEmpty())
                }
                val next = URL(URL(url), target)
                // The login must never be sent to another site.
                if (cookies != null && !next.host.endsWith(URL(address).host.removePrefix("www."))) return Reply(target, "")
                url = next.toString()
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects")
    }

    private fun read(stream: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 14)
        while (out.size() < MAX_PAGE) {
            val count = stream.read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        return out.toString("UTF-8")
    }
}
