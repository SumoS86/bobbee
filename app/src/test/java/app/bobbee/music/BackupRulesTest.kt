package app.bobbee.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** "What you listen to stays on this phone": nothing of the app's goes into a cloud backup, whatever is added to it later. */
class BackupRulesTest {
    /** Every place Android takes an app's files from. */
    private val everywhere = setOf(
        "root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref",
    )
    private val folders = listOf("src/main/res/xml", "src/plus/res/xml")
        .flatMap { listOf(File(it), File("app/$it")) }.filter { it.isDirectory }

    private fun root(f: File) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
    private fun Element.all(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.whole(tag: String) = all(tag).filter { it.getAttribute("path") == "." }.map { it.getAttribute("domain") }.toSet()

    @Test fun `Android 12 and later leave every folder out of a cloud backup`() {
        assertTrue(folders.isNotEmpty())
        for (f in folders) {
            val cloud = root(File(f, "data_extraction_rules.xml")).all("cloud-backup").single()
            assertEquals("$f", everywhere, cloud.whole("exclude"))
            assertEquals("$f", 0, cloud.all("include").size)
        }
    }

    @Test fun `Android 10 and 11 take something only in a move from phone to phone`() {
        for (f in folders) {
            val rules = root(File(f, "backup_rules.xml"))
            // With no include at all, Android would take everything.
            assertEquals("$f", everywhere, rules.whole("include"))
            assertTrue("$f", rules.all("include").all { it.getAttribute("requireFlags") == "deviceToDeviceTransfer" })
        }
    }

    @Test fun `a move to a new phone leaves out the same files on every Android`() {
        for (f in folders) {
            fun Element.out() = all("exclude").map { it.getAttribute("domain") + "/" + it.getAttribute("path") }.toSet()
            val out = root(File(f, "data_extraction_rules.xml")).all("device-transfer").single().out()
            assertTrue("$f", "file/file-dates.journal" in out)
            assertEquals("$f", out, root(File(f, "backup_rules.xml")).out())
        }
    }
}
