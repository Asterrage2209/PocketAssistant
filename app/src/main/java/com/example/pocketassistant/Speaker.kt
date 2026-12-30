package com.example.pocketassistant

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

class Speaker(context: Context) {
    // The reply being read right now
    var playing by mutableStateOf<String?>(null)
        private set
    private val tts: TextToSpeech = TextToSpeech(context) {}

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { playing = null }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { playing = null }
        })
    }

    fun toggle(text: String) {
        if (playing == text) return stop()
        val language = when {
            text.any { it in '\u0A80'..'\u0AFF' } -> Locale("gu", "IN")
            text.any { it in '\u0900'..'\u097F' } -> Locale("hi", "IN")
            else -> Locale("en", "IN")
        }
        tts.language = language
        // Prefer a voice that works without internet
        tts.voices?.firstOrNull { it.locale == language && !it.isNetworkConnectionRequired }
            ?.let { tts.voice = it }
        playing = text
        tts.speak(text.replace(Regex("[*#]"), "").take(3900), TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    fun stop() {
        tts.stop()
        playing = null
    }

    fun close() = tts.shutdown()
}

@Composable
fun rememberSpeaker(): Speaker {
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    DisposableEffect(speaker) { onDispose { speaker.close() } }
    return speaker
}

@Composable
fun SpeakButton(speaker: Speaker, text: String) =
    TextButton(onClick = { speaker.toggle(text) }) { Text(if (speaker.playing == text) "⏹" else "🔊") }