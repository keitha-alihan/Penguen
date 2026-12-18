package com.alihan.nova

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** VDS'teki Nova ajanına (nova_vds.py) komut gönderir. */
object Vds {

    const val KEY_HOST = "vds_host"
    const val KEY_KEY = "vds_key"

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun isReady(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences(NovaService.PREFS, Context.MODE_PRIVATE)
        return !p.getString(KEY_HOST, "").isNullOrBlank() && !p.getString(KEY_KEY, "").isNullOrBlank()
    }

    /** path: "ping", "durum", "ekran". Cevap: (başarılı mı, sesli söylenecek metin) */
    fun call(ctx: Context, path: String, onDone: (Boolean, String) -> Unit) {
        val p = ctx.getSharedPreferences(NovaService.PREFS, Context.MODE_PRIVATE)
        var host = p.getString(KEY_HOST, "")?.trim().orEmpty()
        val key = p.getString(KEY_KEY, "")?.trim().orEmpty()
        if (host.isEmpty() || key.isEmpty()) {
            onDone(false, "VDS'i henüz bağlamadık. Nova uygulamasına VDS adresini ve anahtarını yazman lazım.")
            return
        }
        host = host.removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (!host.contains(':')) host += ":8765"
        val app = ctx.applicationContext
        exec.execute {
            val result: Pair<Boolean, String> = try {
                val c = URL("http://$host/$path?key=" + URLEncoder.encode(key, "UTF-8"))
                    .openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 8_000
                    c.readTimeout = 60_000
                    val code = c.responseCode
                    val stream = if (code in 200..299) c.inputStream else c.errorStream
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    val say = try { JSONObject(body).optString("say") } catch (_: Throwable) { "" }
                    when {
                        code == 403 -> false to "VDS anahtarı yanlış görünüyor."
                        say.isNotBlank() -> (code in 200..299) to say
                        else -> false to "VDS'ten garip bir cevap geldi (kod $code)."
                    }
                } finally {
                    c.disconnect()
                }
            } catch (t: Throwable) {
                CrashLog.soft(app, t, "VDS bağlantısı")
                false to "VDS'e ulaşamadım. Ajan çalışıyor mu, 8765 portu açık mı?"
            }
            main.post { onDone(result.first, result.second) }
        }
    }
}
