package com.alihan.nova

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Telegram botu üzerinden kanala/gruba not ve kayıt gönderir. */
object Telegram {

    const val KEY_TOKEN = "tg_token"
    const val KEY_CHAT = "tg_chat"
    const val KEY_CHAT_TITLE = "tg_chat_title"

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(NovaService.PREFS, Context.MODE_PRIVATE)

    fun isReady(ctx: Context): Boolean {
        val p = prefs(ctx)
        return !p.getString(KEY_TOKEN, "").isNullOrBlank() && !p.getString(KEY_CHAT, "").isNullOrBlank()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun request(url: String, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    /** Kanala mesaj gönder. Ayarlı değilse sessizce bir şey yapmaz. */
    fun send(ctx: Context, text: String, onDone: ((Boolean, String) -> Unit)? = null) {
        val p = prefs(ctx)
        val token = p.getString(KEY_TOKEN, "")?.trim().orEmpty()
        val chat = p.getString(KEY_CHAT, "")?.trim().orEmpty()
        if (token.isEmpty() || chat.isEmpty()) {
            onDone?.invoke(false, "Telegram ayarlı değil")
            return
        }
        val app = ctx.applicationContext
        exec.execute {
            val result = try {
                val (code, resp) = request(
                    "https://api.telegram.org/bot$token/sendMessage",
                    "chat_id=${enc(chat)}&text=${enc(text.take(4000))}&disable_web_page_preview=true"
                )
                if (code == 200) true to "Gönderildi"
                else false to (try { JSONObject(resp).optString("description") } catch (_: Throwable) { "" })
                    .ifBlank { "Hata kodu $code" }
            } catch (t: Throwable) {
                CrashLog.soft(app, t, "telegram gönderme")
                false to "Bağlantı kurulamadı"
            }
            main.post { onDone?.invoke(result.first, result.second) }
        }
    }

    /**
     * Bota en son yazılan sohbeti/kanalı bulur.
     * Kullanıcı bota bir mesaj atar ya da botu yönetici yaptığı kanala bir şey paylaşır.
     */
    fun detectChat(ctx: Context, token: String, onDone: (String?, String) -> Unit) {
        exec.execute {
            var id: String? = null
            var title = ""
            var err = ""
            try {
                val (code, resp) = request("https://api.telegram.org/bot${token.trim()}/getUpdates", null)
                if (code != 200) {
                    err = try { JSONObject(resp).optString("description") } catch (_: Throwable) { "" }
                        .ifBlank { "Bot anahtarı hatalı olabilir (kod $code)" }
                } else {
                    val arr = JSONObject(resp).optJSONArray("result")
                    if (arr != null) {
                        for (i in arr.length() - 1 downTo 0) {
                            val u = arr.optJSONObject(i) ?: continue
                            val m = u.optJSONObject("channel_post") ?: u.optJSONObject("message")
                            ?: u.optJSONObject("my_chat_member") ?: continue
                            val chat = m.optJSONObject("chat") ?: continue
                            id = chat.opt("id")?.toString()
                            title = chat.optString("title").ifBlank {
                                (chat.optString("first_name") + " " + chat.optString("last_name")).trim()
                            }
                            break
                        }
                    }
                    if (id == null) err = "Henüz bir mesaj görmedim. Kanala bir şey paylaş ya da bota /start yaz, sonra tekrar dene."
                }
            } catch (t: Throwable) {
                CrashLog.soft(ctx.applicationContext, t, "telegram sohbet bulma")
                err = "Bağlantı kurulamadı"
            }
            main.post { onDone(id, if (id != null) title else err) }
        }
    }
}
