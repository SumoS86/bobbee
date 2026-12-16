package app.bobbee.music

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PermissionsTest {
    private val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))

    private fun elements(name: String) = manifest.getElementsByTagName(name).let { l -> (0 until l.length).map { l.item(it) as Element } }

    /** Without it every tag save failed on Android 10, the one version that has neither all-files access nor free writing. */
    @Test fun `Android 10 is asked for permission to change files, and no later version is`() {
        val write = elements("uses-permission").single { it.getAttribute("android:name") == "android.permission.WRITE_EXTERNAL_STORAGE" }
        assertEquals("29", write.getAttribute("android:maxSdkVersion"))
        assertEquals("true", elements("application").single().getAttribute("android:requestLegacyExternalStorage"))
    }
}
