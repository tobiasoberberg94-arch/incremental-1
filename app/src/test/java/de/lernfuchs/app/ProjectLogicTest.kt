package de.lernfuchs.app

import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.DocKind
import de.lernfuchs.app.data.Profile
import de.lernfuchs.app.data.Project
import de.lernfuchs.app.data.ProjectLogic
import de.lernfuchs.app.data.ProjectOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProjectLogicTest {
    private val profile = Profile("Julian", "Gymnasium", 7, onboarded = true)
    private val notes = "Magma steigt auf.\nSchichtvulkan und Schildvulkan"
    private val project = Project("p1", "Referat Vulkane", "Erdkunde", notes, "2026-11-30")

    private fun out(id: String, kind: DocKind, text: String = "Text $id") = ProjectOutput(id, kind.key, text, "2026-11-30")

    // ---- Prompts ----

    @Test fun `every prompt carries title, subject, grade, school type, notes and the format rule`() {
        DocKind.entries.forEach { kind ->
            val p = ProjectLogic.prompt(kind, project, profile)
            assertTrue(kind.name, "Referat Vulkane" in p)
            assertTrue(kind.name, "Fach: Erdkunde" in p)
            assertTrue(kind.name, "Klasse 7" in p)
            assertTrue(kind.name, "Gymnasium" in p)
            assertTrue(kind.name, notes in p)
            assertTrue(kind.name, "ohne Markdown" in p)
            assertTrue(kind.name, "einfachen Überschriften" in p)
            assertTrue(kind.name, "Spiegelstrichen" in p)
            assertTrue(kind.name, p.startsWith(kind.marker))
        }
    }

    @Test fun `prompts follow the profile`() {
        val p = ProjectLogic.prompt(DocKind.SUMMARY, project, Profile("Mia", "Realschule", 9))
        assertTrue("Realschule, Klasse 9" in p)
        assertFalse("Klasse 7" in p)
    }

    @Test fun `each kind has its own task and its marker appears in no other prompt`() {
        val prompts = DocKind.entries.associateWith { ProjectLogic.prompt(it, project, profile) }
        assertEquals(DocKind.entries.size, prompts.values.toSet().size)
        DocKind.entries.forEach { a ->
            DocKind.entries.filter { it != a }.forEach { b ->
                assertFalse("${a.name} in ${b.name}", a.marker in prompts.getValue(b))
            }
        }
        assertEquals(DocKind.entries.size, DocKind.entries.map { it.key }.toSet().size)
    }

    @Test fun `presentation asks for slides with heading, bullet points and speaker note`() {
        val p = ProjectLogic.prompt(DocKind.PRESENTATION, project, profile)
        assertTrue("Folien-Gliederung" in p)
        assertTrue("Folie <Nummer>: <Überschrift>" in p)
        assertTrue("3–4 kurze Stichpunkte" in p)
        assertTrue("Sprechnotiz" in p)
    }

    @Test fun `handout, manual, summary and quiz describe their form`() {
        assertTrue("eine DIN-A4-Seite" in ProjectLogic.prompt(DocKind.HANDOUT, project, profile))
        val manual = ProjectLogic.prompt(DocKind.MANUAL, project, profile)
        assertTrue("Schritt für Schritt" in manual)
        assertTrue("Schritt 1" in manual)
        assertTrue("Zusammenfassung" in ProjectLogic.prompt(DocKind.SUMMARY, project, profile))
        val quiz = ProjectLogic.prompt(DocKind.QUIZ, project, profile)
        assertTrue("5–8 Quizfragen" in quiz)
        assertTrue("Publikum" in quiz)
        assertTrue("Lösungen" in quiz)
    }

    @Test fun `documents must stick to the notes and mark gaps instead of inventing`() {
        DocKind.documents.forEach { kind ->
            val p = ProjectLogic.prompt(kind, project, profile)
            assertTrue(kind.name, "erfinde keine Fakten" in p)
            assertTrue(kind.name, "[Hier fehlt noch: …]" in p)
        }
    }

    @Test fun `coach is demanding and does not do the work`() {
        val p = ProjectLogic.prompt(DocKind.COACH, project, profile)
        assertTrue("fordernd" in p)
        assertTrue("NICHT selbst" in p)
        assertTrue("Das fehlt noch" in p)
        assertTrue("3–5 gezielte Rückfragen" in p)
        assertTrue("genau drei konkrete" in p)
        assertFalse("Das Projekt ist noch leer" in p)
    }

    @Test fun `coach helps to get started when the project is empty`() {
        val p = ProjectLogic.prompt(DocKind.COACH, project.copy(notes = "  \n"), profile)
        assertTrue("Das Projekt ist noch leer" in p)
        assertFalse("Notizen des Kindes" in p)
        assertTrue("ohne Markdown" in p)
    }

    @Test fun `only the coach works without notes`() {
        assertEquals(listOf(DocKind.COACH), DocKind.entries.filterNot { it.needsNotes })
        assertEquals(5, DocKind.documents.size)
        assertFalse(DocKind.COACH in DocKind.documents)
    }

    @Test fun `a project without subject has no subject line`() {
        assertFalse("Fach:" in ProjectLogic.prompt(DocKind.HANDOUT, project.copy(subject = ""), profile))
        assertFalse("im Fach" in ProjectLogic.photoPrompt(project.copy(subject = ""), profile))
    }

    @Test fun `very long notes are cut with a marker`() {
        val long = "a".repeat(ProjectLogic.MAX_NOTES + 500)
        val cut = ProjectLogic.notesForPrompt(long)
        assertTrue(cut.startsWith("a".repeat(ProjectLogic.MAX_NOTES) + "\n"))
        assertTrue(cut.endsWith("gekürzt]"))
        assertEquals("kurz", ProjectLogic.notesForPrompt("  kurz \n"))
        assertTrue(ProjectLogic.prompt(DocKind.SUMMARY, project.copy(notes = long), profile).length < ProjectLogic.MAX_NOTES + 3000)
    }

    @Test fun `photo prompt asks for a faithful transcript`() {
        val p = ProjectLogic.photoPrompt(project, profile)
        assertTrue("Foto abschreiben" in p)
        assertTrue("Referat Vulkane" in p)
        assertTrue("im Fach Erdkunde" in p)
        assertTrue("Klasse 7" in p)
        assertTrue("[unleserlich]" in p)
        assertTrue("ohne Markdown" in p)
    }

    // ---- Texte ----

    @Test fun `appended text is separated by a blank line`() {
        assertEquals("Neu", ProjectLogic.appendNote("", " Neu "))
        assertEquals("Neu", ProjectLogic.appendNote("  \n", "Neu"))
        assertEquals("Alt\n\nNeu", ProjectLogic.appendNote("Alt\n", "Neu\n"))
        assertEquals("Alt", ProjectLogic.appendNote("Alt", "   "))
    }

    @Test fun `markdown leftovers are removed but fill-in lines stay`() {
        val raw = "## Folie 1: **Vulkane**\r\n* Magma\n• Lava\n- `Krater`\n\n\n\nName: ____  "
        assertEquals("Folie 1: Vulkane\n- Magma\n- Lava\n- Krater\n\nName: ____", ProjectLogic.cleanText(raw))
        assertEquals("3 * 4 = 12", ProjectLogic.cleanText("3 * 4 = 12"))
        assertEquals("", ProjectLogic.cleanText(" \n "))
    }

    @Test fun `labels, dates and counts`() {
        assertEquals("Präsentation", ProjectLogic.kindLabel("presentation"))
        assertEquals("Dokument", ProjectLogic.kindLabel("unbekannt"))
        assertNull(DocKind.of("unbekannt"))
        assertEquals("30.11.2026", ProjectLogic.shortDate("2026-11-30"))
        assertEquals("kaputt", ProjectLogic.shortDate("kaputt"))
        assertEquals("noch keine Dokumente", ProjectLogic.countLabel(0))
        assertEquals("1 Dokument", ProjectLogic.countLabel(1))
        assertEquals("3 Dokumente", ProjectLogic.countLabel(3))
        assertEquals("Erdkunde · 30.11.2026 · noch keine Dokumente", ProjectLogic.listLine(project))
        assertEquals(
            "30.11.2026 · 1 Dokument",
            ProjectLogic.listLine(project.copy(subject = "", outputs = listOf(out("a", DocKind.QUIZ)))),
        )
    }

    @Test fun `versions count per kind from the oldest and show only when there are several`() {
        // Neueste zuerst: p2 ist die zweite Präsentation.
        val p = project.copy(outputs = listOf(out("p2", DocKind.PRESENTATION), out("h1", DocKind.HANDOUT), out("p1", DocKind.PRESENTATION)))
        assertEquals(2, ProjectLogic.version(p, "p2"))
        assertEquals(1, ProjectLogic.version(p, "p1"))
        assertEquals(1, ProjectLogic.version(p, "h1"))
        assertEquals(0, ProjectLogic.version(p, "fehlt"))
        assertEquals("🖥️ Präsentation · Fassung 2 · 30.11.2026", ProjectLogic.outputTitle(p, p.outputs[0]))
        assertEquals("🖥️ Präsentation · Fassung 1 · 30.11.2026", ProjectLogic.outputTitle(p, p.outputs[2]))
        assertEquals("📄 Handout · 30.11.2026", ProjectLogic.outputTitle(p, p.outputs[1]))
    }

    @Test fun `shared text names kind, project and subject`() {
        val o = out("h1", DocKind.HANDOUT, "Kernaussagen\n- Magma")
        assertEquals("Handout: Referat Vulkane", ProjectLogic.shareSubject(project, o))
        assertEquals("Handout: Referat Vulkane\nErdkunde\n\nKernaussagen\n- Magma", ProjectLogic.shareText(project, o))
        assertEquals("Handout: Referat Vulkane\n\nKernaussagen\n- Magma", ProjectLogic.shareText(project.copy(subject = ""), o))
    }

    // ---- Zustandsänderungen ----

    @Test fun `a new project needs a title`() {
        val today = LocalDate.of(2026, 11, 30)
        assertNull(ProjectLogic.newProject("x", "   ", "Erdkunde", today))
        assertEquals(Project("x", "Vulkane", "", created = "2026-11-30"), ProjectLogic.newProject("x", " Vulkane ", "", today))
    }

    @Test fun `projects are added on top, changed by id and removed`() {
        val other = Project("p2", "Schach-AG", created = "2026-12-01")
        var s = ProjectLogic.addProject(AppState(projects = listOf(project)), other)
        assertEquals(listOf("p2", "p1"), s.projects.map { it.id })
        assertEquals(project, ProjectLogic.find(s, "p1"))
        assertNull(ProjectLogic.find(s, "fehlt"))

        s = ProjectLogic.setNotes(s, "p2", "Eröffnungen")
        assertEquals("Eröffnungen", ProjectLogic.find(s, "p2")!!.notes)
        assertEquals(notes, ProjectLogic.find(s, "p1")!!.notes)
        assertEquals(s, ProjectLogic.setNotes(s, "fehlt", "egal"))

        s = ProjectLogic.removeProject(s, "p1")
        assertEquals(listOf("p2"), s.projects.map { it.id })
    }

    @Test fun `creating a kind again adds a new version in front instead of replacing`() {
        var s = AppState(projects = listOf(project))
        s = ProjectLogic.addOutput(s, "p1", out("a", DocKind.PRESENTATION, "erste"))
        s = ProjectLogic.addOutput(s, "p1", out("b", DocKind.PRESENTATION, "zweite"))
        val outputs = ProjectLogic.find(s, "p1")!!.outputs
        assertEquals(listOf("zweite", "erste"), outputs.map { it.text })
        assertNotEquals(outputs[0].id, outputs[1].id)

        s = ProjectLogic.removeOutput(s, "p1", "b")
        assertEquals(listOf("erste"), ProjectLogic.find(s, "p1")!!.outputs.map { it.text })
    }
}
