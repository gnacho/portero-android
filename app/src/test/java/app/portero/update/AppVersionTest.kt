package app.portero.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {

    @Test
    fun `a tag with or without v parses the same`() {
        assertTrue(AppVersion.parse("v0.2.26") == AppVersion.parse("0.2.26"))
    }

    @Test
    fun `missing parts count as zero`() {
        assertTrue(AppVersion.parse("1.0") == AppVersion.parse("1.0.0"))
    }

    @Test
    fun `text that is not a version does not parse`() {
        assertNull(AppVersion.parse("nightly"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("0.2.26.1.4"))
    }

    @Test
    fun `a newer release is an update`() {
        assertTrue(AppVersion.isUpdate("v0.2.28", "0.2.26"))
        assertTrue(AppVersion.isUpdate("v0.3.0", "0.2.26"))
        assertTrue(AppVersion.isUpdate("v1.0.0", "0.9.9"))
    }

    @Test
    fun `the same or an older release is not an update`() {
        assertFalse(AppVersion.isUpdate("v0.2.26", "0.2.26"))
        assertFalse(AppVersion.isUpdate("v0.2.25", "0.2.26"))
    }

    @Test
    fun `a pre-release is never an update`() {
        assertFalse(AppVersion.isUpdate("v0.3.0-beta1", "0.2.26"))
    }

    @Test
    fun `build metadata does not make a release newer`() {
        assertFalse(AppVersion.isUpdate("0.2.26+build.5", "0.2.26"))
        assertTrue(AppVersion.isUpdate("0.2.27+build.5", "0.2.26"))
    }

    @Test
    fun `a build whose name is not a version is never asked to update`() {
        assertFalse(AppVersion.isUpdate("v0.3.0", "debug"))
    }
}
