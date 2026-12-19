package app.portero.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleasesParseTest {

    private fun release(
        tag: String = "v0.3.1",
        assetName: String = "portero-android-0.3.1.apk",
        digest: String? = "sha256:${"a".repeat(64)}",
        draft: Boolean = false,
        url: String = "https://github.com/gnacho/portero-android/releases/download/v0.3.1/portero-android-0.3.1.apk",
    ): String {
        val digestField = digest?.let { """"digest": "$it",""" } ?: ""
        return """
        {
          "tag_name": "$tag",
          "html_url": "https://github.com/gnacho/portero-android/releases/tag/$tag",
          "body": "What changed",
          "published_at": "2026-12-19T10:00:00Z",
          "draft": $draft,
          "prerelease": false,
          "assets": [
            {
              "name": "$assetName",
              "size": 5751396,
              $digestField
              "browser_download_url": "$url"
            }
          ]
        }
        """.trimIndent()
    }

    @Test
    fun `reads the tag, the notes, the date and the APK`() {
        val releases = GitHubReleases.parse("[${release()}]", "gnacho", "portero-android")
        assertEquals(1, releases.size)
        val found = releases.first()
        assertEquals("v0.3.1", found.version)
        assertEquals("What changed", found.notes)
        assertEquals(1797674400000, found.publishedAt)
        assertEquals(5751396L, found.apk?.size)
        assertEquals("a".repeat(64), found.apk?.sha256)
    }

    @Test
    fun `drafts are left out`() {
        val releases = GitHubReleases.parse("[${release(draft = true)}]", "gnacho", "portero-android")
        assertTrue(releases.isEmpty())
    }

    @Test
    fun `an asset of another repository is not taken as the APK`() {
        val body = "[${release(url = "https://example.com/evil/portero-android-0.3.1.apk")}]"
        val releases = GitHubReleases.parse(body, "gnacho", "portero-android")
        assertNull(releases.first().apk)
    }

    @Test
    fun `an asset that is not an APK is not taken as the APK`() {
        val body = "[${release(assetName = "mapping.txt")}]"
        assertNull(GitHubReleases.parse(body, "gnacho", "portero-android").first().apk)
    }

    @Test
    fun `a release without a digest has an APK without a checksum`() {
        val body = "[${release(digest = null)}]"
        val apk = GitHubReleases.parse(body, "gnacho", "portero-android").first().apk
        assertEquals(5751396L, apk?.size)
        assertNull(apk?.sha256)
    }

    @Test
    fun `a digest that is not a sha256 is dropped`() {
        val body = "[${release(digest = "sha256:nope")}]"
        assertNull(GitHubReleases.parse(body, "gnacho", "portero-android").first().apk?.sha256)
    }

    @Test
    fun `fields the app does not know about are ignored`() {
        val body = """[{"tag_name":"v0.3.0","html_url":"u","assets":[],"zzz":{"a":1}}]"""
        assertEquals("v0.3.0", GitHubReleases.parse(body, "gnacho", "portero-android").first().version)
    }
}
