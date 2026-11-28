package de.lernfuchs.app.ai

import de.lernfuchs.app.data.MockExam
import de.lernfuchs.app.data.Profile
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
}
