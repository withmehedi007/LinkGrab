package app.linkgrab

import app.linkgrab.AccountCheck.Connected
import app.linkgrab.AccountCheck.LoggedOut
import app.linkgrab.AccountCheck.NeedsAttention
import app.linkgrab.AccountCheck.Unknown
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountCheckTest {
    @Test fun tikTok() {
        assertEquals(LoggedOut, AccountCheck.readTikTok("""{"data":{"description":"session expired, please sign in again","error_code":13,"name":"session_expired"},"message":"error"}"""))
        assertEquals(Connected("@spare.one"), AccountCheck.readTikTok("""{"data":{"username":"spare.one","screen_name":"Spare"},"message":"success"}"""))
        assertEquals(Unknown, AccountCheck.readTikTok("<html>"))
    }

    @Test fun instagram() {
        assertEquals(LoggedOut, AccountCheck.readInstagram("https://www.instagram.com/accounts/login/?next=x", ""))
        assertEquals(NeedsAttention, AccountCheck.readInstagram("https://www.instagram.com/challenge/?next=x", ""))
        assertEquals(NeedsAttention, AccountCheck.readInstagram("", """{"message":"checkpoint_required","status":"fail"}"""))
        assertEquals(Connected("@spare_two"), AccountCheck.readInstagram("", """{"form_data":{"first_name":"S","username":"spare_two"},"status":"ok"}"""))
        assertEquals(Unknown, AccountCheck.readInstagram("", "<html>"))
    }

    @Test fun noticesWhenTheSiteEndsTheLogin() {
        assertEquals(true, AccountCheck.endsLogin(listOf("mid=1; path=/", "sessionid=deleted; expires=Thu, 01-Jan-1970 00:00:01 GMT; path=/")))
        assertEquals(true, AccountCheck.endsLogin(listOf("sessionid=\"\"; Max-Age=0")))
        assertEquals(false, AccountCheck.endsLogin(listOf("sessionid=5%3Aabc; path=/", "csrftoken=deleted")))
        assertEquals(false, AccountCheck.endsLogin(emptyList()))
    }

    @Test fun facebook() {
        fun page(id: String, name: String) = """x["CurrentUserInitialData",[],{"ACCOUNT_ID":"$id","USER_ID":"$id","NAME":"$name","SHORT_NAME":null},270],["other",[],{}]"""
        assertEquals(LoggedOut, AccountCheck.readFacebook("", page("0", "")))
        assertEquals(Connected("নাম Name"), AccountCheck.readFacebook("", page("100", "\\u09a8\\u09be\\u09ae Name")))
        assertEquals(NeedsAttention, AccountCheck.readFacebook("https://www.facebook.com/checkpoint/1/", ""))
        assertEquals(Unknown, AccountCheck.readFacebook("", "<html>"))
    }
}
