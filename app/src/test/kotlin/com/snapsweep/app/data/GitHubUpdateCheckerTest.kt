package com.snapsweep.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubUpdateCheckerTest {

    @Test
    fun isNewerVersion_comparesSemVerNumerically() {
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.3", "1.1.2"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("1.10.0", "1.2.9"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v2.0.0", "1.99.99"))

        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.1.2", "1.1.2"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.1.1", "1.1.2"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("invalid", "1.1.2"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.2.0", "invalid"))
    }

    @Test
    fun parseLatestReleaseJson_extractsApkAssetUrlAndSize() {
        val payload = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/codic-yeeshu/SnapSweep/releases/tag/v1.2.0",
              "body": "## What's Changed\n- Added check for updates",
              "assets": [
                {
                  "name": "checksums.txt",
                  "size": 128,
                  "browser_download_url": "https://github.com/codic-yeeshu/SnapSweep/releases/download/v1.2.0/checksums.txt"
                },
                {
                  "name": "SnapSweep-v1.2.0.apk",
                  "size": 2550000,
                  "browser_download_url": "https://github.com/codic-yeeshu/SnapSweep/releases/download/v1.2.0/SnapSweep-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()

        val release = GitHubUpdateChecker.parseLatestReleaseJson(payload)
        assertNotNull(release)
        assertEquals("1.2.0", release!!.versionName)
        assertEquals("v1.2.0", release.tagName)
        assertEquals(
            "https://github.com/codic-yeeshu/SnapSweep/releases/download/v1.2.0/SnapSweep-v1.2.0.apk",
            release.downloadUrl,
        )
        assertEquals(2550000L, release.apkSizeBytes)
        assertTrue(release.releaseNotes.contains("Added check for updates"))
    }

    @Test
    fun parseLatestReleaseJson_fallsBackToHtmlUrlWhenNoApkAsset() {
        val payload = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://github.com/codic-yeeshu/SnapSweep/releases/tag/v1.2.0",
              "assets": []
            }
        """.trimIndent()

        val release = GitHubUpdateChecker.parseLatestReleaseJson(payload)
        assertNotNull(release)
        assertEquals("https://github.com/codic-yeeshu/SnapSweep/releases/tag/v1.2.0", release!!.downloadUrl)
        assertEquals(0L, release.apkSizeBytes)
    }

    @Test
    fun parseLatestReleaseJson_rejectsUntrustedUrls() {
        val payload = """
            {
              "tag_name": "v1.2.0",
              "html_url": "https://evil.example.com/fake.apk",
              "assets": [
                {
                  "name": "SnapSweep.apk",
                  "size": 1000,
                  "browser_download_url": "http://evil.example.com/SnapSweep.apk"
                }
              ]
            }
        """.trimIndent()

        assertNull(GitHubUpdateChecker.parseLatestReleaseJson(payload))
    }
}
