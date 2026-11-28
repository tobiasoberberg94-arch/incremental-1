package de.lernfuchs.app.data

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Übungs-Entwurf der KI – wird erst durch [DrumLogic.normalize] zu einer gültigen [DrumPattern]. */
@Serializable
data class DrumDraft(
    val name: String = "",
    val bpm: Int = 80,
    val hihat: String = "",
    val snare: String = "",
    val bass: String = "",
    val tip: String = "",
)

/** Antwort der KI auf fotografierte Noten bzw. auf die Bitte um neue Übungen. */
@Serializable
data class DrumSheet(val explanation: String = "", val patterns: List<DrumDraft> = emptyList())

/** Reine Schlagzeug-Logik: Raster prüfen, Starter-Übungen, Abwandlungen, Zählhilfe, Zeitmaß. */
object DrumLogic {
    const val BAR = 16
    const val MIN_BPM = 40
    const val MAX_BPM = 200
    private const val REST = '-'
    private const val HIT = 'x'

    // ---------- Entwürfe der KI aufräumen ----------

    /** Übersetzt eine frei geschriebene Stimme („X.o.|x---“) in reines x/-; Leerzeichen und Taktstriche fallen weg. */
    fun cleanVoice(raw: String): String = buildString {
        for (c in raw) when {
            c.isWhitespace() || c in "|:‖[]" -> Unit
            c in "xXoO*●#1" -> append(HIT)
            else -> append(REST)
        }
    }

    /**
     * Macht aus einem Entwurf eine gültige Übung: nur x/-, alle Stimmen gleich lang (ein Takt = 16
     * oder zwei Takte = 32 Schritte), Tempo 40–200. Entwürfe ohne einen einzigen Schlag ergeben null.
     */
    fun normalize(draft: DrumDraft, id: String = Logic.newId()): DrumPattern? {
        val voices = listOf(draft.hihat, draft.snare, draft.bass).map(::cleanVoice)
        if (voices.none { HIT in it }) return null
        // Ein paar überzählige Zeichen sind eher ein Tippfehler als ein zweiter Takt.
        val length = if (voices.maxOf { it.length } > BAR + BAR / 2) 2 * BAR else BAR
        val (hihat, snare, bass) = voices.map { it.take(length).padEnd(length, REST) }
        if (HIT !in hihat + snare + bass) return null
        return DrumPattern(
            id = id,
            name = draft.name.trim().replace(Regex("\\s+"), " ").take(60).ifBlank { "Schlagzeug-Übung" },
            bpm = draft.bpm.coerceIn(MIN_BPM, MAX_BPM),
            hihat = hihat, snare = snare, bass = bass,
            tip = draft.tip.trim(),
        )
    }

    /** Normalisiert mehrere Entwürfe und lässt weg, was es (als Raster) schon gibt oder doppelt kommt. */
    fun normalizeAll(drafts: List<DrumDraft>, existing: List<DrumPattern>, limit: Int = 8): List<DrumPattern> {
        val seen = existing.map(::voices).toMutableSet()
        return drafts.mapNotNull { normalize(it) }.filter { seen.add(voices(it)) }.take(limit)
    }

    fun voices(p: DrumPattern): Triple<String, String, String> = Triple(p.hihat, p.snare, p.bass)

    /** Anzahl der Schritte; kaputt gespeicherte Übungen (ungleiche Längen) werden auf die kürzeste Stimme begrenzt. */
    fun steps(p: DrumPattern): Int = minOf(p.hihat.length, p.snare.length, p.bass.length)

    fun changeBpm(bpm: Int, delta: Int): Int = (bpm + delta).coerceIn(MIN_BPM, MAX_BPM)

    // ---------- Starter-Übungen ----------

    private const val BACKBEAT = "----x-------x---"
    private const val EIGHTHS = "x-x-x-x-x-x-x-x-"
    private const val QUARTERS = "x---x---x---x---"

    /** Eingebaute Übungen mit festen Kennungen, damit sie nicht doppelt hinzugefügt werden. */
    val starters: List<DrumPattern> = listOf(
        DrumPattern(
            "starter-viertel", "Viertel-Grundbeat", 70,
            hihat = QUARTERS, snare = BACKBEAT, bass = "x-------x-------",
            tip = "Zähle laut „1 2 3 4“. Hi-Hat auf jede Zahl, Bassdrum auf 1 und 3, Snare auf 2 und 4.",
        ),
        DrumPattern(
            "starter-achtel", "Achtel-Rockbeat", 80,
            hihat = EIGHTHS, snare = BACKBEAT, bass = "x-------x-------",
            tip = "Zähle „1 + 2 + 3 + 4 +“. Die Hi-Hat spielt jede Achtel, Bassdrum auf 1 und 3, Snare auf 2 und 4.",
        ),
        DrumPattern(
            "starter-bass", "Rockbeat mit Extra-Bassdrum", 80,
            hihat = EIGHTHS, snare = BACKBEAT, bass = "x-------x-x-----",
            tip = "Wie der Achtel-Rockbeat, aber die Bassdrum kommt zusätzlich auf „3 +“. Die Hi-Hat läuft ruhig weiter.",
        ),
        DrumPattern(
            "starter-fill", "Rockbeat mit einfachem Fill", 70,
            hihat = EIGHTHS + "x-x-x-x---------",
            snare = BACKBEAT + "----x---x-x-x-x-",
            bass = "x-------x-------" + "x---------------",
            tip = "Erster Takt: Rockbeat. Zweiter Takt: ab der 3 spielst du vier Achtel auf der Snare („3 + 4 +“), " +
                "abwechselnd rechts und links. Danach wieder auf die 1.",
        ),
    )

    /** Starter-Übungen, die in [existing] noch fehlen. */
    fun missingStarters(existing: List<DrumPattern>): List<DrumPattern> =
        starters.filter { s -> existing.none { it.id == s.id } }

    // ---------- Abwandlungen ohne KI ----------

    /** Wendet [change] auf jede Position (0…15) jedes Taktes an. */
    private fun mapBars(voice: String, change: (pos: Int, c: Char) -> Char): String =
        voice.mapIndexed { i, c -> change(i % BAR, c) }.joinToString("")

    private fun hitsAt(voice: String, pos: Int): Boolean =
        voice.indices.filter { it % BAR == pos }.all { voice[it] == HIT }

    private fun addAt(voice: String, pos: Int): String = mapBars(voice) { p, c -> if (p == pos) HIT else c }

    private fun countName(pos: Int): String = "${pos / 4 + 1}" + listOf("", " e", " +", " a")[pos % 4]

    /**
     * Drei Abwandlungen einer Übung: andere Bassdrum, andere Hi-Hat-Unterteilung, zusätzlicher Snare-Schlag.
     * Jede ändert genau eine Stimme und ist deshalb nie gleich dem Original (und nie gleich einer anderen).
     */
    fun variations(p: DrumPattern, newId: () -> String = Logic::newId): List<DrumPattern> {
        val n = steps(p)
        val src = p.copy(hihat = p.hihat.take(n), snare = p.snare.take(n), bass = p.bass.take(n))
        val base = src.name.substringBefore(" – ").trim().ifBlank { "Übung" }

        // 1. Bassdrum: einen Schlag auf einer Achtel ergänzen; ist schon alles voll, auf 1 und 3 ausdünnen.
        val bassPos = listOf(10, 6, 14, 2, 8, 0).firstOrNull { !hitsAt(src.bass, it) }
        val bass = if (bassPos != null) {
            src.copy(
                id = newId(), name = "$base – Bassdrum-Variante", bass = addAt(src.bass, bassPos),
                tip = "Die Bassdrum kommt zusätzlich auf „${countName(bassPos)}“. Übe erst nur Fuß und Hi-Hat, dann mit Snare.",
            )
        } else {
            src.copy(
                id = newId(), name = "$base – Bassdrum-Variante",
                bass = mapBars(src.bass) { pos, _ -> if (pos == 0 || pos == 8) HIT else REST },
                tip = "Die Bassdrum spielt nur noch auf 1 und 3. Achte darauf, dass sie genau mit der Hi-Hat zusammenkommt.",
            )
        }

        // 2. Hi-Hat: Achtel (oder dichter) → Viertel, sonst → Achtel.
        val busy = src.hihat.indices.any { it % 4 != 0 && src.hihat[it] == HIT }
        val hihat = if (busy) {
            src.copy(
                id = newId(), name = "$base – Hi-Hat in Vierteln",
                hihat = mapBars(src.hihat) { pos, c -> if (pos % 4 == 0) c else REST }
                    .let { thin -> if (HIT in thin) thin else mapBars(thin) { pos, _ -> if (pos % 4 == 0) HIT else REST } },
                tip = "Die Hi-Hat spielt nur auf die Zahlen „1 2 3 4“. Zähle die „+“ trotzdem leise mit.",
            )
        } else {
            src.copy(
                id = newId(), name = "$base – Hi-Hat in Achteln",
                // Nach jedem vorhandenen Viertelschlag kommt das „+“ dazu (Lücken, z. B. für ein Fill, bleiben frei).
                hihat = if (HIT !in src.hihat) mapBars(src.hihat) { pos, _ -> if (pos % 2 == 0) HIT else REST }
                else src.hihat.mapIndexed { i, c -> if (i % 4 == 2 && src.hihat[i - 2] == HIT) HIT else c }.joinToString(""),
                tip = "Die Hi-Hat spielt jetzt jede Achtel: „1 + 2 + 3 + 4 +“. Gleichmäßig bleiben, nicht schneller werden.",
            )
        }

        // 3. Snare: ein Zusatzschlag; ist dafür kein Platz mehr, zurück zum einfachen Backbeat auf 2 und 4.
        val snarePos = listOf(14, 6, 10, 15, 7).firstOrNull { !hitsAt(src.snare, it) }
        val snare = if (snarePos != null) {
            src.copy(
                id = newId(), name = "$base – Snare-Zusatzschlag", snare = addAt(src.snare, snarePos),
                tip = "Die Snare bekommt einen zusätzlichen Schlag auf „${countName(snarePos)}“. Spiele ihn etwas leiser als 2 und 4.",
            )
        } else {
            src.copy(
                id = newId(), name = "$base – Snare nur auf 2 und 4",
                snare = mapBars(src.snare) { pos, _ -> if (pos == 4 || pos == 12) HIT else REST },
                tip = "Die Snare spielt nur noch auf 2 und 4 – dafür richtig knackig.",
            )
        }
        return listOf(bass, hihat, snare)
    }

    // ---------- Zählen und Zeit ----------

    /** Zählhilfe für einen Schritt: „1 e + a 2 e + a …“, beginnt in jedem Takt wieder bei 1. */
    fun countLabel(step: Int): String = when (step % 4) {
        0 -> "${(step % BAR) / 4 + 1}"
        1 -> "e"
        2 -> "+"
        else -> "a"
    }

    fun counting(steps: Int): List<String> = List(steps, ::countLabel)

    /** Dauer einer Sechzehntel in Millisekunden (eine Viertel = 60 000 / bpm). */
    fun stepMillis(bpm: Int): Double = 60_000.0 / bpm.coerceIn(MIN_BPM, MAX_BPM) / 4

    /** Schritt, der [elapsedMs] nach dem Start einer Schleife mit [steps] Schritten gerade klingt. */
    fun stepAt(elapsedMs: Double, bpm: Int, steps: Int): Int =
        if (steps <= 0 || elapsedMs < 0) 0 else ((elapsedMs / stepMillis(bpm)).toLong() % steps).toInt()

    // ---------- Aufträge an die KI ----------

    private const val GRID_RULES =
        "Rasterformat: Jede Übung hat drei Stimmen (hihat, snare, bass). Jede Stimme ist eine Zeichenkette, in der " +
            "jedes Zeichen eine Sechzehntelnote ist: \"x\" = Schlag, \"-\" = Pause. Ein 4/4-Takt hat genau 16 Zeichen " +
            "(Zählweise 1 e + a 2 e + a 3 e + a 4 e + a), die Zählzeiten 1, 2, 3, 4 liegen also auf den Zeichen 1, 5, 9, 13 " +
            "und die „+“ auf den Zeichen 3, 7, 11, 15. Erlaubt sind nur 16 Zeichen (ein Takt) oder 32 Zeichen (zwei Takte); " +
            "alle drei Stimmen einer Übung sind gleich lang, keine Leerzeichen, keine Taktstriche. " +
            "Beispiel Achtel-Rockbeat: hihat \"x-x-x-x-x-x-x-x-\", snare \"----x-------x---\", bass \"x-------x-------\". " +
            "\"bpm\" ist ein passendes Übetempo in Vierteln pro Minute (40 bis 200), \"name\" ein kurzer deutscher Name, " +
            "\"tip\" ein kurzer, freundlicher Übetipp auf Deutsch."

    fun sheetPrompt(): String =
        "Auf den Fotos sind Schlagzeugnoten aus der Musik-AG. " +
            "1. Erkläre im Feld \"explanation\" kindgerecht und in einfachen Sätzen, was dort steht: welche Trommel " +
            "oder welches Becken auf welcher Notenlinie steht (Hi-Hat, Snare, Bassdrum), welche Notenwerte vorkommen und " +
            "wie man den Rhythmus laut mitzählt. Kein Markdown. " +
            "2. Übertrage jeden notierten Takt als Raster in \"patterns\" (ein Takt oder zwei zusammengehörige Takte je " +
            "Übung, höchstens 8 Übungen, in der Reihenfolge der Noten). Becken zählen zur Hi-Hat-Stimme; Toms zur Snare-Stimme. " +
            "Triolen oder andere Taktarten passen nicht ins Raster – lass solche Takte weg und sage das in der Erklärung. " +
            GRID_RULES + " " +
            "Wenn die Fotos unleserlich sind oder keine Schlagzeugnoten zeigen: \"patterns\" ist eine leere Liste und " +
            "\"explanation\" sagt freundlich, was auf dem Foto fehlt oder besser werden muss. Rate nicht."

    fun ideasPrompt(p: DrumPattern): String =
        "Erfinde 3 neue Schlagzeug-Übungen passend zu dieser Vorlage aus der Musik-AG. Sie sollen zum Niveau der " +
            "Vorlage passen und von Übung zu Übung nur leicht schwerer werden (zum Beispiel erst eine andere Bassdrum, " +
            "dann ein Snare-Zusatzschlag, dann ein kleines Fill). Keine Übung darf gleich der Vorlage sein. " +
            "Vorlage „${p.name}“, Tempo ${p.bpm}: hihat \"${p.hihat}\", snare \"${p.snare}\", bass \"${p.bass}\". " +
            GRID_RULES + " " +
            "Schreibe in \"explanation\" einen kurzen Satz, was an den neuen Übungen neu ist."
}

/** Erzeugt die Klänge im Code (keine Audiodateien): eine Übung wird zu einem nahtlos wiederholbaren PCM-Puffer. */
object DrumSynth {
    const val RATE = 22_050

    private fun envelope(i: Int, tauSeconds: Double, rate: Int): Double = exp(-i / (tauSeconds * rate))

    /** Hi-Hat: kurzes, helles Rauschen. */
    fun hihat(rate: Int = RATE): FloatArray {
        val rnd = Random(1)
        var last = 0.0
        return FloatArray(rate * 60 / 1000) { i ->
            val noise = rnd.nextDouble(-1.0, 1.0)
            val bright = noise - last // einfacher Hochpass
            last = noise
            (0.22 * bright * envelope(i, 0.012, rate)).toFloat()
        }
    }

    /** Snare: Rauschen plus kurzer Ton. */
    fun snare(rate: Int = RATE): FloatArray {
        val rnd = Random(2)
        return FloatArray(rate * 180 / 1000) { i ->
            val tone = sin(2 * PI * 190 * i / rate) * envelope(i, 0.03, rate)
            val noise = rnd.nextDouble(-1.0, 1.0) * envelope(i, 0.045, rate)
            (0.4 * tone + 0.45 * noise).toFloat()
        }
    }

    /** Bassdrum: tiefer Sinus, der in Tonhöhe und Lautstärke schnell abfällt. */
    fun bass(rate: Int = RATE): FloatArray {
        var phase = 0.0
        return FloatArray(rate * 260 / 1000) { i ->
            val freq = 50 + 80 * envelope(i, 0.03, rate)
            phase += 2 * PI * freq / rate
            (0.9 * sin(phase) * envelope(i, 0.07, rate)).toFloat()
        }
    }

    /** Erstes Sample von Schritt [step] – aus der Gesamtlänge berechnet, damit sich keine Rundungsfehler aufsummieren. */
    fun stepOffset(step: Int, bpm: Int, rate: Int = RATE): Int =
        (step * DrumLogic.stepMillis(bpm) * rate / 1000).roundToInt()

    /** Mischt eine Runde der Übung; Ausklänge am Ende laufen in den Anfang hinein, damit die Schleife nahtlos ist. */
    fun render(p: DrumPattern, rate: Int = RATE): ShortArray {
        val steps = DrumLogic.steps(p)
        val total = stepOffset(steps, p.bpm, rate)
        if (total <= 0) return ShortArray(0)
        val mix = FloatArray(total)
        val sounds = listOf(p.hihat to hihat(rate), p.snare to snare(rate), p.bass to bass(rate))
        for ((voice, sound) in sounds) for (step in 0 until steps) {
            if (voice[step] != 'x') continue
            val at = stepOffset(step, p.bpm, rate)
            for (i in sound.indices) mix[(at + i) % total] += sound[i]
        }
        return ShortArray(total) { (mix[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }
    }
}
