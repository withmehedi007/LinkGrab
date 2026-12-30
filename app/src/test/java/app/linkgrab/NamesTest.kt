package app.linkgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.GregorianCalendar

class NamesTest {
    @Test fun usesAccountNameOnEverySite() {
        assertEquals("Stove On", Names.account("TikTok", uploader = "stove.on", channel = "Stove On"))
        assertEquals("National Geographic", Names.account("Instagram", uploader = "National Geographic", channel = "natgeo"))
        assertEquals("Beast Camp Training", Names.account("Facebook", uploader = "Beast Camp Training", channel = null))
    }

    @Test fun fallsBackToUsernameThenSite() {
        assertEquals("stove.on", Names.account("TikTok", "stove.on", null))
        assertEquals("stove.on", Names.account("TikTok", "stove.on", " / "))
        assertEquals("TikTok", Names.account("TikTok", null, ""))
    }

    @Test fun keepsBengaliAndRemovesForbiddenCharacters() {
        assertEquals("নিরাশার প্রহর", Names.account("TikTok", "nirashar_prohor", "নিরাশার প্রহর"))
        assertEquals("A B C", Names.account("Facebook", "A/B: \n C?", null))
    }

    @Test fun longNamesStillFitInAFileName() {
        for (name in listOf("ক".repeat(300), "😀".repeat(300), "a".repeat(300))) {
            val file = Names.file(Names.account("Facebook", name, null), GregorianCalendar(2026, 11, 30, 11, 42).time) + " (10).mp4"
            assertTrue(file.toByteArray().size <= 255)
            assertTrue("cut in half", '\uFFFD' !in String(file.toByteArray()))
        }
    }

    @Test fun addsDateAndTime() =
        assertEquals("Stove On 30 Dec 11-42", Names.file("Stove On", GregorianCalendar(2026, 11, 30, 11, 42).time))
}
