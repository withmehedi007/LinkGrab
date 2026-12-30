package app.linkgrab

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HistoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "history.txt") }

    private fun ok(url: String, account: String = "a") = History.Entry(url, true, 1, "TikTok", account, "720p", "content://1")
    private fun bad(url: String) = History.Entry(url, false, 2, "Facebook", problem = "LOGIN")

    @Test fun keepsSuccessAndFailureApartAfterRestart() {
        History(file).apply {
            add("u1", listOf(ok("u1", "নিরাশার প্রহর")))
            add("u2", listOf(bad("u2")))
        }
        val again = History(file)
        assertEquals(listOf(ok("u1", "নিরাশার প্রহর")), again.list(ok = true))
        assertEquals(listOf(bad("u2")), again.list(ok = false))
    }

    @Test fun successRemovesEarlierFailure() {
        val history = History(file)
        history.add("u", listOf(bad("u")))
        history.add("u", listOf(bad("u")))
        assertEquals(1, history.list(ok = false).size)
        history.add("u", listOf(ok("u")))
        assertEquals(0, history.list(ok = false).size)
        assertEquals(1, history.list(ok = true).size)
    }

    @Test fun oneEntryPerVideoEvenWithDifferentLinks() {
        val history = History(file)
        history.add("link1", listOf(ok("link1").copy(id = "7", side = 720, offered = 720)))
        history.add("link2", listOf(ok("link2").copy(id = "8", side = 720)))
        history.add("link3", listOf(ok("link3").copy(id = "7", side = 1080, offered = 1080)))
        assertEquals(listOf("link3", "link2"), History(file).list(ok = true).map { it.url })
        assertEquals(1080, History(file).find("TikTok", "7")?.side)
        assertEquals(null, history.find("Facebook", "7"))
    }

    @Test fun entriesWithoutIdAreNotMixedUp() {
        val history = History(file)
        history.add("a", listOf(ok("a")))
        history.add("b", listOf(ok("b")))
        assertEquals(2, history.list(ok = true).size)
        assertEquals(null, history.find("TikTok", ""))
    }

    @Test fun readsListsFromTheEarlierVersion() {
        file.writeText("""{"url":"u","ok":true,"time":1,"site":"TikTok","account":"a","quality":"720p","video":"content://1","problem":""}""")
        assertEquals(ok("u"), History(file).list(ok = true).single())
    }

    @Test fun remembersWhatTheSiteOffered() {
        val history = History(file)
        history.add("u", listOf(ok("u").copy(id = "7", side = 540, offered = 576)))
        history.setOffered(history.find("TikTok", "7")!!, 720)
        assertEquals(720, History(file).find("TikTok", "7")?.offered)
    }

    @Test fun linksWithoutVideoLeaveTheFailedList() {
        val history = History(file)
        history.add("photo", listOf(bad("photo")))
        history.add("other", listOf(bad("other")))
        history.forgetFailure("photo")
        assertEquals(listOf("other"), History(file).list(ok = false).map { it.url })
    }

    @Test fun newestFirstAndDamagedLinesAreSkipped() {
        History(file).apply { add("1", listOf(ok("1"))); add("2", listOf(ok("2"))) }
        file.appendText("\n{broken")
        assertEquals(listOf("2", "1"), History(file).list(ok = true).map { it.url })
    }
}
