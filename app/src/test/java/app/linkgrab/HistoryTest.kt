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

    @Test fun newestFirstAndDamagedLinesAreSkipped() {
        History(file).apply { add("1", listOf(ok("1"))); add("2", listOf(ok("2"))) }
        file.appendText("\n{broken")
        assertEquals(listOf("2", "1"), History(file).list(ok = true).map { it.url })
    }
}
