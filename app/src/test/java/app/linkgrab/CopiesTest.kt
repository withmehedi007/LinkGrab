package app.linkgrab

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CopiesTest {
    @Test fun downloadsAgainOnlyForARealStepUp() {
        assertTrue(Copies.offersBetter(had = 720, now = 1080))
        assertTrue(Copies.offersBetter(had = 540, now = 720))
        assertFalse(Copies.offersBetter(had = 1080, now = 720))
        assertFalse(Copies.offersBetter(had = 1080, now = 1080))
        assertFalse("same file, described differently", Copies.offersBetter(had = 540, now = 576))
    }

    @Test fun unknownSizesNeverTriggerADownload() {
        assertFalse(Copies.offersBetter(had = 0, now = 1080))
        assertFalse(Copies.offersBetter(had = 720, now = 0))
    }

    @Test fun keepsTheOldFileUnlessTheNewOneIsReallyBigger() {
        assertTrue(Copies.replaces(old = 720, new = 1080))
        assertFalse(Copies.replaces(old = 720, new = 720))
        assertFalse(Copies.replaces(old = 1080, new = 720))
    }
}
