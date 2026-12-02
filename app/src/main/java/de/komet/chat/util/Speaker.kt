package de.komet.chat.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Reads an answer aloud with the system TTS engine. Nothing leaves the device; the voice
 * is whatever Samsung/Google installed and works offline once the language is loaded.
 */
object Speaker {

    private var engine: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var speaking = false

    /** Strips the Markdown noise that sounds terrible when read out loud. */
    fun plain(text: String): String = buildString {
        var inCode = false
        text.lineSequence().forEach { raw ->
            if (raw.trimStart().startsWith("```")) {
                inCode = !inCode
                return@forEach
            }
            if (inCode) return@forEach
            val line = raw
                .replace(Regex("`([^`]*)`"), "$1")
                .replace(Regex("\\*\\*([^*]*)\\*\\*"), "$1")
                .replace(Regex("\\*([^*]*)\\*"), "$1")
                .replace(Regex("^\\s*#{1,6}\\s*"), "")
                .replace(Regex("^\\s*[-*•]\\s+"), "")
                .replace(Regex("^\\s*\\d+[.)]\\s+"), "")
                .replace(Regex("\\[([^]]*)]\\(([^)]*)\\)"), "$1")
            if (line.isNotBlank()) appendLine(line)
        }
    }.trim()

    fun speak(context: Context, text: String) {
        val speech = plain(text)
        if (speech.isBlank()) return
        val current = engine
        if (current != null && ready) {
            speaking = true
            current.speak(speech, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
            return
        }
        pending = speech
        if (current != null) return
        engine = TextToSpeech(context.applicationContext) { status ->
            val created = engine
            if (status == TextToSpeech.SUCCESS && created != null) {
                created.language = Locale.getDefault()
                created.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        speaking = true
                    }

                    override fun onDone(utteranceId: String?) {
                        speaking = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        speaking = false
                    }
                })
                ready = true
                pending?.let { queued ->
                    speaking = true
                    created.speak(queued, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE)
                }
                pending = null
            } else {
                Diag.error("Sprache", "TTS-Engine nicht verfügbar")
                ready = false
            }
        }
    }

    fun stop() {
        speaking = false
        runCatching { engine?.stop() }
    }

    fun isSpeaking(): Boolean = speaking

    fun shutdown() {
        runCatching { engine?.shutdown() }
        engine = null
        ready = false
        pending = null
    }

    private const val UTTERANCE = "komet-answer"
}
