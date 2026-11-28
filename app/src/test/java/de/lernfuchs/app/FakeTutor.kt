package de.lernfuchs.app

import de.lernfuchs.app.ai.CardDraft
import de.lernfuchs.app.ai.ChatMsg
import de.lernfuchs.app.ai.ExamDraft
import de.lernfuchs.app.ai.Grading
import de.lernfuchs.app.ai.PageResult
import de.lernfuchs.app.ai.QuizDraft
import de.lernfuchs.app.ai.TaskDraft
import de.lernfuchs.app.ai.TaskGrade
import de.lernfuchs.app.ai.Tutor
import de.lernfuchs.app.ai.TutorException
import de.lernfuchs.app.data.AppJson
import de.lernfuchs.app.data.MockExam
import de.lernfuchs.app.data.Profile
import kotlinx.serialization.DeserializationStrategy

/** KI-Attrappe für Tests: feste Antworten, keine Netzwerkzugriffe. */
class FakeTutor : Tutor {
    var fail = false
    var gradedAnswers: List<String> = emptyList()

    /** Alle Prompts, die über [ask] oder [askText] kamen. */
    val prompts = mutableListOf<String>()

    /** Antworten für [ask] (JSON) und [askText] (Text): es gilt der erste Eintrag, dessen Schlüssel im Prompt vorkommt. */
    val canned = linkedMapOf<String, String>()

    private fun cannedFor(prompt: String): String? {
        if (fail) throw TutorException("Keine Verbindung zur KI. Ist das Internet an?")
        prompts += prompt
        return canned.entries.firstOrNull { it.key in prompt }?.value
    }

    override suspend fun <T> ask(
        profile: Profile,
        prompt: String,
        schema: Map<String, Any>,
        serializer: DeserializationStrategy<T>,
        images: List<ByteArray>,
        pdf: ByteArray?,
    ): T = AppJson.decodeFromString(
        serializer,
        cannedFor(prompt) ?: throw TutorException("Attrappe kennt keine Antwort auf: ${prompt.take(80)}"),
    )

    override suspend fun askText(profile: Profile, prompt: String): String = cannedFor(prompt) ?: "Antwort der Attrappe."

    override suspend fun analyzePages(profile: Profile, subject: String, images: List<ByteArray>, note: String) = PageResult(
        title = "Sights of London",
        summary = "Vokabeln rund um Sehenswürdigkeiten.",
        keyPoints = listOf("statue = Statue"),
        cards = listOf(CardDraft("statue", "die Statue"), CardDraft("bridge", "die Brücke")),
        quiz = listOf(QuizDraft("Wie übersetzt man „statue“?", listOf("Statur", "Statue", "Status", "Staat"), 1, "„statue“ heißt „Statue“.")),
    )

    override suspend fun createExam(profile: Profile, subject: String, topics: String, minutes: Int): ExamDraft {
        if (fail) throw TutorException("Keine Verbindung zur KI. Ist das Internet an?")
        return ExamDraft("Probearbeit Brüche", listOf(TaskDraft(1, "Berechne 1/2 + 1/4.", 4), TaskDraft(2, "Kürze 6/8.", 6)))
    }

    override suspend fun gradeExam(profile: Profile, exam: MockExam): Grading {
        gradedAnswers = exam.tasks.map { it.answer }
        return Grading(listOf(TaskGrade(1, 4.0, "Stimmt!"), TaskGrade(2, 99.0, "Fast.")), "Gut gemacht.")
    }

    override suspend fun chat(profile: Profile, history: List<ChatMsg>) = "Das Simple Past bildest du mit -ed."
}
