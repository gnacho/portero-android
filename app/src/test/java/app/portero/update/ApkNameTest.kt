package app.portero.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApkNameTest {

    @Test
    fun `the kept APK carries the version in its name`() {
        assertEquals("update-v0.2.28.apk", apkName("v0.2.28"))
        assertEquals("v0.2.28", versionOfApk(apkName("v0.2.28")))
    }

    @Test
    fun `another file in the directory is not read as an update`() {
        assertNull(versionOfApk("download.part"))
        assertNull(versionOfApk("portero-android-0.2.28.apk"))
        assertNull(versionOfApk("update-.apk"))
    }
}
