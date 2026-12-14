package cn.falimora.poetry.core.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class PoemTtsPlayer(context: Context) {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var speaking = false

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
        if (!ready || lines.isEmpty()) {
            speaking = false
            onFinished()
            return
        }
        // 即将朗读时保留无条件 engine.stop()，防止非末句 onError/队列残留导致新旧音频重叠
        engine.stop()
        speaking = true
        engine.setSpeechRate(speed)

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val idx = utteranceId?.removePrefix("line_")?.toIntOrNull()
                if (idx != null) onLineChanged(idx)
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == "line_${lines.lastIndex}") {
                    speaking = false
                    onLineChanged(-1)
                    onFinished()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking = false
                engine.stop()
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
        if (!speaking) return
        speaking = false
        tts?.stop()
    }

    fun release() {
        speaking = false
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
