package de.lernfuchs.app.ai

import de.lernfuchs.app.data.MockExam
import de.lernfuchs.app.data.Profile
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Fehler mit einer Meldung, die man einem Kind bzw. den Eltern direkt zeigen kann. */
class TutorException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Serializable
data class PageResult(
    val title: String,
    val summary: String,
    @SerialName("key_points") val keyPoints: List<String> = emptyList(),
    val cards: List<CardDraft> = emptyList(),
    val quiz: List<QuizDraft> = emptyList(),
)

@Serializable
data class CardDraft(val front: String, val back: String)

@Serializable
data class QuizDraft(
    val question: String,
    val options: List<String>,
    @SerialName("correct_index") val correctIndex: Int,
    val explanation: String = "",
)

@Serializable
data class ExamDraft(val title: String, val tasks: List<TaskDraft>)

@Serializable
data class TaskDraft(val number: Int, val text: String, val points: Int)

@Serializable
data class Grading(
    val results: List<TaskGrade>,
    @SerialName("overall_feedback") val overallFeedback: String = "",
)

@Serializable
data class TaskGrade(val number: Int, val points: Double, val feedback: String = "")

data class ChatMsg(val fromChild: Boolean, val text: String)

/** Alles, wofür die App eine KI braucht. In Tests durch eine Attrappe ersetzbar. */
interface Tutor {
    /** Liest fotografierte Buch-/Heftseiten (JPEG) und macht daraus Lernstoff. */
    suspend fun analyzePages(profile: Profile, subject: String, images: List<ByteArray>, note: String): PageResult

    suspend fun createExam(profile: Profile, subject: String, topics: String, minutes: Int): ExamDraft

    suspend fun gradeExam(profile: Profile, exam: MockExam): Grading

    suspend fun chat(profile: Profile, history: List<ChatMsg>): String

    /**
     * Allgemeine Anfrage mit strukturierter Antwort: Die KI antwortet als JSON nach [schema]
     * (siehe [Schema]), das mit [serializer] gelesen wird. [images] sind optionale JPEG-Fotos,
     * [pdf] ein optionales PDF-Dokument.
     */
    suspend fun <T> ask(
        profile: Profile,
        prompt: String,
        schema: Map<String, Any>,
        serializer: DeserializationStrategy<T>,
        images: List<ByteArray> = emptyList(),
        pdf: ByteArray? = null,
    ): T

    /** Allgemeine Anfrage mit freier Textantwort (ohne Markdown). */
    suspend fun askText(profile: Profile, prompt: String): String = chat(profile, listOf(ChatMsg(true, prompt)))
}

/** Bausteine für JSON-Schemas strukturierter Antworten. Objekte erlauben keine Zusatzfelder, alle Felder sind Pflicht. */
object Schema {
    val str = mapOf<String, Any>("type" to "string")
    val int = mapOf<String, Any>("type" to "integer")
    val num = mapOf<String, Any>("type" to "number")
    val bool = mapOf<String, Any>("type" to "boolean")

    fun obj(vararg props: Pair<String, Any>): Map<String, Any> = mapOf(
        "type" to "object",
        "properties" to mapOf(*props),
        "required" to props.map { it.first },
        "additionalProperties" to false,
    )

    fun arr(items: Map<String, Any>): Map<String, Any> = mapOf("type" to "array", "items" to items)
}
