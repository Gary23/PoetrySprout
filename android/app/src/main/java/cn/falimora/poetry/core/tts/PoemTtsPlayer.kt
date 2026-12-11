package cn.falimora.poetry.core.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class PoemTtsPlayer(context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                ready = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    fun speakPoem(
        title: String,
        author: String?,
        lines: List<String>,
        speed: Float = 0.85f,
        onLineChanged: (Int) -> Unit,
        onFinished: () -> Unit
    ) {
        val engine = tts ?: run {
            onFinished()
            return
        }
        if (!ready) {
            onFinished()
            return
        }
        engine.stop()
        engine.setSpeechRate(speed)

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val idx = utteranceId?.removePrefix("line_")?.toIntOrNull()
                if (idx != null) onLineChanged(idx)
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == "line_${lines.lastIndex}") {
                    onLineChanged(-1)
                    onFinished()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                onLineChanged(-1)
                onFinished()
            }
        })

        val header = if (author.isNullOrBlank()) title else "$title，$author"
        engine.speak(header, TextToSpeech.QUEUE_FLUSH, null, "header")
        lines.forEachIndexed { idx, line ->
            engine.speak(line, TextToSpeech.QUEUE_ADD, null, "line_$idx")
        }
    }

    fun stop() {
        tts?.stop()
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
