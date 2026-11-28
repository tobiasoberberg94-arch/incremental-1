package de.lernfuchs.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

/** Hält den App-Zustand im Speicher und schreibt jede Änderung in eine JSON-Datei im App-eigenen Speicher. */
class Store(private val file: File) {
    private val io = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state

    private fun load(): AppState = runCatching {
        if (file.exists()) AppJson.decodeFromString<AppState>(file.readText()) else AppState()
    }.getOrElse {
        // Kaputte Datei nicht überschreiben, sondern beiseitelegen.
        runCatching { file.copyTo(File(file.parentFile, "state.corrupt.json"), overwrite = true) }
        AppState()
    }

    @Synchronized
    fun update(change: (AppState) -> AppState) {
        val next = change(_state.value)
        if (next == _state.value) return
        _state.value = next
        io.execute {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(AppJson.encodeToString(AppState.serializer(), next))
            tmp.renameTo(file)
        }
    }

    fun export(): String = AppJson.encodeToString(AppState.serializer(), _state.value)

    /** Ersetzt den Zustand durch ein Backup. Wirft, wenn der Text kein gültiges Backup ist. */
    fun import(json: String) {
        val restored = AppJson.decodeFromString<AppState>(json)
        update { restored }
    }
}

/** API-Schlüssel, verschlüsselt mit einem Schlüssel aus dem Android Keystore (verlässt das Gerät nie). */
class Secrets(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    var apiKey: String
        get() = runCatching {
            val raw = Base64.decode(prefs.getString("api", null) ?: return "", Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
            String(cipher.doFinal(raw, 12, raw.size - 12))
        }.getOrDefault("")
        set(value) {
            if (value.isBlank()) { prefs.edit().remove("api").apply(); return }
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val raw = cipher.iv + cipher.doFinal(value.trim().toByteArray())
            prefs.edit().putString("api", Base64.encodeToString(raw, Base64.NO_WRAP)).apply()
        }

    private companion object {
        const val ALIAS = "lernfuchs_api_key"
        const val AES_GCM = "AES/GCM/NoPadding"
    }
}
