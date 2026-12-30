package app.linkgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The messages are copied from real yt-dlp output. */
class ProblemsTest {
    private fun of(site: String, message: String) = Problems.classify("WARNING: something\nERROR: $message", site)

    @Test fun postsWithoutVideo() {
        assertEquals(Problem.NO_VIDEO, of("Instagram", "[Instagram] BsOGulcndj-: There is no video in this post"))
        assertEquals(Problem.NO_VIDEO, of("TikTok", "Unsupported URL: https://www.tiktok.com/@a/photo/7139980461132074283"))
        assertEquals(Problem.NO_VIDEO, of("TikTok", "[TikTok] 1: Requested format is not available. Use --list-formats"))
    }

    @Test fun facebookAnswerIsUnclear() {
        assertEquals(Problem.UNCLEAR, of("Facebook", "[facebook] 1: No video found. Check if this post is accessible in your browser without being logged-in. If it is not, then use --cookies"))
        assertEquals(Problem.UNCLEAR, of("Facebook", "[facebook] 1: This request requires impersonation, but none of these targets are available"))
    }

    @Test fun realProblems() {
        assertEquals(Problem.LOGIN, of("Instagram", "[Instagram] B: Instagram sent an empty media response. Check if this post is accessible in your browser without being logged-in. If it is not, then use --cookies"))
        assertEquals(Problem.BLOCKED, of("TikTok", "[TikTok] 7: Your IP address is blocked from accessing this post"))
        assertEquals(Problem.NETWORK, of("TikTok", "Unable to download webpage: Failed to resolve 'www.tiktok.com'"))
        assertEquals("a link that ends at a login page", Problem.LOGIN, of("Facebook", "Unsupported URL: https://www.facebook.com/login/?next=x"))
        assertEquals(Problem.OTHER, of("Instagram", "Something new"))
    }

    @Test fun asksAgainOnlyAfterAnEmptyAnswer() {
        assertTrue(Problems.worthAskingAgain("ERROR: [Instagram] B: Instagram sent an empty media response. Check if"))
        assertFalse(Problems.worthAskingAgain("ERROR: [Instagram] B: There is no video in this post"))
        assertFalse(Problems.worthAskingAgain("ERROR: [TikTok] 7: Your IP address is blocked"))
    }

    @Test fun accountIsUsedOnlyWhenItCanHelp() {
        for (p in listOf(Problem.NETWORK, Problem.SPACE, Problem.NO_VIDEO)) assertFalse(Problems.accountCanHelp(p))
        for (p in listOf(Problem.LOGIN, Problem.BLOCKED, Problem.UNCLEAR, Problem.OTHER)) assertTrue(Problems.accountCanHelp(p))
    }

    @Test fun reportsTheRightCauseAfterTheAccountFailed() {
        assertEquals(Problem.ACCOUNT, Problems.afterAccount(Problem.LOGIN, Problem.OTHER))
        assertEquals(Problem.UNCLEAR, Problems.afterAccount(Problem.UNCLEAR, Problem.OTHER))
        assertEquals(Problem.NO_VIDEO, Problems.afterAccount(Problem.LOGIN, Problem.NO_VIDEO))
        assertEquals(Problem.NETWORK, Problems.afterAccount(Problem.LOGIN, Problem.NETWORK))
        assertEquals(Problem.OTHER, Problems.afterAccount(Problem.BLOCKED, Problem.OTHER))
    }
}
