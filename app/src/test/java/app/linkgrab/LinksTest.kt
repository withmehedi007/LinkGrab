package app.linkgrab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    private fun video(text: String) = (Links.find(text) as? Links.Video)?.url

    @Test fun findsVideoLinks() {
        for (url in listOf(
            "https://vt.tiktok.com/ZSabc123/",
            "https://vm.tiktok.com/ZMabc123/",
            "https://www.tiktok.com/t/ZTabc123/",
            "https://www.tiktok.com/@a.b/video/6742501081818877190?is_from_webapp=1",
            "https://www.instagram.com/reel/Chunk8-jurw/?igsh=abc",
            "https://www.instagram.com/p/Chunk8-jurw/",
            "https://www.instagram.com/someone/reel/Chunk8-jurw/",
            "https://www.facebook.com/share/r/1AbCdEf/",
            "https://www.facebook.com/share/v/1AbCdEf/?mibextid=x",
            "https://www.facebook.com/reel/1195289147628387",
            "https://www.facebook.com/watch?v=123",
            "https://www.facebook.com/video.php?v=274175099429670",
            "https://m.facebook.com/story.php?story_fbid=1&id=2",
            "https://fb.watch/abcDEF/",
        )) assertEquals(url, video(url))
    }

    @Test fun findsLinkInsideText() =
        assertEquals("https://vt.tiktok.com/ZSabc/", video("দেখো https://vt.tiktok.com/ZSabc/ দারুণ"))

    @Test fun profilesAreNotVideos() {
        for (url in listOf(
            "https://www.instagram.com/nasa/",
            "https://www.tiktok.com/@nasa",
            "https://www.facebook.com/nasa",
        )) assertEquals(Links.NotVideo, Links.find(url))
    }

    @Test fun otherTextIsIgnored() {
        for (text in listOf("", "hello", "https://example.com/reel/1/", "https://nottiktok.com/t/abc/",
            "https://tiktok.com.evil.example/t/abc/")) assertEquals(Links.Nothing, Links.find(text))
    }

    @Test fun knowsWhichLinksHideTheRealAddress() {
        assertTrue(Links.needsResolving("https://www.facebook.com/share/r/1AbC/"))
        assertTrue(Links.needsResolving("https://fb.watch/abc/"))
        assertFalse(Links.needsResolving("https://www.facebook.com/reel/119/"))
        assertFalse(Links.needsResolving("https://vt.tiktok.com/abc/"))
    }

    @Test fun unwrapsLoginRedirect() {
        assertEquals(
            "https://www.facebook.com/reel/119/",
            Links.unwrapLogin("https://www.facebook.com/login/?next=https%3A%2F%2Fwww.facebook.com%2Freel%2F119%2F"),
        )
        val foreign = "https://www.facebook.com/login/?next=https%3A%2F%2Fexample.com%2F"
        assertEquals(foreign, Links.unwrapLogin(foreign))
    }
}
