package de.lernfuchs.app.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import de.lernfuchs.app.AppVm
import de.lernfuchs.app.data.AppState
import de.lernfuchs.app.data.DrumLogic
import de.lernfuchs.app.data.DrumPattern
import de.lernfuchs.app.data.DrumSheet
import de.lernfuchs.app.data.DrumSynth
import de.lernfuchs.app.ai.Schema
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

private val DrumSchema = Schema.obj(
    "explanation" to Schema.str,
    "patterns" to Schema.arr(
        Schema.obj(
            "name" to Schema.str, "bpm" to Schema.int, "hihat" to Schema.str,
            "snare" to Schema.str, "bass" to Schema.str, "tip" to Schema.str,
        )
    ),
)

/** Schlagzeug-Noten verstehen und neue Übungen erzeugen (Musik-AG). */
@Composable
fun Drums(vm: AppVm, state: AppState) {
    val context = LocalContext.current
    // Fotos bleiben nur bis zum Auswerten im Arbeitsspeicher und werden nie gespeichert.
    val photos = remember { mutableStateListOf<ByteArray>() }
    var explanation by rememberSaveable { mutableStateOf("") }
    var notice by rememberSaveable { mutableStateOf("") }
    var inventingFor by remember { mutableStateOf<String?>(null) }

    val photoFile = remember { File(context.cacheDir, "camera").apply { mkdirs() }.resolve("noten.jpg") }
    val photoUri = remember {
        runCatching { FileProvider.getUriForFile(context, "${context.packageName}.files", photoFile) }.getOrNull()
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok && photoUri != null) loadDownscaledJpeg(context, photoUri)?.let(photos::add)
        photoFile.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        uris.forEach { uri -> loadDownscaledJpeg(context, uri)?.let(photos::add) }
    }

    // ---------- Anhören ----------
    val player = remember { DrumPlayer() }
    var playingId by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableIntStateOf(-1) }
    val playing = state.drumPatterns.firstOrNull { it.id == playingId }

    // Startet neu, sobald sich die gespielte Übung ändert (auch bei neuem Tempo); stoppt, wenn sie gelöscht wurde.
    LaunchedEffect(playing) {
        if (playing == null) {
            player.stop()
            playingId = null
            step = -1
            return@LaunchedEffect
        }
        val steps = DrumLogic.steps(playing)
        val stepMs = DrumLogic.stepMillis(playing.bpm)
        player.play(playing)
        val start = System.nanoTime()
        while (isActive && steps > 0) {
            // Position immer neu aus der Audio-Wiedergabe bzw. der Startzeit bestimmen – nie Wartezeiten aufsummieren.
            val pos = player.position()?.let { it * steps } ?: ((System.nanoTime() - start) / 1e6 / stepMs)
            step = (pos.toLong() % steps).toInt()
            val untilNext = (pos.toLong() + 1 - pos) * stepMs
            delay(untilNext.toLong().coerceIn(4, 400) + 1)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        // App in den Hintergrund → Ruhe.
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.stop()
                playingId = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.stop()
        }
    }

    fun addAfter(source: DrumPattern, fresh: List<DrumPattern>) = vm.store.update { s ->
        val at = s.drumPatterns.indexOfFirst { it.id == source.id }
        val list = s.drumPatterns.toMutableList().apply { addAll(if (at < 0) size else at + 1, fresh) }
        s.copy(drumPatterns = list)
    }

    /** Erst die KI fragen; ist sie nicht erreichbar, ohne Fehlerdialog auf die eingebauten Varianten ausweichen. */
    fun invent(source: DrumPattern) {
        if (inventingFor != null) return
        inventingFor = source.id
        notice = ""
        vm.viewModelScope.launch {
            try {
                var reachable = true
                val fromAi = try {
                    val sheet = vm.lern.tutor.ask(state.profile, DrumLogic.ideasPrompt(source), DrumSchema, DrumSheet.serializer())
                    DrumLogic.normalizeAll(sheet.patterns, vm.store.state.value.drumPatterns, limit = 3)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reachable = false
                    emptyList()
                }
                if (fromAi.isNotEmpty()) {
                    addAfter(source, fromAi)
                    notice = "✨ ${fromAi.size} neue ${if (fromAi.size == 1) "Übung" else "Übungen"} zu „${source.name}“."
                } else {
                    val known = vm.store.state.value.drumPatterns.map(DrumLogic::voices).toSet()
                    val offline = DrumLogic.variations(source).filter { DrumLogic.voices(it) !in known }
                    addAfter(source, offline)
                    val why = if (reachable) "Dem Lernfuchs ist gerade nichts Neues eingefallen" else "Der Lernfuchs ist gerade nicht erreichbar"
                    notice = if (offline.isEmpty()) "$why, und die Offline-Varianten zu „${source.name}“ hast du schon."
                    else "$why – hier sind ${offline.size} Offline-Varianten zu „${source.name}“."
                }
            } finally {
                inventingFor = null
            }
        }
    }

    Page(vm, "Schlagzeug") {
        AccentCard(Purple, "Noten fotografieren", "📷") {
            Muted("Fotografiere deine Schlagzeugnoten. Der Lernfuchs erklärt sie dir und macht daraus Übungen zum Anhören.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { runCatching { camera.launch(photoUri!!) }.onFailure { vm.error = "Keine Kamera-App gefunden." } },
                    modifier = Modifier.weight(1f),
                ) { Text("📷 Foto machen") }
                OutlinedButton(
                    onClick = {
                        runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            .onFailure { vm.error = "Die Galerie lässt sich nicht öffnen." }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("🖼️ Aus Galerie") }
            }
            if (photos.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${photos.size} ${if (photos.size == 1) "Foto" else "Fotos"} bereit", Modifier.weight(1f))
                    TextButton(onClick = { photos.clear() }) { Text("Verwerfen") }
                }
                BigButton("Noten erklären", Purple) {
                    vm.ai("Der Lernfuchs liest deine Noten …") {
                        val sheet = vm.lern.tutor.ask(state.profile, DrumLogic.sheetPrompt(), DrumSchema, DrumSheet.serializer(), photos.toList())
                        val fresh = DrumLogic.normalizeAll(sheet.patterns, vm.store.state.value.drumPatterns)
                        vm.store.update { it.copy(drumPatterns = it.drumPatterns + fresh) }
                        photos.clear()
                        explanation = sheet.explanation.trim().ifBlank { "Dazu konnte ich leider nichts erklären." }
                        notice = when {
                            fresh.isNotEmpty() -> "🥁 ${fresh.size} ${if (fresh.size == 1) "Übung" else "Übungen"} aus deinen Noten gespeichert."
                            sheet.patterns.isNotEmpty() -> "Diese Übungen hast du schon gespeichert."
                            else -> "Daraus konnte ich keine Übung machen. Versuch es mit einem schärferen Foto bei gutem Licht."
                        }
                    }
                }
            }
            Muted("Die Fotos werden nur zum Auswerten an die KI geschickt und nicht in der App gespeichert.")
        }

        if (explanation.isNotBlank()) AccentCard(Blue, "Das steht in deinen Noten", "🦊") { Text(explanation) }
        if (notice.isNotBlank()) Muted(notice)

        SectionTitle("Meine Übungen")
        if (state.drumPatterns.isEmpty()) Muted("Noch keine Übungen – fotografiere Noten oder hol dir die Starter-Übungen.")
        state.drumPatterns.forEach { p ->
            DrumCard(
                p = p,
                step = if (p.id == playingId) step else -1,
                isPlaying = p.id == playingId,
                inventing = inventingFor == p.id,
                onPlay = { playingId = if (playingId == p.id) null else p.id },
                onTempo = { delta ->
                    vm.store.update { s -> s.copy(drumPatterns = s.drumPatterns.map { if (it.id == p.id) it.copy(bpm = DrumLogic.changeBpm(it.bpm, delta)) else it }) }
                },
                onInvent = { invent(p) },
                onDelete = { vm.store.update { s -> s.copy(drumPatterns = s.drumPatterns.filterNot { it.id == p.id }) } },
            )
        }

        val missing = DrumLogic.missingStarters(state.drumPatterns)
        if (missing.isNotEmpty()) {
            OutlinedButton(
                onClick = { vm.store.update { it.copy(drumPatterns = it.drumPatterns + DrumLogic.missingStarters(it.drumPatterns)) } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Starter-Übungen hinzufügen") }
        }
    }
}

private val CellEmpty = Color(0xFFE9E9EC)

@Composable
private fun DrumCard(
    p: DrumPattern, step: Int, isPlaying: Boolean, inventing: Boolean,
    onPlay: () -> Unit, onTempo: (Int) -> Unit, onInvent: () -> Unit, onDelete: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tempo ${p.bpm}", Modifier.weight(1f))
                OutlinedButton(onClick = { onTempo(-5) }, enabled = p.bpm > DrumLogic.MIN_BPM) { Text("−5") }
                OutlinedButton(onClick = { onTempo(5) }, enabled = p.bpm < DrumLogic.MAX_BPM) { Text("+5") }
            }

            // Ein Takt je Block; bei zwei Takten stehen sie untereinander.
            val steps = DrumLogic.steps(p)
            (0 until steps step DrumLogic.BAR).forEach { from ->
                val range = from until minOf(from + DrumLogic.BAR, steps)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    GridRow("", from) { i, mod ->
                        if (i in range) Text(
                            DrumLogic.countLabel(i), mod, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1,
                            fontWeight = if (i == step || i % 4 == 0) FontWeight.Bold else FontWeight.Normal,
                            color = if (i == step) Purple else if (i % 4 == 0) Color.Black else Color(0xFF606068),
                        ) else Box(mod)
                    }
                    listOf(Triple("Hi-Hat", p.hihat, Orange), Triple("Snare", p.snare, Red), Triple("Bass", p.bass, Blue)).forEach { (label, voice, color) ->
                        GridRow(label, from) { i, mod ->
                            val hit = i in range && voice[i] == 'x'
                            Box(
                                mod.height(18.dp)
                                    .background(if (hit) color else if (i == step) Color(0xFFD3C8EE) else CellEmpty, RoundedCornerShape(3.dp))
                                    .then(if (i == step) Modifier.border(2.dp, Color.Black, RoundedCornerShape(3.dp)) else Modifier)
                            )
                        }
                    }
                }
            }

            if (p.tip.isNotBlank()) Muted("💡 ${p.tip}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPlay, modifier = Modifier.weight(1f)) { Text(if (isPlaying) "⏹ Stopp" else "▶ Anhören") }
                OutlinedButton(onClick = onInvent, enabled = !inventing, modifier = Modifier.weight(1.4f)) {
                    Text(if (inventing) "Denke nach …" else "✨ Neue Übungen dazu")
                }
            }
            TextButton(onClick = onDelete) { Text("Löschen") }
        }
    }
}

/** Eine Rasterzeile für den Takt ab Schritt `from`: Beschriftung links, dann vier Viertel-Gruppen mit je vier Sechzehnteln. */
@Composable
private fun GridRow(label: String, from: Int, cell: @Composable (index: Int, modifier: Modifier) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(46.dp), fontSize = 11.sp, maxLines = 1)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { beat ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(4) { sub -> cell(from + beat * 4 + sub, Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * Spielt eine Übung in Endlosschleife. Die ganze Runde wird einmal gemischt und vom Gerät nahtlos
 * wiederholt – das Timing hängt damit an der Audio-Uhr und kann nicht wegdriften. Alles ist gekapselt,
 * damit Geräte ohne Audioausgabe (und Tests) nicht abstürzen.
 */
private class DrumPlayer {
    private var track: AudioTrack? = null
    private var frames = 0

    fun play(p: DrumPattern) {
        stop()
        runCatching {
            val pcm = DrumSynth.render(p)
            if (pcm.isEmpty()) return
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(DrumSynth.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track = t
            frames = pcm.size
            t.write(pcm, 0, pcm.size)
            t.setLoopPoints(0, pcm.size, -1)
            t.play()
        }.onFailure { stop() }
    }

    /** Position in der laufenden Runde (0 bis 1) laut Audio-Wiedergabe, oder null, wenn kein Ton läuft. */
    fun position(): Double? = runCatching {
        val t = track ?: return null
        if (frames <= 0 || t.playState != AudioTrack.PLAYSTATE_PLAYING) return null
        val head = t.playbackHeadPosition
        if (head <= 0) null else (head % frames).toDouble() / frames
    }.getOrNull()

    fun stop() {
        val t = track ?: return
        track = null
        frames = 0
        runCatching { t.pause() }
        runCatching { t.release() }
    }
}
