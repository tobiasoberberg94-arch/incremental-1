package de.lernfuchs.app

import de.lernfuchs.app.data.DrumDraft
import de.lernfuchs.app.data.DrumLogic
import de.lernfuchs.app.data.DrumPattern
import de.lernfuchs.app.data.DrumSynth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DrumLogicTest {
    private val rock = DrumLogic.starters.first { it.id == "starter-achtel" }

    private fun assertValid(p: DrumPattern) {
        assertTrue("${p.name}: Länge ${p.hihat.length}", p.hihat.length == 16 || p.hihat.length == 32)
        assertEquals(p.name, p.hihat.length, p.snare.length)
        assertEquals(p.name, p.hihat.length, p.bass.length)
        assertTrue(p.name, (p.hihat + p.snare + p.bass).all { it == 'x' || it == '-' })
        assertTrue(p.name, 'x' in p.hihat + p.snare + p.bass)
        assertTrue(p.name, p.bpm in 40..200)
        assertTrue(p.name.isNotBlank())
    }

    // ---------- normalize ----------

    @Test fun `normalize translates sloppy notation into the grid`() {
        val p = DrumLogic.normalize(
            DrumDraft(
                "  Mein   Beat ", 90, hihat = "X.X.|X.X.|X.X.|X.X.", snare = "- - - - o - - -   - - - - O - - -",
                bass = "x_______*", tip = " Locker bleiben. ",
            ),
            id = "a",
        )!!
        assertEquals("a", p.id)
        assertEquals("Mein Beat", p.name)
        assertEquals(90, p.bpm)
        assertEquals("x-x-x-x-x-x-x-x-", p.hihat)
        assertEquals("----x-------x---", p.snare)
        assertEquals("x-------x-------", p.bass) // zu kurze Stimme wird mit Pausen aufgefüllt
        assertEquals("Locker bleiben.", p.tip)
        assertValid(p)
    }

    @Test fun `normalize keeps two bars and pads the shorter voices`() {
        val p = DrumLogic.normalize(DrumDraft("Zwei Takte", 80, "x-x-x-x-x-x-x-x-x-x-x-x-x-x-x-x-", "----x-------x---", "x"))!!
        assertEquals(32, p.hihat.length)
        assertEquals("----x-------x---" + "-".repeat(16), p.snare)
        assertEquals("x" + "-".repeat(31), p.bass)
        assertValid(p)
    }

    @Test fun `normalize cuts overlong voices`() {
        val long = DrumLogic.normalize(DrumDraft("Lang", 80, "x-".repeat(40), "", ""))!!
        assertEquals("x-".repeat(16), long.hihat)
        // Ein, zwei überzählige Zeichen machen noch keinen zweiten Takt.
        val slip = DrumLogic.normalize(DrumDraft("Vertippt", 80, "x-x-x-x-x-x-x-x-x-", "----x-------x---", "x-------x-------"))!!
        assertEquals("x-x-x-x-x-x-x-x-", slip.hihat)
        assertValid(long)
        assertValid(slip)
    }

    @Test fun `normalize clamps the tempo and names nameless drafts`() {
        assertEquals(40, DrumLogic.normalize(DrumDraft("a", -5, "x", "", ""))!!.bpm)
        assertEquals(40, DrumLogic.normalize(DrumDraft("a", 0, "x", "", ""))!!.bpm)
        assertEquals(200, DrumLogic.normalize(DrumDraft("a", 999, "x", "", ""))!!.bpm)
        assertEquals("Schlagzeug-Übung", DrumLogic.normalize(DrumDraft("   ", 80, "x", "", ""))!!.name)
        assertEquals(60, DrumLogic.normalize(DrumDraft("n".repeat(200), 80, "x", "", ""))!!.name.length)
    }

    @Test fun `normalize rejects drafts without a single hit`() {
        assertNull(DrumLogic.normalize(DrumDraft("Leer", 80, "", "", "")))
        assertNull(DrumLogic.normalize(DrumDraft("Pausen", 80, "----------------", "................", "| | |")))
        assertNull(DrumLogic.normalize(DrumDraft("Unsinn", 80, "keine ahnung", "???", "")))
        // Der einzige Schlag läge hinter dem Ende des Rasters.
        assertNull(DrumLogic.normalize(DrumDraft("Zu spät", 80, "-".repeat(40) + "x", "", "")))
    }

    @Test fun `unknown characters count as rests and keep the alignment`() {
        assertEquals("x---x" + "-".repeat(11), DrumLogic.normalize(DrumDraft("a", 80, "x-?-x", "", ""))!!.hihat)
        assertEquals("x-x-", DrumLogic.cleanVoice("X . |o -"))
    }

    @Test fun `normalizeAll drops invalid and duplicate drafts and respects the limit`() {
        val drafts = listOf(
            DrumDraft("Wie der Rockbeat", 80, rock.hihat, rock.snare, rock.bass),
            DrumDraft("Leer", 80, "", "", ""),
            DrumDraft("Neu", 80, "x---x---x---x---", "----x-------x---", "x-x-----x-------"),
            DrumDraft("Neu doppelt", 100, "x---x---x---x---", "----x-------x---", "x-x-----x-------"),
            DrumDraft("Auch neu", 80, "x---x---x---x---", "----x-------x---", "x-------x-x-----"),
        )
        val out = DrumLogic.normalizeAll(drafts, existing = listOf(rock))
        assertEquals(listOf("Neu", "Auch neu"), out.map { it.name })
        assertEquals(2, out.map { it.id }.toSet().size)
        assertEquals(listOf("Neu"), DrumLogic.normalizeAll(drafts, listOf(rock), limit = 1).map { it.name })
    }

    // ---------- Starter ----------

    @Test fun `starter patterns are valid and musically right`() {
        assertEquals(4, DrumLogic.starters.size)
        DrumLogic.starters.forEach(::assertValid)
        assertEquals(4, DrumLogic.starters.map { it.id }.toSet().size)
        assertEquals(4, DrumLogic.starters.map { DrumLogic.voices(it) }.toSet().size)
        DrumLogic.starters.forEach { assertTrue(it.name, it.tip.isNotBlank()) }

        fun hits(voice: String) = voice.indices.filter { voice[it] == 'x' }
        val quarter = DrumLogic.starters[0]
        assertEquals(listOf(0, 4, 8, 12), hits(quarter.hihat)) // 1 2 3 4
        assertEquals(listOf(4, 12), hits(quarter.snare))       // 2 und 4
        assertEquals(listOf(0, 8), hits(quarter.bass))         // 1 und 3
        assertEquals(listOf(0, 2, 4, 6, 8, 10, 12, 14), hits(rock.hihat))
        assertEquals(listOf(4, 12), hits(rock.snare))
        assertEquals(listOf(0, 8), hits(rock.bass))
        assertEquals(listOf(0, 8, 10), hits(DrumLogic.starters[2].bass)) // zusätzlich „3 +“
        val fill = DrumLogic.starters[3]
        assertEquals(32, fill.hihat.length)
        assertEquals(listOf(4, 12, 20, 24, 26, 28, 30), hits(fill.snare)) // Fill: „3 + 4 +“ im zweiten Takt
        // Während des Fills schweigt die Hi-Hat.
        assertTrue(hits(fill.hihat).none { it >= 24 })
    }

    @Test fun `missing starters are only those not yet stored`() {
        assertEquals(DrumLogic.starters, DrumLogic.missingStarters(emptyList()))
        assertEquals(3, DrumLogic.missingStarters(listOf(rock)).size)
        assertTrue(DrumLogic.missingStarters(DrumLogic.starters).isEmpty())
    }

    // ---------- Abwandlungen ----------

    private val oddOnes = listOf(
        DrumPattern("full", "Alles voll", 120, "x".repeat(16), "x".repeat(16), "x".repeat(16)),
        DrumPattern("bass", "Nur Bass", 60, "-".repeat(16), "-".repeat(16), "x---------------"),
        DrumPattern("off", "Offbeat", 60, "--x---x---x---x-", "----x-------x---", "x-------x-------"),
        DrumPattern("two", "Zwei Takte voll", 90, "x".repeat(32), "x".repeat(32), "x".repeat(32)),
        DrumPattern("half", "Halb voll", 90, "x".repeat(16) + "-".repeat(16), "x".repeat(16) + "-".repeat(16), "x".repeat(16) + "-".repeat(16)),
    )

    @Test fun `variations are valid, new and different from each other`() {
        var n = 0
        (DrumLogic.starters + oddOnes).forEach { p ->
            val vars = DrumLogic.variations(p) { "v${n++}" }
            assertEquals(p.name, 3, vars.size)
            vars.forEach { v ->
                assertValid(v)
                assertEquals(p.hihat.length, v.hihat.length)
                assertEquals(p.bpm, v.bpm)
                assertNotEquals(p.name, DrumLogic.voices(p), DrumLogic.voices(v))
                assertNotEquals(p.id, v.id)
                assertNotEquals(p.name, v.name)
                assertTrue(v.name, v.name.startsWith(p.name))
                assertTrue(v.name, v.tip.isNotBlank())
            }
            assertEquals(p.name, 3, vars.map { DrumLogic.voices(it) }.toSet().size)
            assertEquals(p.name, 3, vars.map { it.name }.toSet().size)
            assertEquals(p.name, 3, vars.map { it.id }.toSet().size)
        }
    }

    @Test fun `variations of the rock beat change one voice each`() {
        val (bass, hihat, snare) = DrumLogic.variations(rock)
        assertEquals("Achtel-Rockbeat – Bassdrum-Variante", bass.name)
        assertEquals("x-------x-x-----", bass.bass)
        assertEquals(rock.hihat, bass.hihat)
        assertEquals(rock.snare, bass.snare)
        assertTrue(bass.tip, "„3 +“" in bass.tip)

        assertEquals("Achtel-Rockbeat – Hi-Hat in Vierteln", hihat.name)
        assertEquals("x---x---x---x---", hihat.hihat)
        assertEquals(rock.bass, hihat.bass)
        assertEquals(rock.snare, hihat.snare)

        assertEquals("Achtel-Rockbeat – Snare-Zusatzschlag", snare.name)
        assertEquals("----x-------x-x-", snare.snare)
        assertTrue(snare.tip, "„4 +“" in snare.tip)
    }

    @Test fun `quarter hi-hat becomes eighths and variation names do not pile up`() {
        val quarter = DrumLogic.starters[0]
        val hihat = DrumLogic.variations(quarter)[1]
        assertEquals("Viertel-Grundbeat – Hi-Hat in Achteln", hihat.name)
        assertEquals("x-x-x-x-x-x-x-x-", hihat.hihat)
        assertEquals("Viertel-Grundbeat – Bassdrum-Variante", DrumLogic.variations(hihat)[0].name)
    }

    @Test fun `hi-hat variation leaves the fill free`() {
        val fill = DrumLogic.starters[3]
        val thin = DrumLogic.variations(fill)[1]
        assertEquals("x---x---x---x---" + "x---x-----------", thin.hihat)
        val back = DrumLogic.variations(thin)[1]
        assertEquals(fill.hihat, back.hihat)
    }

    @Test fun `variations cope with broken stored patterns`() {
        val broken = DrumPattern("b", "", 80, "x-x-x-x-x-x-x-x-", "----x---", "x")
        val vars = DrumLogic.variations(broken)
        assertEquals(3, vars.size)
        vars.forEach { assertEquals(setOf(1), setOf(it.hihat.length, it.snare.length, it.bass.length)) }
        assertEquals(1, DrumLogic.steps(broken))
        assertEquals(0, DrumLogic.steps(DrumPattern("e", "e", 80, "", "", "")))
        assertEquals(3, DrumLogic.variations(DrumPattern("e", "e", 80, "", "", "")).size)
    }

    // ---------- Zählen und Zeit ----------

    @Test fun `counting restarts in every bar`() {
        val one = "1 e + a 2 e + a 3 e + a 4 e + a".split(" ")
        assertEquals(one, DrumLogic.counting(16))
        assertEquals(one + one, DrumLogic.counting(32))
        assertEquals("3", DrumLogic.countLabel(8))
        assertEquals("+", DrumLogic.countLabel(30))
        assertTrue(DrumLogic.counting(0).isEmpty())
    }

    @Test fun `step duration follows the tempo`() {
        assertEquals(250.0, DrumLogic.stepMillis(60), 1e-9) // Viertel = 1 s
        assertEquals(125.0, DrumLogic.stepMillis(120), 1e-9)
        assertEquals(187.5, DrumLogic.stepMillis(80), 1e-9)
        assertEquals(75.0, DrumLogic.stepMillis(200), 1e-9)
        assertEquals(DrumLogic.stepMillis(40), DrumLogic.stepMillis(0), 1e-9) // nie durch null teilen
        assertEquals(DrumLogic.stepMillis(200), DrumLogic.stepMillis(5000), 1e-9)
    }

    @Test fun `current step is derived from the elapsed time and wraps around`() {
        assertEquals(0, DrumLogic.stepAt(0.0, 120, 16))
        assertEquals(0, DrumLogic.stepAt(124.9, 120, 16))
        assertEquals(1, DrumLogic.stepAt(125.0, 120, 16))
        assertEquals(15, DrumLogic.stepAt(1999.0, 120, 16))
        assertEquals(0, DrumLogic.stepAt(2000.0, 120, 16))
        // Auch nach einer Stunde stimmt der Schritt noch exakt (kein Aufsummieren).
        assertEquals(3, DrumLogic.stepAt(3_600_000.0 + 3 * 125.0 + 1, 120, 16))
        assertEquals(0, DrumLogic.stepAt(-5.0, 120, 16))
        assertEquals(0, DrumLogic.stepAt(500.0, 120, 0))
    }

    @Test fun `tempo changes stay within limits`() {
        assertEquals(85, DrumLogic.changeBpm(80, 5))
        assertEquals(75, DrumLogic.changeBpm(80, -5))
        assertEquals(40, DrumLogic.changeBpm(42, -5))
        assertEquals(200, DrumLogic.changeBpm(198, 5))
    }

    // ---------- Aufträge an die KI ----------

    @Test fun `prompts explain the grid format`() {
        val sheet = DrumLogic.sheetPrompt()
        listOf("16 Zeichen", "Sechzehntel", "\"x\" = Schlag", "\"-\" = Pause", "explanation", "patterns", "leere Liste", "mitzählt").forEach {
            assertTrue(it, it in sheet)
        }
        val ideas = DrumLogic.ideasPrompt(rock)
        listOf("3 neue Schlagzeug-Übungen", rock.name, rock.hihat, rock.snare, rock.bass, "Tempo 80", "16 Zeichen").forEach {
            assertTrue(it, it in ideas)
        }
    }

    // ---------- Klang ----------

    @Test fun `rendered loop has the exact length of the pattern`() {
        // 16 Sechzehntel bei Tempo 60 = 4 Sekunden.
        assertEquals(4 * DrumSynth.RATE, DrumSynth.render(rock.copy(bpm = 60)).size)
        assertEquals(DrumSynth.RATE * 60 * 4 / 80, DrumSynth.render(rock).size)
        assertEquals(2 * DrumSynth.render(rock).size, DrumSynth.render(DrumLogic.starters[3].copy(bpm = 80)).size)
        assertEquals(0, DrumSynth.render(DrumPattern("e", "e", 80, "", "", "")).size)
        // Schrittgrenzen werden aus der Gesamtzeit gerechnet: kein Rundungsfehler summiert sich auf.
        assertEquals(DrumSynth.RATE * 60 * 4 / 70, DrumSynth.stepOffset(16, 70))
        assertTrue(abs(DrumSynth.stepOffset(7, 70) - 7 * DrumSynth.RATE * 60.0 / 70 / 4) <= 0.5)
    }

    @Test fun `hits sound and rests stay silent`() {
        val p = DrumPattern("p", "p", 60, "----------------", "----x-----------", "x---------------")
        val pcm = DrumSynth.render(p)
        fun peak(step: Int, ms: Int = 50): Int {
            val from = DrumSynth.stepOffset(step, 60)
            return (from until from + DrumSynth.RATE * ms / 1000).maxOf { abs(pcm[it].toInt()) }
        }
        assertTrue(peak(0) > 8000) // Bassdrum
        assertTrue(peak(4) > 8000) // Snare
        assertEquals(0, peak(8))   // Pause, alles ist ausgeklungen
        assertEquals(0, peak(12))
        assertFalse(pcm.all { it == 0.toShort() })
        // Gleiche Übung → gleicher Klang (fester Zufall für das Rauschen).
        assertTrue(pcm.contentEquals(DrumSynth.render(p)))
    }

    @Test fun `tail of the last hit wraps into the loop start and loud mixes are clipped`() {
        val last = DrumPattern("l", "l", 200, "----------------", "----------------", "---------------x")
        val pcm = DrumSynth.render(last)
        assertTrue((0 until 500).maxOf { abs(pcm[it].toInt()) } > 500)
        val loud = DrumSynth.render(DrumPattern("f", "f", 200, "x".repeat(16), "x".repeat(16), "x".repeat(16)))
        assertTrue(loud.any { abs(it.toInt()) > 20000 })
    }

    @Test fun `single sounds are short and fade out`() {
        listOf(DrumSynth.hihat(), DrumSynth.snare(), DrumSynth.bass()).forEach { s ->
            assertTrue(s.size <= DrumSynth.RATE * 3 / 10)
            assertTrue(s.maxOf { abs(it) } <= 1f)
            assertTrue(s.take(s.size / 4).maxOf { abs(it) } > 0.1f)
            assertTrue(s.takeLast(s.size / 10).maxOf { abs(it) } < 0.05f)
        }
    }
}
