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

    @Test fun everySupportedSiteCanHaveAnAccount() {
        for (url in listOf("https://vt.tiktok.com/a/", "https://www.instagram.com/p/a/", "https://fb.watch/a/")) {
            assertTrue(url, Accounts.site(Links.siteName(url)) != null)
        }
    }
}
