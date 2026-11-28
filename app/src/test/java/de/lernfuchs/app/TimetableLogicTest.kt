package de.lernfuchs.app

import de.lernfuchs.app.data.AppJson
import de.lernfuchs.app.data.DEFAULT_SUBJECTS
import de.lernfuchs.app.data.TimetableDraft
import de.lernfuchs.app.data.TimetableLogic
import de.lernfuchs.app.data.TimetableScan
import de.lernfuchs.app.data.TimetableScanDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableLogicTest {
    private fun scan(vararg days: Pair<String, List<String>>, note: String = "") =
        TimetableScan(days.map { TimetableScanDay(it.first, it.second) }, note)

    // ---------- Fächer ----------

    @Test fun `canonical names map to themselves in any case`() {
        DEFAULT_SUBJECTS.forEach { name ->
            assertEquals(name, TimetableLogic.subject(name))
            assertEquals(name, TimetableLogic.subject(name.uppercase()))
            assertEquals(name, TimetableLogic.subject("  ${name.lowercase()} "))
        }
    }

    @Test fun `common abbreviations and variants are recognized`() {
        val expected = mapOf(
            "Mathematik" to listOf("Mathe", "Ma", "M", "ma.", "MATHE"),
            "Deutsch" to listOf("Deu", "D", "d"),
            "Englisch" to listOf("Eng", "E", "Englisch", "English"),
            "Biologie" to listOf("Bio", "Bi", "BIO"),
            "Physik" to listOf("Phy", "Ph"),
            "Chemie" to listOf("Che", "Ch"),
            "Geschichte" to listOf("Ge", "Geschi"),
            "Erdkunde" to listOf("Ek", "Geo", "Geographie", "Geografie", "EK"),
            "Politik" to listOf("Pol", "PoWi", "Politik-Wirtschaft", "Politik/Wirtschaft", "Sozialkunde", "Gemeinschaftskunde"),
            "Französisch" to listOf("Franz", "F", "Frz", "Franz.", "Franzoesisch"),
            "Latein" to listOf("Lat", "L"),
            "Informatik" to listOf("Inf", "Info"),
            "Musik" to listOf("Mu"),
            "Kunst" to listOf("Ku"),
            "Religion" to listOf("Rel", "Reli", "Ethik", "Werte und Normen", "Ev. Religion", "kath. Religion", "WERTE UND NORMEN"),
            "Sport" to listOf("Sp", "Sport"),
        )
        assertEquals(DEFAULT_SUBJECTS.toSet(), expected.keys)
        expected.forEach { (subject, texts) ->
            texts.forEach { assertEquals("„$it“", subject, TimetableLogic.subject(it)) }
        }
    }

    @Test fun `additions in brackets like rooms or teachers are ignored`() {
        assertEquals("Mathematik", TimetableLogic.subject("Mathe (R 102)"))
        assertEquals("Englisch", TimetableLogic.subject("E [Mü]"))
    }

    @Test fun `unknown texts are not guessed`() {
        listOf(
            "", "   ", "Klassenrat", "Schach-AG", "Sport-AG", "Mathe Förder", "Matheförder", "Spanisch", "X", "G", "P",
            "Deutsch als Zweitsprache", "Mathematik Deutsch", "Lernzeit", "123", "Pause", "Montag",
        ).forEach { assertNull("„$it“", TimetableLogic.subject(it)) }
    }

    @Test fun `breaks and empty cells are recognized as such`() {
        listOf("", " ", "-", "—", "Pause", "Mittagspause", "Freistunde", "frei", "FREI", "(frei)", "entfällt").forEach {
            assertTrue("„$it“", TimetableLogic.isBreak(it))
        }
        listOf("Mathe", "Klassenrat", "Fr", "Sport-AG").forEach { assertFalse("„$it“", TimetableLogic.isBreak(it)) }
    }

    // ---------- Tage ----------

    @Test fun `day names and abbreviations map to one through five`() {
        val expected = mapOf(
            1 to listOf("Montag", "Mo", "Mo.", "MO", "montag", " Montag ", "Mon"),
            2 to listOf("Dienstag", "Di", "Di.", "Die"),
            3 to listOf("Mittwoch", "Mi", "Mi."),
            4 to listOf("Donnerstag", "Do", "Do.", "DONNERSTAG"),
            5 to listOf("Freitag", "Fr", "Fr."),
        )
        expected.forEach { (day, texts) -> texts.forEach { assertEquals("„$it“", day, TimetableLogic.day(it)) } }
    }

    @Test fun `weekend and nonsense are no school days`() {
        listOf("Samstag", "Sa", "Sonntag", "So", "Sonnabend", "", "Tag 1", "frei", "Mathe", "Montag Dienstag", "1").forEach {
            assertNull("„$it“", TimetableLogic.day(it))
        }
        listOf("Samstag", "Sa.", "SONNTAG", "So", "Sonnabend").forEach { assertTrue(TimetableLogic.isWeekend(it)) }
        listOf("Montag", "Fr", "", "Sonne").forEach { assertFalse(TimetableLogic.isWeekend(it)) }
    }

    // ---------- Auswertung ----------

    @Test fun `interpret maps days and subjects and keeps the order of lessons`() {
        val draft = TimetableLogic.interpret(
            scan(
                "Dienstag" to listOf("Sp", "Englisch", "Bio"),
                "Mo" to listOf("Mathe", "deutsch", "EK"),
                note = "  Alles gut lesbar. ",
            )
        )
        assertEquals(mapOf(1 to listOf("Mathematik", "Deutsch", "Erdkunde"), 2 to listOf("Sport", "Englisch", "Biologie")), draft.days)
        assertEquals(listOf(1, 2), draft.days.keys.toList())
        assertTrue(draft.unknown.isEmpty())
        assertEquals("Alles gut lesbar.", draft.note)
        assertFalse(draft.isEmpty)
    }

    @Test fun `duplicates per day are removed and the first position wins`() {
        val draft = TimetableLogic.interpret(scan("Montag" to listOf("Mathe", "Deutsch", "Mathematik", "M", "Sport", "D")))
        assertEquals(mapOf(1 to listOf("Mathematik", "Deutsch", "Sport")), draft.days)
    }

    @Test fun `the same subject may appear on several days`() {
        val draft = TimetableLogic.interpret(scan("Mo" to listOf("Mathe"), "Di" to listOf("Mathe")))
        assertEquals(mapOf(1 to listOf("Mathematik"), 2 to listOf("Mathematik")), draft.days)
    }

    @Test fun `a day given twice is joined`() {
        val draft = TimetableLogic.interpret(scan("Mo" to listOf("Mathe", "Deutsch"), "Montag" to listOf("Deutsch", "Kunst")))
        assertEquals(mapOf(1 to listOf("Mathematik", "Deutsch", "Kunst")), draft.days)
    }

    @Test fun `unknown entries are returned separately and breaks are dropped silently`() {
        val draft = TimetableLogic.interpret(
            scan(
                "Montag" to listOf("Mathe", "Pause", "Klassenrat", "", "Schach-AG", "klassenrat", "Freistunde"),
                "Dienstag" to listOf("  Lernzeit   plus "),
            )
        )
        assertEquals(mapOf(1 to listOf("Mathematik")), draft.days)
        assertEquals(listOf("Klassenrat", "Schach-AG", "Lernzeit plus"), draft.unknownSubjects)
        assertEquals(draft.unknownSubjects, draft.unknown)
    }

    @Test fun `days without a recognized subject are left out`() {
        val draft = TimetableLogic.interpret(scan("Montag" to emptyList(), "Dienstag" to listOf("Pause"), "Mittwoch" to listOf("???", "Töpfern"), "Do" to listOf("Ku")))
        assertEquals(mapOf(4 to listOf("Kunst")), draft.days)
        assertEquals(listOf("Töpfern"), draft.unknownSubjects) // „???“ ohne Buchstaben zählt wie ein leeres Feld
    }

    @Test fun `weekend is ignored completely`() {
        val draft = TimetableLogic.interpret(scan("Samstag" to listOf("Mathe", "Töpfern"), "So" to listOf("Sport"), "Fr" to listOf("Sport")))
        assertEquals(mapOf(5 to listOf("Sport")), draft.days)
        assertTrue(draft.unknown.isEmpty())
    }

    @Test fun `unknown day labels are reported and their subjects not sorted in`() {
        val draft = TimetableLogic.interpret(scan("Tag A" to listOf("Mathe"), "" to listOf("Deutsch"), "Woche 2" to emptyList(), "tag a" to listOf("Bio")))
        assertTrue(draft.isEmpty)
        assertEquals(listOf("Tag A"), draft.unknownDays)
        assertEquals(listOf("Tag A"), draft.unknown)
    }

    @Test fun `empty or unreadable scans give an empty draft with the note`() {
        assertEquals(TimetableDraft(), TimetableLogic.interpret(TimetableScan()))
        val draft = TimetableLogic.interpret(scan("Montag" to emptyList(), note = "Das Foto ist zu unscharf."))
        assertTrue(draft.isEmpty)
        assertEquals("Das Foto ist zu unscharf.", draft.note)
        assertTrue(TimetableLogic.previewLines(draft).isEmpty())
    }

    @Test fun `overlong texts from the tutor are cut`() {
        val draft = TimetableLogic.interpret(
            TimetableScan(
                listOf(TimetableScanDay("Montag", (1..50).map { "Unbekannt $it ${"x".repeat(60)}" })),
                note = "n".repeat(1000),
            )
        )
        assertEquals(20, draft.unknownSubjects.size)
        assertTrue(draft.unknownSubjects.all { it.length <= 40 })
        assertEquals(300, draft.note.length)
    }

    @Test fun `tutor json is read leniently`() {
        val parsed = AppJson.decodeFromString(
            TimetableScan.serializer(),
            """{"days": [{"day": "Montag", "subjects": ["Ma", "D"]}, {"day": "Freitag", "subjects": []}], "note": ""}""",
        )
        assertEquals(mapOf(1 to listOf("Mathematik", "Deutsch")), TimetableLogic.interpret(parsed).days)
        assertEquals(TimetableScan(), AppJson.decodeFromString(TimetableScan.serializer(), "{}"))
    }

    // ---------- Vorschau ----------

    @Test fun `preview lists the days in weekday order`() {
        val draft = TimetableDraft(days = mapOf(5 to listOf("Sport"), 1 to listOf("Mathematik", "Deutsch"), 3 to emptyList()))
        assertEquals(listOf("Montag: Mathematik, Deutsch", "Freitag: Sport"), TimetableLogic.previewLines(draft))
    }

    // ---------- Einfügen ----------

    @Test fun `merge replaces only recognized days`() {
        val current = mapOf(1 to listOf("Sport"), 3 to listOf("Kunst", "Musik"), 5 to listOf("Latein"))
        val draft = TimetableDraft(days = mapOf(1 to listOf("Mathematik", "Deutsch"), 2 to listOf("Englisch")))
        assertEquals(
            mapOf(1 to listOf("Mathematik", "Deutsch"), 2 to listOf("Englisch"), 3 to listOf("Kunst", "Musik"), 5 to listOf("Latein")),
            TimetableLogic.merge(current, draft),
        )
    }

    @Test fun `merge with an empty draft changes nothing`() {
        val current = mapOf(1 to listOf("Sport"), 2 to emptyList())
        assertEquals(current, TimetableLogic.merge(current, TimetableDraft()))
        assertEquals(current, TimetableLogic.merge(current, TimetableDraft(unknownSubjects = listOf("Klassenrat"), note = "unscharf")))
    }

    @Test fun `merge ignores empty days and days outside the school week`() {
        val current = mapOf(1 to listOf("Sport"))
        val draft = TimetableDraft(days = mapOf(1 to emptyList(), 0 to listOf("Mathematik"), 6 to listOf("Mathematik"), 7 to listOf("Sport"), 4 to listOf("Physik")))
        assertEquals(mapOf(1 to listOf("Sport"), 4 to listOf("Physik")), TimetableLogic.merge(current, draft))
    }

    @Test fun `merge into an empty timetable and does not touch its input`() {
        val current = emptyMap<Int, List<String>>()
        val merged = TimetableLogic.merge(current, TimetableLogic.interpret(scan("Mi" to listOf("Info", "Mu"))))
        assertEquals(mapOf(3 to listOf("Informatik", "Musik")), merged)
        assertTrue(current.isEmpty())
    }

    // ---------- Prompt ----------

    @Test fun `prompt carries the key and the rules`() {
        val prompt = TimetableLogic.prompt()
        assertTrue(TimetableLogic.PROMPT_KEY in prompt)
        listOf("Montag bis Freitag", "Reihenfolge", "Doppelstunden", "Pausen", "Freistunden", "AG", "Kürzel", "Erfinde nichts", "note").forEach {
            assertTrue(it, it in prompt)
        }
        DEFAULT_SUBJECTS.forEach { assertTrue(it in prompt) }
    }
}
