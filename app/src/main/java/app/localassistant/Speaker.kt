package app.localassistant

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Speaks text with the phone's own text-to-speech engine. say() blocks until speech finishes. */
class Speaker(ctx: Context) {
    private var tts: TextToSpeech? = null
    private val ready = CountDownLatch(1)
    @Volatile private var ok = false
    @Volatile private var speaking = false
    @Volatile private var endAt = 0L
    @Volatile private var done = CountDownLatch(0)

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            val t = tts
            if (status == TextToSpeech.SUCCESS && t != null) {
                if (t.setLanguage(Locale("en", "IN")) < 0) t.setLanguage(Locale.US)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { done.countDown() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { done.countDown() }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { done.countDown() }
                })
                ok = true
            }
            ready.countDown()
        }
    }

    fun say(text: String) {
        if (text.isBlank()) return
        ready.await(5, TimeUnit.SECONDS)
        val t = tts ?: return
        if (!ok) return
        val latch = CountDownLatch(1)
        done = latch
        speaking = true
        t.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "u${System.nanoTime()}")
        latch.await(90, TimeUnit.SECONDS)
        speaking = false
        endAt = System.currentTimeMillis()
    }

    /** True while speaking and for a moment after, so the mic doesn't hear our own voice. */
    fun isBusy() = speaking || System.currentTimeMillis() < endAt + 500

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
