package app.phototriage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LocalizationTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun count(n: Int) = ctx.resources.getQuantityString(R.plurals.photos_count, n, n)
    private fun videos(n: Int) = ctx.resources.getQuantityString(R.plurals.videos_count, n, n)

    @Test
    @Config(qualifiers = "tr")
    fun turkish() {
        assertEquals("28 fotoğraf", count(28))
        assertEquals("3 video", videos(3))
        assertEquals("incelenecek", ctx.getString(R.string.summary_to_review))
        assertEquals("Yedeklenecekler", ctx.getString(R.string.backup_album_name))
        assertEquals("Çöpe at", ctx.getString(R.string.action_trash))
        assertEquals(
            "2 dosya Yedeklenecekler albümüne eklendi",
            ctx.resources.getQuantityString(R.plurals.msg_backup_added, 2, 2, ctx.getString(R.string.backup_album_name)),
        )
    }

    @Test
    @Config(qualifiers = "de")
    fun german() {
        assertEquals("1 Foto", count(1))
        assertEquals("28 Fotos", count(28))
        assertEquals("1 Video", videos(1))
        assertEquals("Systemsprache", ctx.getString(R.string.lang_system))
    }

    @Test
    @Config(qualifiers = "en")
    fun english() {
        assertEquals("1 photo", count(1))
        assertEquals("28 photos", count(28))
        assertEquals("2 videos", videos(2))
    }

    @Test
    @Config(qualifiers = "fr")
    fun unsupportedLanguage_fallsBackToEnglish() {
        assertEquals("28 photos", count(28))
        assertEquals("Move to trash", ctx.getString(R.string.action_trash))
    }

    /** Every English text exists in Turkish and German; translatable="false" ones are shared. */
    @Test
    fun allTextsAreTranslated() {
        fun names(dir: String): Set<String> {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings.xml"))
            val out = mutableSetOf<String>()
            for (tag in listOf("string", "plurals")) {
                val nodes = doc.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val e = nodes.item(i) as Element
                    if (e.getAttribute("translatable") != "false") out += e.getAttribute("name")
                }
            }
            return out
        }
        val en = names("values")
        assertTrue(en.size > 80)
        assertEquals("missing in tr", emptySet<String>(), en - names("values-tr"))
        assertEquals("missing in de", emptySet<String>(), en - names("values-de"))
        assertEquals("extra in tr", emptySet<String>(), names("values-tr") - en)
        assertEquals("extra in de", emptySet<String>(), names("values-de") - en)
    }
}
