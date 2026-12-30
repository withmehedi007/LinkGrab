package app.linkgrab

/** Why a link could not be downloaded. */
enum class Problem { LOGIN, ACCOUNT, BLOCKED, NETWORK, NO_VIDEO, UNCLEAR, SPACE, OTHER }

/** Reads yt-dlp's error messages. */
object Problems {
    fun errorLine(output: String): String =
        (output.lines().lastOrNull { it.startsWith("ERROR") } ?: output.takeLast(300)).take(300)

    fun classify(output: String, site: String): Problem {
        val text = errorLine(output).lowercase()
        return when {
            "no space left" in text -> Problem.SPACE
            // Instagram says this only when the post itself could be read.
            "there is no video in this post" in text -> Problem.NO_VIDEO
            // Facebook gives the same answer for posts without a video and for posts that need a login. The
            // impersonation error appears at the same point, when an account is used.
            site == "Facebook" && ("no video found" in text || "impersonat" in text) -> Problem.UNCLEAR
            // TikTok photo slideshows only contain music.
            site == "TikTok" && ("requested format is not available" in text || ("unsupported url" in text && "/photo/" in text)) ->
                Problem.NO_VIDEO
            "ip address is blocked" in text || "http error 403" in text || "http error 429" in text -> Problem.BLOCKED
            "login" in text || "logged-in" in text || "log in" in text || "cookies" in text || "private" in text -> Problem.LOGIN
            "timed out" in text || "resolve" in text || "unreachable" in text || "connection" in text ||
                "no address associated" in text -> Problem.NETWORK
            "unsupported url" in text || "no video" in text -> Problem.NO_VIDEO
            else -> Problem.OTHER
        }
    }

    /**
     * Instagram now and then sends an empty answer for a public post. It looks exactly like a post that
     * needs a login, so ask twice before believing it.
     */
    fun worthAskingAgain(message: String): Boolean = "empty media response" in message

    /** An account cannot help when the network or storage is the problem, or when there is no video at all. */
    fun accountCanHelp(problem: Problem): Boolean =
        problem != Problem.NETWORK && problem != Problem.SPACE && problem != Problem.NO_VIDEO

    /** What to report when the first try without an account and the second try with it both failed. */
    fun afterAccount(first: Problem, second: Problem): Problem = when {
        !accountCanHelp(second) -> second
        // An expired login gives all kinds of errors, so name the account as the cause.
        first == Problem.LOGIN -> Problem.ACCOUNT
        first == Problem.UNCLEAR -> Problem.UNCLEAR
        else -> second
    }
}
