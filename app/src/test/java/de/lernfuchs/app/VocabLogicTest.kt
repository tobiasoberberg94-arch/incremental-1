package de.lernfuchs.app

import de.lernfuchs.app.data.Card
import de.lernfuchs.app.data.Match
import de.lernfuchs.app.data.Vocab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class VocabLogicTest {
    private val monday = LocalDate.of(2026, 11, 30)

    private fun right(expected: String, given: String) = assertEquals("„$given“ für „$expected“", Match.RICHTIG, Vocab.check(expected, given))
    private fun almost(expected: String, given: String) = assertEquals("„$given“ für „$expected“", Match.FAST, Vocab.check(expected, given))
    private fun wrong(expected: String, given: String) = assertEquals("„$given“ für „$expected“", Match.FALSCH, Vocab.check(expected, given))

    private fun card(id: String, subject: String = "Englisch", box: Int = 1, lapses: Int = 0, due: LocalDate = monday.plusDays(3)) =
        Card(id, subject, "front $id", "back $id", box = box, due = due.toString(), reps = 1, lapses = lapses)

    // ---- Antwortvergleich ----

    @Test fun `case, whitespace and punctuation do not matter`() {
        right("die Brücke", "die Brücke")
        right("Brücke", "BRÜCKE")
        right("Brücke", "  brücke  ")
        right("Guten Morgen!", "guten   morgen")
        right("What's up?", "whats up")
        right("How are you?", "How are you")
        right("ice cream", "icecream")
        right("ice-cream", "ice cream")
    }

    @Test fun `empty or blank answers are wrong`() {
        wrong("die Brücke", "")
        wrong("die Brücke", "   ")
        wrong("die Brücke", "?!")
        wrong("die Brücke", "die")
        wrong("", "irgendwas")
        wrong("", "")
    }

    @Test fun `leading articles and particles are ignored on both sides`() {
        right("die Statue", "Statue")
        right("Statue", "die Statue")
        right("die Statue", "eine Statue")
        right("das Haus", "ein Haus")
        right("the bridge", "bridge")
        right("bridge", "a bridge")
        right("an apple", "apple")
        right("to go", "go")
        right("go", "to go")
        // Nur am Anfang: mitten in der Antwort zählt jedes Wort.
        wrong("go to school", "go school")
        right("go to school", "to go to school")
    }

    @Test fun `an article alone stays a valid answer`() {
        right("the", "the")
        right("der, die, das", "die")
        right("der/die/das", "das")
        wrong("der, die, das", "ein")
        wrong("the", "a")
    }

    @Test fun `one of several solutions is enough`() {
        right("Haus, Gebäude", "Gebäude")
        right("Haus; Gebäude", "haus")
        right("house/home", "home")
        right("das Haus / das Gebäude", "Gebäude")
        right("groß, riesig; gewaltig / enorm", "enorm")
        wrong("Haus, Gebäude", "Hütte")
        wrong("house/home", "homework")
    }

    @Test fun `naming several solutions is fine when every one is right`() {
        right("Haus, Gebäude", "Haus, Gebäude")
        right("Haus, Gebäude", "Gebäude / Haus")
        wrong("Haus, Gebäude", "Haus, Auto")
        wrong("Haus, Gebäude", "Auto, Haus")
    }

    @Test fun `a solution containing a comma also matches as a whole`() {
        right("Ja, bitte", "ja bitte")
        right("Yes, please!", "Yes please")
    }

    @Test fun `numbers are not split at comma or slash`() {
        right("3,5", "3,5")
        wrong("3,5", "3")
        wrong("3,5", "5")
        right("1/2", "1/2")
        wrong("1/2", "2")
        right("1789", "1789")
    }

    @Test fun `additions in parentheses are optional`() {
        right("die Bank (Geldinstitut)", "Bank")
        right("die Bank (Geldinstitut)", "die Bank Geldinstitut")
        right("die Bank (Geldinstitut)", "Bank (Geldinstitut)")
        right("(to) run", "run")
        right("(to) run", "to run")
        right("laufen (schnell), rennen", "laufen")
        right("laufen (schnell), rennen", "rennen")
        right("Hund", "Hund (Tier)")
        wrong("die Bank (Geldinstitut)", "Geldinstitut")
        wrong("die Bank (Geldinstitut)", "Sparkasse")
    }

    @Test fun `separators inside parentheses do not create solutions`() {
        right("Haus (groß, alt)", "Haus")
        wrong("Haus (groß, alt)", "alt")
        wrong("Haus (groß, alt)", "groß")
    }

    @Test fun `one typo in a word of five or more letters is almost right`() {
        almost("bridge", "bridde") // ein Buchstabe falsch
        almost("bridge", "bridg") // ein Buchstabe fehlt
        almost("bridge", "bridgee") // ein Buchstabe zu viel
        almost("die Statue", "Statuee")
        almost("Schmetterling", "Schmeterling")
        almost("house, building", "bulding")
        almost("big house", "big hause")
        almost("ice cream", "icecreem")
    }

    @Test fun `two typos or a swapped pair are wrong`() {
        wrong("bridge", "brigde") // Buchstabendreher = Abstand 2
        wrong("bridge", "brid")
        wrong("Schmetterling", "Schmeterlink")
        wrong("big house", "bug hause")
    }

    @Test fun `short words get no typo tolerance`() {
        wrong("Hund", "Hand")
        wrong("der Hund", "der Mund")
        wrong("cat", "cut")
        wrong("to go", "to do")
        wrong("Haus", "Hau")
        wrong("big house", "bug house") // der Tippfehler steckt im kurzen Wort
        almost("Hunde", "Hunda") // genau 5 Buchstaben: ab hier gilt die Toleranz
    }

    @Test fun `numbers get no typo tolerance`() {
        wrong("12345", "12346")
        wrong("Klasse 12345", "Klasse 1234")
    }

    @Test fun `umlauts and sharp s are real letters`() {
        right("Übung", "übung")
        right("die Straße", "STRAßE")
        right("Mädchen", "Mädchen") // zusammengesetztes ä (NFD) wie von manchen Tastaturen
        wrong("Bär", "Bar")
        wrong("Tür", "Tor")
        almost("schön", "schon") // 5 Buchstaben, ein Buchstabe anders
        almost("Mädchen", "Madchen")
        wrong("Äpfel", "Opfer")
    }

    @Test fun `exact match beats almost match across solutions`() {
        right("Hunde, Hunda", "Hunda")
        assertEquals(1, Vocab.levenshtein("haus", "maus"))
        assertEquals(3, Vocab.levenshtein("kitten", "sitting"))
        assertEquals(4, Vocab.levenshtein("", "haus"))
        assertEquals(0, Vocab.levenshtein("gleich", "gleich"))
    }

    // ---- Kartenauswahl ----

    @Test fun `subjects lists only subjects with enough cards`() {
        val cards = listOf(card("a", "Englisch"), card("b", "Latein"), card("c", "Englisch"), card("d", "Englisch"), card("e", "Englisch"))
        assertEquals(listOf("Englisch", "Latein"), Vocab.subjects(cards))
        assertEquals(listOf("Englisch"), Vocab.subjects(cards, min = 4))
        assertTrue(Vocab.subjects(cards, min = 5).isEmpty())
        assertTrue(Vocab.subjects(emptyList()).isEmpty())
    }

    @Test fun `quiz asks weak cards first - lapses, then low box, then due`() {
        val cards = listOf(
            card("fest", box = 5),
            card("faellig", box = 2, due = monday),
            card("spaeter", box = 2, due = monday.plusDays(5)),
            card("wackelig", box = 1),
            card("fehler1", box = 4, lapses = 1),
            card("fehler3", box = 6, lapses = 3),
        )
        repeat(5) { seed ->
            val picked = Vocab.quizCards(cards.shuffled(Random(seed)), null, monday, Random(seed))
            assertEquals(listOf("fehler3", "fehler1", "wackelig", "faellig", "spaeter", "fest"), picked.map { it.id })
        }
    }

    @Test fun `quiz takes at most ten cards and keeps the weakest`() {
        val cards = (1..25).map { card("c$it", lapses = it) }
        val picked = Vocab.quizCards(cards, null, monday, Random(1))
        assertEquals((25 downTo 16).map { "c$it" }, picked.map { it.id })
        assertEquals(3, Vocab.quizCards(cards, null, monday, Random(1), limit = 3).size)
    }

    @Test fun `quiz filters by subject and null means all`() {
        val cards = listOf(card("e1"), card("l1", "Latein"), card("e2"), card("l2", "Latein"))
        assertEquals(setOf("l1", "l2"), Vocab.quizCards(cards, "Latein", monday, Random(1)).map { it.id }.toSet())
        assertEquals(4, Vocab.quizCards(cards, null, monday, Random(1)).size)
        assertTrue(Vocab.quizCards(cards, "Physik", monday, Random(1)).isEmpty())
        assertTrue(Vocab.quizCards(emptyList(), null, monday, Random(1)).isEmpty())
    }

    @Test fun `equally weak quiz cards are shuffled deterministically`() {
        val cards = (1..10).map { card("c$it") }
        val a = Vocab.quizCards(cards, null, monday, Random(7)).map { it.id }
        assertEquals(a, Vocab.quizCards(cards, null, monday, Random(7)).map { it.id })
        assertEquals(cards.map { it.id }.toSet(), a.toSet())
        assertTrue((1..20).any { Vocab.quizCards(cards, null, monday, Random(it)).map { c -> c.id } != a })
    }

    @Test fun `vocab test picks up to ten random cards of one subject`() {
        val cards = (1..30).map { card("e$it") } + (1..5).map { card("l$it", "Latein") }
        val picked = Vocab.testCards(cards, "Englisch", Random(42))
        assertEquals(10, picked.size)
        assertEquals(10, picked.map { it.id }.distinct().size)
        assertTrue(picked.all { it.subject == "Englisch" })
        assertEquals(picked, Vocab.testCards(cards, "Englisch", Random(42)))
        assertNotEquals(picked, Vocab.testCards(cards, "Englisch", Random(43)))
        assertNotEquals(cards.take(10), picked)

        val latin = Vocab.testCards(cards, "Latein", Random(42))
        assertEquals((1..5).map { "l$it" }.toSet(), latin.map { it.id }.toSet())
        assertTrue(Vocab.testCards(cards, "Physik", Random(42)).isEmpty())
    }

    @Test fun `cheer fits the result`() {
        val all = Vocab.cheer(4, 4)
        val half = Vocab.cheer(2, 4)
        val few = Vocab.cheer(1, 4)
        assertEquals(3, setOf(all, half, few).size)
        assertTrue(Vocab.cheer(0, 0).isNotBlank())
    }
}
