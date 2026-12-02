package de.komet.chat.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import de.komet.chat.util.Diag
import java.util.Locale

/**
 * On-device speech input through the system recognizer. Samsung ships an offline
 * German model on the S24, so `EXTRA_PREFER_OFFLINE` keeps the audio local; if no
 * offline model exists the system may fall back to the network.
 */
class VoiceInput(
    private val context: Context,
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit,
) {

    private var recognizer: SpeechRecognizer? = null
    var listening: Boolean = false
        private set

    val available: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start() {
        if (!available) {
            onError("Keine Spracherkennung auf diesem Gerät.")
            return
        }
        val target = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { created ->
            created.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    listening = false
                }

                override fun onError(error: Int) {
                    listening = false
                    onError(describe(error))
                }

                override fun onResults(results: Bundle?) {
                    listening = false
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (text.isNotBlank()) onResult(text) else onError("Nichts verstanden.")
                }

                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            recognizer = created
            created
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        runCatching { target.startListening(intent) }
            .onSuccess {
                listening = true
                Diag.log("Sprache", "Zuhören gestartet")
            }
            .onFailure {
                listening = false
                Diag.error("Sprache", "startListening fehlgeschlagen", it)
                onError("Mikrofon nicht verfügbar.")
            }
    }

    fun stop() {
        listening = false
        runCatching { recognizer?.stopListening() }
    }

    fun destroy() {
        listening = false
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun describe(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Audiofehler."
        SpeechRecognizer.ERROR_CLIENT -> "Erkennung abgebrochen."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Kein Mikrofon-Zugriff."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Netzfehler bei der Erkennung."
        SpeechRecognizer.ERROR_NO_MATCH -> "Nichts verstanden."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Erkennung ist belegt."
        SpeechRecognizer.ERROR_SERVER -> "Erkennungsdienst meldet einen Fehler."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Keine Sprache gehört."
        else -> "Spracherkennung fehlgeschlagen ($error)."
    }
}
