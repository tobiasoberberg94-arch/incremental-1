package de.lernfuchs.app.ai

import android.util.Base64
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.Base64PdfSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.DocumentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import de.lernfuchs.app.data.AppJson
import de.lernfuchs.app.data.MockExam
import de.lernfuchs.app.data.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import java.time.Duration

/** Tutor auf Basis der Claude API (offizielles Anthropic-Java-SDK). */
class ClaudeTutor(private val apiKey: () -> String, private val model: () -> String) : Tutor {
    private var cached: Pair<String, AnthropicClient>? = null

    @Synchronized
    private fun client(): AnthropicClient {
        val key = apiKey()
        if (key.isBlank()) throw TutorException("Es ist noch kein API-Schlüssel hinterlegt. Bitte im Elternbereich eintragen.")
        cached?.let { (k, c) -> if (k == key) return c }
        return AnthropicOkHttpClient.builder().apiKey(key).timeout(Duration.ofMinutes(5)).build()
            .also { cached = key to it }
    }

    private fun persona(p: Profile) = """
        Du bist „Lernfuchs“, ein geduldiger, ermutigender Nachhilfelehrer für ${p.childName.ifBlank { "ein Kind" }} (${p.schoolType}, Klasse ${p.grade}, Deutschland).
        Du sprichst Deutsch, duzt das Kind und erklärst altersgerecht, kurz und konkret – am liebsten an einem Beispiel.
        Du bleibst bei Schule und Lernen. Bei anderen Themen lenkst du freundlich zum Lernen zurück.
        Du verrätst Lösungen nicht einfach, sondern hilfst beim Selberdenken – außer das Kind bittet ausdrücklich um die Lösung zum Kontrollieren.
    """.trimIndent()

    override suspend fun analyzePages(profile: Profile, subject: String, images: List<ByteArray>, note: String): PageResult {
        val prompt =
            """
            Das sind Fotos von Schulbuch- oder Heftseiten aus dem Fach $subject, die heute im Unterricht dran waren.
            ${if (note.isNotBlank()) "Hinweis vom Kind: $note" else ""}
            Erstelle daraus Lernmaterial:
            - title: kurzes Thema der Seiten.
            - summary: 2–4 Sätze, was man hier lernen soll, in eigenen Worten.
            - key_points: die 3–6 wichtigsten Merksätze.
            - cards: 8–15 Karteikarten (front = Frage/Vokabel/Aufgabe, back = knappe Antwort). Bei Vokabeln je Karte eine Vokabel.
            - quiz: 3–5 Multiple-Choice-Fragen mit genau 4 Antwortmöglichkeiten, correct_index (0–3) und einer kurzen Erklärung, warum die richtige Antwort stimmt.
            Formuliere alles selbst; schreibe keine längeren Passagen wörtlich aus dem Buch ab.
            Wenn die Fotos unleserlich sind oder nichts mit Schule zu tun haben, gib leere Listen zurück und erkläre das in summary.
            """.trimIndent()
        return ask(profile, prompt, PAGE_SCHEMA, PageResult.serializer(), images)
    }

    override suspend fun createExam(profile: Profile, subject: String, topics: String, minutes: Int): ExamDraft =
        ask(
            profile,
                    """
                    Erstelle eine Probe-Klassenarbeit im Fach $subject für ${profile.schoolType}, Klasse ${profile.grade}.
                    Bearbeitungszeit: $minutes Minuten. Die Antworten werden am Handy getippt – stelle also nur Aufgaben, die man als Text beantworten kann (keine Zeichnungen).
                    Stoff, der dran war:
                    ${topics.ifBlank { "(kein Stoff hinterlegt – orientiere dich am üblichen Lehrplan dieser Klassenstufe)" }}
                    Gib 4–7 Aufgaben mit steigender Schwierigkeit (Wiedergeben, Anwenden, Transfer) und Punkten je Aufgabe zurück.
                    """.trimIndent(),
            EXAM_SCHEMA,
            ExamDraft.serializer(),
        )

    override suspend fun gradeExam(profile: Profile, exam: MockExam): Grading =
        ask(
            profile,
                    buildString {
                        appendLine("Korrigiere diese Probe-Klassenarbeit (${exam.subject}, ${profile.schoolType} Klasse ${profile.grade}) fair wie eine Lehrkraft.")
                        appendLine("Vergib je Aufgabe Punkte (halbe Punkte erlaubt, höchstens die Maximalpunktzahl) und ein kurzes, ermutigendes Feedback mit der richtigen Lösung, falls etwas fehlt.")
                        appendLine("overall_feedback: 2–3 Sätze – was lief gut, was sollte bis zur echten Arbeit noch geübt werden.")
                        exam.tasks.forEach {
                            appendLine("\nAufgabe ${it.number} (${it.points} Punkte): ${it.text}")
                            appendLine("Antwort des Kindes: ${it.answer.ifBlank { "(keine Antwort)" }}")
                        }
                    },
            GRADING_SCHEMA,
            Grading.serializer(),
        )

    override suspend fun chat(profile: Profile, history: List<ChatMsg>): String {
        val params = MessageCreateParams.builder()
            .model(model())
            .maxTokens(8000L)
            .system(persona(profile) + "\nAntworte in höchstens ein paar kurzen Absätzen, ohne Markdown-Formatierung.")
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
            .apply { history.forEach { if (it.fromChild) addUserMessage(it.text) else addAssistantMessage(it.text) } }
            .build()
        return send(params)
    }

    /** Längere freie Texte (Dokumente, Coaching) – ohne die Kürze-Vorgabe des Chats. */
    override suspend fun askText(profile: Profile, prompt: String): String = send(
        MessageCreateParams.builder()
            .model(model())
            .maxTokens(16000L)
            .system(persona(profile) + "\nSchreibe ohne Markdown-Formatierung. Wenn ein Dokument verlangt ist, liefere es vollständig.")
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
            .addUserMessage(prompt)
            .build()
    )

    override suspend fun <T> ask(
        profile: Profile,
        prompt: String,
        schema: Map<String, Any>,
        serializer: DeserializationStrategy<T>,
        images: List<ByteArray>,
        pdf: ByteArray?,
    ): T {
        val document = listOfNotNull(pdf).map { bytes ->
            ContentBlockParam.ofDocument(
                DocumentBlockParam.builder()
                    .source(Base64PdfSource.builder().data(Base64.encodeToString(bytes, Base64.NO_WRAP)).build())
                    .build()
            )
        }
        val blocks = document + images.map { jpeg ->
            ContentBlockParam.ofImage(
                ImageBlockParam.builder().source(
                    Base64ImageSource.builder()
                        .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                        .data(Base64.encodeToString(jpeg, Base64.NO_WRAP))
                        .build()
                ).build()
            )
        } + ContentBlockParam.ofText(TextBlockParam.builder().text(prompt).build())
        val format = JsonOutputFormat.builder()
            .schema(JsonOutputFormat.Schema.builder().additionalProperties(schema.mapValues { JsonValue.from(it.value) }).build())
            .build()
        val params = MessageCreateParams.builder()
            .model(model())
            .maxTokens(16000L)
            .system(persona(profile))
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).format(format).build())
            .addUserMessageOfContentBlockParams(blocks)
            .build()
        val json = send(params)
        return try {
            AppJson.decodeFromString(serializer, json)
        } catch (e: SerializationException) {
            throw TutorException("Die Antwort der KI war unvollständig. Bitte noch einmal versuchen.", e)
        }
    }

    private suspend fun send(params: MessageCreateParams): String = withContext(Dispatchers.IO) {
        val message: Message = try {
            client().messages().create(params)
        } catch (e: UnauthorizedException) {
            throw TutorException("Der API-Schlüssel ist ungültig. Bitte im Elternbereich prüfen.", e)
        } catch (e: PermissionDeniedException) {
            throw TutorException("Der API-Schlüssel darf dieses Modell nicht nutzen. Bitte im Elternbereich prüfen.", e)
        } catch (e: RateLimitException) {
            throw TutorException("Gerade sind zu viele Anfragen unterwegs. Bitte in einer Minute noch einmal versuchen.", e)
        } catch (e: AnthropicServiceException) {
            throw TutorException("Die KI hat einen Fehler gemeldet (${e.statusCode()}). Bitte später noch einmal versuchen.", e)
        } catch (e: AnthropicIoException) {
            throw TutorException("Keine Verbindung zur KI. Ist das Internet an?", e)
        }
        val stop = message.stopReason().orElse(null)
        if (stop == StopReason.REFUSAL) throw TutorException("Dabei kann der Lernfuchs leider nicht helfen.")
        if (stop == StopReason.MAX_TOKENS) throw TutorException("Die Antwort wurde zu lang. Bitte mit weniger Seiten noch einmal versuchen.")
        message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("").trim()
            .ifEmpty { throw TutorException("Die KI hat nichts geantwortet. Bitte noch einmal versuchen.") }
    }

    private companion object {
        val str = Schema.str
        val int = Schema.int
        val num = Schema.num
        fun obj(vararg props: Pair<String, Any>) = Schema.obj(*props)
        fun arr(items: Map<String, Any>) = Schema.arr(items)

        val PAGE_SCHEMA = obj(
            "title" to str,
            "summary" to str,
            "key_points" to arr(str),
            "cards" to arr(obj("front" to str, "back" to str)),
            "quiz" to arr(obj("question" to str, "options" to arr(str), "correct_index" to int, "explanation" to str)),
        )
        val EXAM_SCHEMA = obj("title" to str, "tasks" to arr(obj("number" to int, "text" to str, "points" to int)))
        val GRADING_SCHEMA = obj(
            "results" to arr(obj("number" to int, "points" to num, "feedback" to str)),
            "overall_feedback" to str,
        )
    }
}
