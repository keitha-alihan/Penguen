package com.alihan.nova

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

/**
 * Telefonun içinde, internetsiz çalışan "Nova" dinleyicisi (Vosk, Türkçe küçük model).
 * Sadece "Nova" kelimesini arar; asıl komutu Google ses tanıma dinler.
 */
class WakeWord(
    private val ctx: Context,
    private val onWake: () -> Unit
) : RecognitionListener {

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var service: SpeechService? = null
    private var loading = false
    var wanted = false
        private set
    var failed = false
        private set

    val isActive: Boolean get() = service != null

    fun start() {
        wanted = true
        if (service != null || failed) return
        val m = model
        if (m == null) {
            if (loading) return
            loading = true
            try {
                StorageService.unpack(ctx, "model-tr", "model",
                    { mm: Model ->
                        loading = false
                        model = mm
                        if (wanted) begin(mm)
                    },
                    { e: java.io.IOException ->
                        loading = false
                        failed = true
                        CrashLog.soft(ctx, e, "uyanma modeli açılamadı")
                    })
            } catch (t: Throwable) {
                loading = false
                failed = true
                CrashLog.soft(ctx, t, "uyanma modeli")
            }
            return
        }
        begin(m)
    }

    private fun begin(m: Model) {
        if (service != null) return
        try {
            val rec = Recognizer(m, 16000f)
            val s = SpeechService(rec, 16000f)
            recognizer = rec
            service = s
            s.startListening(this)
        } catch (t: Throwable) {
            CrashLog.soft(ctx, t, "uyanma başlatma")
            release()
        }
    }

    /** Mikrofonu bırakır (Google dinlerken, telefon görüşmesinde, ekran kapalıyken) */
    fun pause() = release()

    fun stop() {
        wanted = false
        release()
    }

    fun destroy() {
        stop()
        try { model?.close() } catch (_: Throwable) {}
        model = null
    }

    private fun release() {
        val s = service
        service = null
        try { s?.stop() } catch (_: Throwable) {}
        try { s?.shutdown() } catch (_: Throwable) {}
        val r = recognizer
        recognizer = null
        try { r?.close() } catch (_: Throwable) {}
    }

    override fun onPartialResult(hypothesis: String?) = check(hypothesis, "partial")
    override fun onResult(hypothesis: String?) = check(hypothesis, "text")
    override fun onFinalResult(hypothesis: String?) {}
    override fun onTimeout() {}
    override fun onError(exception: Exception?) {
        if (exception != null) CrashLog.soft(ctx, exception, "uyanma dinleme")
        release()
    }

    private fun check(json: String?, key: String) {
        if (service == null || json.isNullOrBlank()) return
        val text = try { JSONObject(json).optString(key) } catch (_: Throwable) { return }
        if (text.isBlank()) return
        if (text.split(' ').any { isNova(it) }) onWake()
    }

    private fun isNova(w: String): Boolean {
        val s = ContactMatcher.fold(w)
        if (s.length < 3 || s.length > 6) return false
        if (s in setOf("nova", "novaa", "nowa", "noba", "nuva", "nava", "novo", "neva", "nofa", "noua")) return true
        return ContactMatcher.lev(s, "nova") <= 1 && s.startsWith("n")
    }
}
