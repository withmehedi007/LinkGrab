package app.linkgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountsTest {
    @Test fun knowsWhenLoginIsFinished() {
        val instagram = Accounts.site("Instagram")!!
        assertFalse(instagram.loggedIn(null))
        assertFalse(instagram.loggedIn("csrftoken=abc; mid=1"))
        assertFalse(instagram.loggedIn("sessionid=; ds_user_id=5"))
        assertTrue(instagram.loggedIn("csrftoken=abc; sessionid=5%3Ax; ds_user_id=5"))
        assertFalse(Accounts.site("Facebook")!!.loggedIn("c_user=1"))
        assertTrue(Accounts.site("Facebook")!!.loggedIn("c_user=1; xs=2"))
    }

    @Test fun writesTheFormatYtDlpReads() = assertEquals(
        "# Netscape HTTP Cookie File\n" +
            ".tiktok.com\tTRUE\t/\tTRUE\t99\tsessionid\ta=b==\n" +
            ".tiktok.com\tTRUE\t/\tTRUE\t99\tlang\ten\n",
        Accounts.toCookieFile("tiktok.com", "sessionid=a=b==; lang=en; broken; empty=", 99),
    )

    @Test fun readsTheFileBackAlsoAfterYtDlpRewroteIt() {
        val file = "# Netscape HTTP Cookie File\n\n" +
            "#HttpOnly_.instagram.com\tTRUE\t/\tTRUE\t2000\tsessionid\ta=b\n" +
            ".instagram.com\tTRUE\t/\tTRUE\t0\tds_user_id\t5\n" +
            "www.instagram.com\tFALSE\t/\tTRUE\t2000\tmid\tm\n" +
            ".instagram.com\tTRUE\t/\tTRUE\t900\told\tx\n" +
            ".evilinstagram.com\tTRUE\t/\tTRUE\t2000\tbad\tx\n" +
            ".facebook.com\tTRUE\t/\tTRUE\t2000\tother\tx\n"
        assertEquals("sessionid=a=b; ds_user_id=5; mid=m", Accounts.header(file, "instagram.com", now = 1000))
    }

    @Test fun savedLoginSurvivesTheRoundTrip() {
        val file = Accounts.toCookieFile("tiktok.com", "sessionid=a=b==; lang=en", 2000)
        assertEquals("sessionid=a=b==; lang=en", Accounts.header(file, "tiktok.com", now = 1000))
    }

    @Test fun everySupportedSiteCanHaveAnAccount() {
        for (url in listOf("https://vt.tiktok.com/a/", "https://www.instagram.com/p/a/", "https://fb.watch/a/")) {
            assertTrue(url, Accounts.site(Links.siteName(url)) != null)
        }
    }
}
