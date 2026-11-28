package de.lernfuchs.app

import de.lernfuchs.app.data.AppJson
import de.lernfuchs.app.data.CurriculumException
import de.lernfuchs.app.data.CurriculumFetch
import de.lernfuchs.app.data.CurriculumLogic
import de.lernfuchs.app.data.CurriculumResult
import de.lernfuchs.app.data.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CurriculumLogicTest {
    private val profile = Profile(childName = "Julian", schoolType = "Gymnasium", grade = 7, state = "Niedersachsen")
    private val pdf = "%PDF-1.7\n1 0 obj\n".toByteArray()
    private val originalFetch = CurriculumFetch.fetch
    private val originalIo = CurriculumFetch.io

    @After fun restore() {
        CurriculumFetch.fetch = originalFetch
        CurriculumFetch.io = originalIo
    }

    private fun failure(block: () -> Unit): String {
        try {
            block()
        } catch (e: CurriculumException) {
            return e.message.orEmpty()
        }
        fail("CurriculumException erwartet")
        return ""
    }

    // --- Prompts ---

    @Test fun `document prompt names subject, grade, school type and state`() {
        val prompt = CurriculumLogic.documentPrompt(profile, "Mathematik")
        listOf("Fach Mathematik", "Klasse 7", "Schulform Gymnasium", "in Niedersachsen", "Doppeljahrgänge", "7/8", "erfinde nichts", "`found` = false", "`note`")
            .forEach { assertTrue("fehlt: $it", it in prompt) }
    }

    @Test fun `document prompt without a state mentions none`() {
        val prompt = CurriculumLogic.documentPrompt(profile.copy(state = "", grade = 9, schoolType = "Realschule"), "Physik")
        assertTrue("Fach Physik in Klasse 9 der Schulform Realschule heraus." in prompt)
        assertFalse("Deutschland allgemein" in prompt)
    }

    @Test fun `suggestion prompt names subject, grade, school type and state`() {
        val prompt = CurriculumLogic.suggestionPrompt(profile, "Englisch")
        listOf("typische Lehrplanthemen", "Fach Englisch", "Klasse 7", "Schulform Gymnasium", "Bundesland: Niedersachsen").forEach { assertTrue("fehlt: $it", it in prompt) }
        assertFalse("Deutschland allgemein" in prompt)
    }

    @Test fun `suggestion prompt falls back to Germany in general`() {
        assertTrue("Bundesland: Deutschland allgemein" in CurriculumLogic.suggestionPrompt(profile.copy(state = " "), "Englisch"))
    }

    @Test fun `prompts for document and suggestion can be told apart`() {
        assertFalse("typische Lehrplanthemen" in CurriculumLogic.documentPrompt(profile, "Mathematik"))
        assertFalse("angehängten PDF" in CurriculumLogic.suggestionPrompt(profile, "Mathematik"))
    }

    @Test fun `schema requires found, topics and note`() {
        assertEquals(listOf("found", "topics", "note"), CurriculumLogic.schema["required"])
        val result = AppJson.decodeFromString(CurriculumResult.serializer(), """{"found":true,"topics":["A"],"note":"n"}""")
        assertEquals(CurriculumResult(true, listOf("A"), "n"), result)
    }

    // --- Formatierung ---

    @Test fun `format makes one bullet per line and drops empty and duplicate topics`() {
        val text = CurriculumLogic.format(listOf("  Bruchrechnung ", "", "- Zuordnungen", "bruchrechnung", "• Terme und\nGleichungen", "   ", "* Prozentrechnung", "•Winkel"))
        assertEquals("• Bruchrechnung\n• Zuordnungen\n• Terme und Gleichungen\n• Prozentrechnung\n• Winkel", text)
    }

    @Test fun `format keeps numbers and hyphens that belong to the topic`() {
        assertEquals("• 2. Weltkrieg\n• -5 bis 5 auf der Zahlengeraden\n• E-Mail schreiben", CurriculumLogic.format(listOf("2. Weltkrieg", "-5 bis 5 auf der Zahlengeraden", "E-Mail schreiben")))
    }

    @Test fun `format of nothing is empty`() {
        assertEquals("", CurriculumLogic.format(emptyList()))
        assertEquals("", CurriculumLogic.format(listOf(" ", "•", "- ")))
    }

    @Test fun `format cuts at a line boundary`() {
        val topics = (1..100).map { "Thema Nummer $it mit etwas längerem Text" }
        val text = CurriculumLogic.format(topics)
        assertTrue(text.length <= CurriculumLogic.MAX_CHARS)
        val lines = text.lines()
        assertTrue(lines.size in 2..99)
        // Jede Zeile ist ein vollständiger Stichpunkt, in der ursprünglichen Reihenfolge.
        assertEquals(topics.take(lines.size).map { "• $it" }, lines)
        // Der nächste Stichpunkt hätte nicht mehr gepasst.
        assertTrue(text.length + 1 + "• ${topics[lines.size]}".length > CurriculumLogic.MAX_CHARS)
    }

    @Test fun `format respects an exact fit and a custom limit`() {
        assertEquals("• abc\n• def", CurriculumLogic.format(listOf("abc", "def", "ghi"), maxChars = 11))
        assertEquals("• abc", CurriculumLogic.format(listOf("abc", "def"), maxChars = 10))
    }

    @Test fun `a single overlong topic is shortened instead of dropped`() {
        val text = CurriculumLogic.format(listOf("x".repeat(3000), "y"))
        assertEquals(CurriculumLogic.MAX_CHARS, text.length)
        assertTrue(text.startsWith("• xxx") && text.endsWith("x…"))
    }

    // --- Ergebnis ---

    @Test fun `outcome passes topics on and keeps the note as hint`() {
        val o = CurriculumLogic.outcome(CurriculumResult(true, listOf("Bruchrechnung", "Zuordnungen"), " Abschnitt für die\nJahrgänge 7/8 verwendet. "), profile, "Mathematik")
        assertEquals("• Bruchrechnung\n• Zuordnungen", o.text)
        assertEquals("Abschnitt für die Jahrgänge 7/8 verwendet.", o.hint)
    }

    @Test fun `outcome without note has no hint`() {
        assertEquals(CurriculumLogic.Outcome("• A", ""), CurriculumLogic.outcome(CurriculumResult(true, listOf("A"), ""), profile, "Mathematik"))
    }

    @Test fun `not found leaves the text alone and explains`() {
        val o = CurriculumLogic.outcome(CurriculumResult(false, listOf("Irgendwas"), "Das Dokument ist der Lehrplan für Englisch."), profile, "Mathematik")
        assertNull(o.text)
        assertEquals("Das Dokument ist der Lehrplan für Englisch.", o.hint)
    }

    @Test fun `empty topics count as not found, with a default explanation`() {
        val o = CurriculumLogic.outcome(CurriculumResult(true, listOf(" ", "-  "), ""), profile, "Mathematik")
        assertNull(o.text)
        assertEquals("Der Lernfuchs hat keine Themen für Mathematik in Klasse 7 gefunden.", o.hint)
    }

    @Test fun `outcome says when the list was shortened`() {
        val o = CurriculumLogic.outcome(CurriculumResult(true, (1..100).map { "Thema Nummer $it mit etwas längerem Text" }, "Hinweis."), profile, "Mathematik")
        val kept = o.text!!.lines().size
        assertEquals("Hinweis. Die Liste war sehr lang – übernommen wurden die ersten $kept von 100 Stichpunkten.", o.hint)
    }

    @Test fun `a very long note is shortened`() {
        val o = CurriculumLogic.outcome(CurriculumResult(false, emptyList(), "wort ".repeat(200)), profile, "Mathematik")
        assertTrue(o.hint.length <= 302 && o.hint.endsWith(" …"))
    }

    // --- Adresse ---

    @Test fun `https addresses are accepted and tidied`() {
        assertEquals("https://bildung.example/kc/mathe.pdf", CurriculumLogic.normalizeUrl("  https://bildung.example/kc/mathe.pdf \n"))
        assertEquals("https://bildung.example/kc.pdf?x=1", CurriculumLogic.normalizeUrl("HTTPS://bildung.example/kc.pdf?x=1"))
        assertEquals("https://bildung.example/kc.pdf", CurriculumLogic.normalizeUrl("bildung.example/kc.pdf"))
    }

    @Test fun `http and other schemes are rejected`() {
        assertTrue("http://" in failure { CurriculumLogic.normalizeUrl("http://bildung.example/kc.pdf") })
        assertTrue("http://" in failure { CurriculumLogic.normalizeUrl("HTTP://bildung.example/kc.pdf") })
        listOf("ftp://bildung.example/kc.pdf", "file:///sdcard/kc.pdf", "content://downloads/1", "javascript://x.y/").forEach {
            assertTrue(it, "https://" in failure { CurriculumLogic.normalizeUrl(it) })
        }
    }

    @Test fun `empty, spaced and hostless addresses are rejected`() {
        assertEquals("Bitte eine Adresse eingeben.", failure { CurriculumLogic.normalizeUrl("   ") })
        assertEquals("Die Adresse darf keine Leerzeichen enthalten.", failure { CurriculumLogic.normalizeUrl("https://bildung.example/mein lehrplan.pdf") })
        listOf("https://", "https:///kc.pdf", "https://localhost/kc.pdf", "lehrplan", "https://exa mple").forEach {
            failure { CurriculumLogic.normalizeUrl(it) }
        }
        assertEquals("Das ist keine gültige Internet-Adresse.", failure { CurriculumLogic.normalizeUrl("lehrplan") })
    }

    // --- PDF-Erkennung und Größe ---

    @Test fun `pdf is recognised by its start`() {
        assertTrue(CurriculumLogic.isPdf(pdf))
        // Manche Dateien haben vor der Kennung ein paar Bytes (z. B. ein BOM).
        assertTrue(CurriculumLogic.isPdf(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + pdf))
        assertTrue(CurriculumLogic.isPdf(ByteArray(1019) + pdf))
        assertFalse(CurriculumLogic.isPdf(ByteArray(1020) + pdf))
        assertFalse(CurriculumLogic.isPdf(ByteArray(0)))
        assertFalse(CurriculumLogic.isPdf("%PDF".toByteArray()))
        assertFalse(CurriculumLogic.isPdf("<!DOCTYPE html><html><body>Lehrplan %PD</body></html>".toByteArray()))
    }

    @Test fun `checkPdf rejects other content, empty and oversized documents`() {
        assertArrayEquals(pdf, CurriculumLogic.checkPdf(pdf))
        assertEquals(CurriculumLogic.NOT_A_PDF, failure { CurriculumLogic.checkPdf("<html>".toByteArray()) })
        assertEquals("Das Dokument ist leer.", failure { CurriculumLogic.checkPdf(ByteArray(0)) })
        assertEquals(CurriculumLogic.TOO_BIG, failure { CurriculumLogic.checkPdf(pdf + ByteArray(100), maxBytes = 100) })
        assertArrayEquals(pdf, CurriculumLogic.checkPdf(pdf, maxBytes = pdf.size))
        assertEquals(20 * 1024 * 1024, CurriculumLogic.MAX_PDF_BYTES)
        assertTrue("20 MB" in CurriculumLogic.TOO_BIG)
    }

    @Test fun `the real limit is enforced at 20 MB`() {
        val big = ByteArray(CurriculumLogic.MAX_PDF_BYTES + 1).also { pdf.copyInto(it) }
        assertEquals(CurriculumLogic.TOO_BIG, failure { CurriculumLogic.checkPdf(big) })
        assertEquals(CurriculumLogic.MAX_PDF_BYTES, CurriculumLogic.checkPdf(big.copyOf(CurriculumLogic.MAX_PDF_BYTES)).size)
    }

    @Test fun `readLimited reads everything up to the limit and stops beyond it`() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        assertArrayEquals(data, CurriculumLogic.readLimited(data.inputStream()))
        assertArrayEquals(data, CurriculumLogic.readLimited(data.inputStream(), maxBytes = 200_000))
        assertEquals(CurriculumLogic.TOO_BIG, failure { CurriculumLogic.readLimited(data.inputStream(), maxBytes = 199_999) })
        // Ein endloser Strom wird nach dem Limit abgebrochen, nicht ganz gelesen.
        var served = 0L
        val endless = object : java.io.InputStream() {
            override fun read(): Int = 0.also { served++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { served += len }
        }
        assertEquals(CurriculumLogic.TOO_BIG, failure { CurriculumLogic.readLimited(endless, maxBytes = 1_000_000) })
        assertTrue(served < 2_000_000)
    }

    @Test fun `readLimited gives up after the deadline`() {
        val message = failure { CurriculumLogic.readLimited(ByteArray(10).inputStream(), deadline = System.currentTimeMillis() - 1) }
        assertTrue("zu langsam" in message)
    }

    // --- Abruf (ausgetauscht, kein Netz) ---

    @Test fun `load fetches the normalised address and returns the pdf`() = runBlocking {
        val requested = mutableListOf<String>()
        CurriculumFetch.io = Dispatchers.Unconfined
        CurriculumFetch.fetch = { requested += it; pdf }
        assertArrayEquals(pdf, CurriculumFetch.load(" bildung.example/kc.pdf "))
        assertEquals(listOf("https://bildung.example/kc.pdf"), requested)
    }

    @Test fun `load rejects http without fetching`() = runBlocking {
        var fetched = false
        CurriculumFetch.io = Dispatchers.Unconfined
        CurriculumFetch.fetch = { fetched = true; pdf }
        val message = try { CurriculumFetch.load("http://bildung.example/kc.pdf"); "" } catch (e: CurriculumException) { e.message.orEmpty() }
        assertTrue("http://" in message)
        assertFalse(fetched)
    }

    @Test fun `load rejects web pages, keeps fetch messages and hides other errors`() = runBlocking {
        CurriculumFetch.io = Dispatchers.Unconfined
        suspend fun message(): String = try { CurriculumFetch.load("https://bildung.example/kc.pdf"); "" } catch (e: CurriculumException) { e.message.orEmpty() }
        CurriculumFetch.fetch = { "<html><body>Lehrpläne</body></html>".toByteArray() }
        assertEquals(CurriculumLogic.NOT_A_PDF, message())
        CurriculumFetch.fetch = { throw CurriculumException("Keine Verbindung. Ist das Internet an und die Adresse richtig?") }
        assertEquals("Keine Verbindung. Ist das Internet an und die Adresse richtig?", message())
        CurriculumFetch.fetch = { throw IllegalStateException("intern") }
        assertEquals("Das Dokument konnte nicht geladen werden.", message())
    }
}
