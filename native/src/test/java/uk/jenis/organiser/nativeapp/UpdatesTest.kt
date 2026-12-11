package uk.jenis.organiser.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdatesTest {
    @Test
    fun comparesVersionsByNumber() {
        assertEquals(true, isNewer("0.3", "0.2"))
        assertEquals(true, isNewer("0.10", "0.9"))
        assertEquals(true, isNewer("1.0", "0.9.5"))
        assertEquals(false, isNewer("0.2", "0.2"))
        assertEquals(false, isNewer("0.2", "0.2.1"))
    }

    @Test
    fun findsTheInstallerInARelease() {
        val reply = """{"tag_name":"v0.3","assets":[{"name":"notes.txt","browser_download_url":"https://example.com/notes","size":4},
            {"name":"organiser.apk","browser_download_url":"https://example.com/organiser.apk","size":1234}]}"""
        assertEquals(Release("0.3", "https://example.com/organiser.apk", 1234), latestRelease(reply))
    }

    @Test
    fun ignoresAReleaseWithoutAnInstaller() {
        assertEquals(null, latestRelease("""{"tag_name":"v0.3","assets":[]}"""))
        assertEquals(null, latestRelease("not json"))
    }
}
