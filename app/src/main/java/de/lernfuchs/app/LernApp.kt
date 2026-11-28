package de.lernfuchs.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.lernfuchs.app.ai.ChatMsg
import de.lernfuchs.app.ai.ClaudeTutor
import de.lernfuchs.app.ai.Tutor
import de.lernfuchs.app.ai.TutorException
import de.lernfuchs.app.data.QuizAnswer
import de.lernfuchs.app.data.Secrets
import de.lernfuchs.app.data.Store
import de.lernfuchs.app.notify.Reminders
import de.lernfuchs.app.ui.AppRoot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.util.Locale

class LernApp : Application() {
    lateinit var store: Store
    lateinit var secrets: Secrets
    lateinit var tutor: Tutor

    /** In Tests überschreibbar, damit „heute“ feststeht. */
    var today: () -> LocalDate = { LocalDate.now() }

    override fun onCreate() {
        super.onCreate()
        store = Store(File(filesDir, "state.json"))
        secrets = Secrets(this)
        tutor = ClaudeTutor(apiKey = { secrets.apiKey }, model = { store.state.value.settings.model })
        Reminders.schedule(this, store.state.value.settings)
    }
}

sealed interface Screen {
    data object Home : Screen
    data object Capture : Screen
    data object Practice : Screen
    data object Chat : Screen
    data object Library : Screen
    data class MaterialDetail(val id: String) : Screen
    data class ExamStart(val subject: String) : Screen
    data class ExamRun(val id: String) : Screen
    data class ExamResult(val id: String) : Screen
    data object Parent : Screen
    data object Timetable : Screen
    data object Exams : Screen
    data object VoiceQuiz : Screen
    data object VocabTest : Screen
    data object Projects : Screen
    data class ProjectDetail(val id: String) : Screen
    data object Drums : Screen
    data object CalendarSettings : Screen
    data object Curriculum : Screen
    data object Report : Screen
}

class AppVm(val lern: LernApp) : ViewModel() {
    val store get() = lern.store
    val stack = mutableStateListOf<Screen>(Screen.Home)

    /** Text der laufenden KI-Aufgabe (zeigt den Warte-Dialog) bzw. der letzten Fehlermeldung. */
    var busy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    val chat = mutableStateListOf<ChatMsg>()
    val pendingPages = mutableStateListOf<ByteArray>()
    var parentUnlocked by mutableStateOf(false)

    /** Eltern probieren die App aus: Üben und Quiz zählen dann nicht zum Lernstand des Kindes. */
    var trialMode by mutableStateOf(false)
    var trialQuizAnswer by mutableStateOf<QuizAnswer?>(null)

    fun today(): LocalDate = lern.today()
    fun go(screen: Screen) { stack.add(screen) }
    fun replace(screen: Screen) { stack[stack.lastIndex] = screen }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun ai(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TutorException) {
                error = e.message
            } catch (e: Exception) {
                error = "Das hat leider nicht geklappt (${e.javaClass.simpleName})."
            } finally {
                busy = null
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.language = Locale.GERMAN
        }
        setContent { AppRoot(speak = ::speak) }
    }

    private fun speak(text: String) {
        if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lernfuchs")
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    companion object {
        fun dictationIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Sprich jetzt …")
    }
}
