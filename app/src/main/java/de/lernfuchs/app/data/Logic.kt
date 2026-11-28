package de.lernfuchs.app.data

import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Reine Lernlogik ohne Android – dadurch komplett per Unit-Test prüfbar. */
object Logic {
    /** Tage bis zur nächsten Wiederholung je Leitner-Fach. */
    val INTERVALS = intArrayOf(0, 1, 2, 4, 8, 16, 32)

    fun newId(): String = UUID.randomUUID().toString().take(12)

    fun schoolYear(today: LocalDate): String {
        val start = if (today.monthValue >= 8) today.year else today.year - 1
        return "$start/${(start + 1) % 100}"
    }

    fun todaySubjects(state: AppState, today: LocalDate): List<String> =
        state.timetable[today.dayOfWeek.value].orEmpty()

    /** Alle Fächer, die irgendwo vorkommen – Stundenplan zuerst, dann Standardliste. */
    fun knownSubjects(state: AppState): List<String> =
        (state.timetable.toSortedMap().values.flatten() + state.cards.map { it.subject } + DEFAULT_SUBJECTS).distinct()

    fun nextExam(state: AppState, today: LocalDate): Exam? =
        state.exams.filter { it.date >= today.toString() }.minByOrNull { it.date }

    fun daysUntil(date: String, today: LocalDate): Long = ChronoUnit.DAYS.between(today, LocalDate.parse(date))

    fun germanDate(date: String): String = LocalDate.parse(date).format(DateTimeFormatter.ofPattern("dd.MM."))

    // ---- Karteikarten (Leitner-System) ----

    fun dueCards(state: AppState, today: LocalDate): List<Card> =
        state.cards.filter { it.reps > 0 && it.due <= today.toString() }

    fun newCardsLeftToday(state: AppState, today: LocalDate): Int {
        val introduced = state.cards.count { it.firstSeen == today.toString() }
        return (state.settings.newCardsPerDay - introduced).coerceAtLeast(0)
    }

    fun newCards(state: AppState, today: LocalDate): List<Card> {
        val todays = todaySubjects(state, today)
        // Stoff von heute zuerst, damit das frisch Fotografierte gleich drankommt.
        return state.cards.filter { it.reps == 0 }
            .sortedBy { if (it.subject in todays) 0 else 1 }
            .take(newCardsLeftToday(state, today))
    }

    fun sessionQueue(state: AppState, today: LocalDate): List<Card> = dueCards(state, today) + newCards(state, today)

    fun doneToday(state: AppState, today: LocalDate): Int =
        state.reviews.filter { it.date == today.toString() }.map { it.cardId }.distinct().size

    fun rate(card: Card, correct: Boolean, today: LocalDate): Card {
        val box = if (correct) (card.box + 1).coerceAtMost(INTERVALS.lastIndex) else 1
        // Falsch beantwortete Karten kommen morgen wieder – heute werden sie in der Runde nochmal gezeigt.
        val days = if (correct) INTERVALS[box] else 1
        return card.copy(
            box = box,
            due = today.plusDays(days.toLong()).toString(),
            reps = card.reps + 1,
            lapses = card.lapses + if (correct) 0 else 1,
            firstSeen = card.firstSeen ?: today.toString(),
        )
    }

    fun applyReview(state: AppState, cardId: String, correct: Boolean, today: LocalDate): AppState {
        val card = state.cards.firstOrNull { it.id == cardId } ?: return state
        return state.copy(
            cards = state.cards.map { if (it.id == cardId) rate(it, correct, today) else it },
            reviews = state.reviews + Review(today.toString(), cardId, card.subject, correct),
        )
    }

    // ---- Quiz des Tages ----

    fun todaysAnswer(state: AppState, today: LocalDate): QuizAnswer? =
        state.quizAnswers.lastOrNull { it.date == today.toString() }

    /** Wählt pro Tag stabil eine Frage: bevorzugt Fächer von heute und noch nicht richtig Beantwortetes. */
    fun dailyQuestion(state: AppState, today: LocalDate): QuizQuestion? {
        todaysAnswer(state, today)?.let { a -> return state.quiz.firstOrNull { it.id == a.questionId } }
        if (state.quiz.isEmpty()) return null
        val solved = state.quizAnswers.filter { it.correct }.map { it.questionId }.toSet()
        val open = state.quiz.filter { it.id !in solved }.ifEmpty { state.quiz }
        val todays = todaySubjects(state, today)
        val pool = open.filter { it.subject in todays }.ifEmpty { open }
        return pool[Math.floorMod(today.toEpochDay().toInt(), pool.size)]
    }

    // ---- Probearbeiten ----

    /** Üblicher Notenschlüssel der Sekundarstufe I (Prozent → Note 1–6). */
    fun gradeFor(points: Double, maxPoints: Int): Int {
        if (maxPoints <= 0) return 6
        val p = points / maxPoints * 100
        return when {
            p >= 92 -> 1
            p >= 81 -> 2
            p >= 67 -> 3
            p >= 50 -> 4
            p >= 30 -> 5
            else -> 6
        }
    }

    // ---- Lernstand für Eltern ----

    /** Tage in Folge (bis heute oder gestern), an denen geübt oder das Quiz gemacht wurde. */
    fun streak(state: AppState, today: LocalDate): Int {
        val active = (state.reviews.map { it.date } + state.quizAnswers.map { it.date }).toSet()
        var day = if (today.toString() in active) today else today.minusDays(1)
        var n = 0
        while (day.toString() in active) { n++; day = day.minusDays(1) }
        return n
    }

    data class SubjectStat(val subject: String, val cards: Int, val mastered: Int, val answers: Int, val correct: Int) {
        val accuracy: Float? get() = if (answers == 0) null else correct.toFloat() / answers
    }

    fun subjectStats(state: AppState, today: LocalDate, days: Long = 14): List<SubjectStat> {
        val since = today.minusDays(days).toString()
        val recent = state.reviews.filter { it.date > since }
        return state.cards.groupBy { it.subject }.map { (subject, cards) ->
            val r = recent.filter { it.subject == subject }
            SubjectStat(subject, cards.size, cards.count { it.box >= 4 }, r.size, r.count { it.correct })
        }.sortedBy { it.accuracy ?: 2f }
    }

    /** Karten-Wiederholungen der letzten sieben Tage, ältester Tag zuerst. */
    fun lastWeek(state: AppState, today: LocalDate): List<Pair<LocalDate, Int>> =
        (6 downTo 0).map { today.minusDays(it.toLong()) }.map { d -> d to state.reviews.count { it.date == d.toString() } }

    // ---- Eltern-PIN ----

    fun hashPin(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("lernfuchs:$pin".toByteArray())
            .joinToString("") { "%02x".format(it) }
}
