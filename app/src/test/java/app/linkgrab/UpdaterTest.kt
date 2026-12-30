package app.linkgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdaterTest {
    @Test fun comparesVersionsNumberByNumber() {
        assertTrue(Updater.isNewer("0.3", "0.2"))
        assertTrue(Updater.isNewer("0.10", "0.9"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertTrue(Updater.isNewer("0.3", "0.2.9"))
        assertFalse(Updater.isNewer("0.3", "0.3"))
        assertFalse(Updater.isNewer("0.3", "0.3.0"))
        assertFalse(Updater.isNewer("0.2", "0.3"))
    }

    private fun answer(name: String, digest: String) =
        """{"tag_name":"v0.4","assets":[{"name":"notes.txt"},{"name":"$name","browser_download_url":"https://x/y","digest":"$digest"}]}"""

    @Test fun readsTheRelease() {
        val release = Updater.parse(answer("LinkGrab.apk", "sha256:abc"))
        assertEquals(listOf("0.4", "https://x/y", "abc"), listOf(release.version, release.url, release.sha256))
    }

    @Test fun refusesReleasesWithoutApkOrChecksum() {
        assertThrows(IOException::class.java) { Updater.parse(answer("Other.apk", "sha256:abc")) }
        assertThrows(IOException::class.java) { Updater.parse(answer("LinkGrab.apk", "")) }
    }
}
