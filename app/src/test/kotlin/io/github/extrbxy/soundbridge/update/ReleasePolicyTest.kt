package io.github.extrbxy.soundbridge.update

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleasePolicyTest {
    @Test
    fun comparesVersionComponentsAsNumbers() {
        assertEquals("0.10.0", newerRelease("v0.10.0", "0.9.9")?.version)
        assertEquals("1.0.0", newerRelease("v1.0.0", "0.99.99")?.version)
        assertNull(newerRelease("v0.9.9", "0.10.0"))
        assertNull(newerRelease("v0.10.0", "0.10.0"))
    }

    @Test
    fun ignoresTagsOutsideTheStableReleaseFormat() {
        for (tag in listOf(
            "0.2.0",
            "v0.2",
            "v0.2.0-rc.1",
            "v00.2.0",
            "v99999999999.0.0",
            "v0.2.0/.."
        )) {
            assertNull(tag, newerRelease(tag, "0.1.0"))
        }
    }

    @Test
    fun buildsAnAssetUrlForTheExpectedRepositoryAndTag() {
        val release = checkNotNull(newerRelease("v0.2.0", "0.1.0"))
        assertEquals(
            "https://github.com/EXTRBXY/Sound-Bridge/releases/download/v0.2.0/SoundBridge.apk",
            release.assetUrl(APK_NAME)
        )
    }

    @Test
    fun allowsOnlyHttpsRedirectsToKnownGitHubAssetHosts() {
        assertTrue(isReleaseDownload(URI("https://release-assets.githubusercontent.com/file")))
        assertTrue(isReleaseDownload(URI("https://github.com:443/file")))
        for (url in listOf(
            "http://github.com/file",
            "https://github.com.example.com/file",
            "https://github.com@example.com/file",
            "https://user@github.com/file",
            "https://github.com:8080/file"
        )) {
            assertFalse(url, isReleaseDownload(URI(url)))
        }
    }

    @Test
    fun validatesTheChecksumFileFormatAndAssetName() {
        val sha = "AB12".repeat(16)
        assertEquals(sha.lowercase(), apkChecksum("$sha  SoundBridge.apk\n"))
        assertEquals(sha.lowercase(), apkChecksum("$sha *SoundBridge.apk\r\n"))
        assertNull(apkChecksum("$sha  other.apk"))
        assertNull(apkChecksum("${sha.drop(1)}  SoundBridge.apk"))
        assertNull(apkChecksum("$sha  SoundBridge.apk\nextra"))
    }

    @Test
    fun permitsAnAutomaticCheckAfterClockRollback() {
        assertFalse(intervalElapsed(previous = 100, now = 199, interval = 100))
        assertTrue(intervalElapsed(previous = 100, now = 200, interval = 100))
        assertTrue(intervalElapsed(previous = 100, now = 99, interval = 100))
    }
}
