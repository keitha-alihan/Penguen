package com.alihan.nova

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** Söylenen cümleden ne istendiğini çıkaran basit beyin. */
sealed class Command {
    data class Call(val name: String) : Command()
    data class Write(val text: String) : Command()
    data class Chat(val reply: String, val action: ChatAction = ChatAction.NONE) : Command()
}

enum class ChatAction { NONE, SLEEP, DANCE }

object NovaBrain {

    val TR: Locale = Locale("tr", "TR")

    fun norm(s: String): String =
        s.lowercase(TR)
            .replace("’", "").replace("'", "").replace("`", "")
            .replace(Regex("[.,!?;:]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private val callRegex = Regex(
        "(?U)^(.+?)\\s+(ara|arar mısın|arar misin|arayabilir misin|arayabilir mısın|arasana|arayalım|arayın)(\\s+lütfen)?$"
    )

    private val writeKeys = listOf(
        "yazabilir misin", "yazabilir mısın", "yazar mısın", "yazar misin", "yazsana", "yazın", "yaz"
    )

    fun parse(raw: String, userName: String): Command {
        val n = stripNova(norm(raw))

        // --- Yaz ---
        val lower = raw.lowercase(TR)
        for (key in writeKeys) {
            val m = Regex("(?U)(^|\\s)" + Regex.escape(key) + "(?=\\s|$|[.,!?:])").find(lower) ?: continue
            val kStart = m.range.first + m.value.indexOf(key)
            val kEnd = kStart + key.length
            val after = raw.substring(kEnd).trim().trimStart(':', ',', '-', ' ')
            val text = cleanDictation(if (after.length >= 2) after else raw.substring(0, kStart))
            if (text.isNotBlank()) return Command.Write(capitalize(text))
        }

        // --- Ara ---
        val cm = callRegex.find(n)
        if (cm != null) {
            val name = cm.groupValues[1]
                .replace(Regex("(?U)\\b(lütfen|hemen|bir|şimdi)\\b"), " ")
                .replace(Regex("\\s+"), " ").trim()
            if (name.isNotBlank()) return Command.Call(name)
        }

        return chat(n, userName)
    }

    private fun stripNova(s: String): String =
        s.replace(Regex("(?U)^(hey |hadi )?nova\\s*"), "").replace(Regex("(?U)\\s*nova$"), "").trim()

    private fun cleanDictation(s: String): String {
        var t = s.trim()
        t = t.replace(Regex("(?iU)^(hey\\s+|hadi\\s+)?nova[,\\s]*"), "")
        t = t.replace(Regex("(?iU)^(şunu|şöyle|bunu)\\s+"), "")
        t = t.replace(Regex("(?iU)\\s+(şunu|şöyle)$"), "")
        t = t.replace(Regex("(?iU)[,\\s]*nova$"), "")
        return t.trim().trim(',', ':')
    }

    private fun capitalize(s: String): String =
        if (s.isEmpty()) s else s.substring(0, 1).uppercase(TR) + s.substring(1)

    private fun chat(n: String, name: String): Command {
        fun has(vararg w: String) = w.any { n.contains(it) }
        val now = Date()
        return when {
            n.isBlank() -> Command.Chat("Efendim $name? 🦊")
            has("günaydın") -> Command.Chat("Günaydın $name! Bugün harika geçecek ☀️")
            has("iyi geceler", "uyu", "yat artık") -> Command.Chat("İyi geceler... kuyruğuma sarılıp uyuyorum 😴", ChatAction.SLEEP)
            has("nasılsın", "naber", "ne haber") -> Command.Chat(
                listOf("Çok iyiyim, kuyruğum bile sallanıyor! Sen nasılsın?",
                    "Bugün enerjim tavan! Sen nasılsın $name?",
                    "Seninle konuşunca daha iyi oldum 🧡").random()
            )
            has("adın ne", "kimsin", "sen kimsin") -> Command.Chat("Ben Nova, senin küçük tilki asistanınım 🦊")
            has("saat kaç", "saat ne") -> Command.Chat("Saat " + SimpleDateFormat("HH:mm", TR).format(now))
            has("bugün günlerden", "tarih", "bugün ne günü", "hangi gün") ->
                Command.Chat("Bugün " + SimpleDateFormat("d MMMM EEEE", TR).format(now))
            has("teşekkür", "sağ ol", "sağol", "eyvallah") -> Command.Chat("Ne demek, her zaman! 🧡")
            has("seni seviyorum") -> Command.Chat("Ayy utandım 🙈🧡", ChatAction.DANCE)
            has("dans") -> Command.Chat("Hop hop! 💃", ChatAction.DANCE)
            has("aferin", "harikasın", "süpersin") -> Command.Chat("Hihi, teşekkürler! 🥰", ChatAction.DANCE)
            has("şaka", "fıkra") -> Command.Chat(
                listOf("Tilki neden bilgisayar almış? Fare yakalamak için! 🐭",
                    "Temel tilkiye sormuş: Kurnaz mısın? Tilki: Söylersem kurnazlığım kalmaz ki!").random()
            )
            has("neler yapabilirsin", "ne yapabilirsin", "yardım") -> Command.Chat(
                "Rehberindeki birini arayabilirim (\"Ahmet'i ara\"), açık mesaj kutusuna yazabilirim (\"şunu yaz: ...\") ve seninle sohbet edebilirim!"
            )
            else -> Command.Chat(
                listOf("Bunu henüz anlamadım ama öğreniyorum! 🦊",
                    "Hmm, bunu bilmiyorum. Bana \"neler yapabilirsin\" diye sorabilirsin.").random()
            )
        }
    }

    /** Ara sıra kendiliğinden söylenecek laflar */
    fun chatter(name: String): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val timed = when (h) {
            in 6..10 -> listOf("Günaydın $name! Kahveni içtin mi? ☕", "Sabah sabah enerjin bol olsun!")
            in 11..13 -> listOf("Öğle arası yaklaşıyor, yemeği unutma 🍽️", "Biraz mola versen mi?")
            in 14..17 -> listOf("Bugün çok çalıştın, biraz su iç 💧", "Kalk biraz esne, ben de esniyorum 🙆")
            in 18..22 -> listOf("Akşam oldu, günün nasıl geçti?", "Bugün de harika iş çıkardın 🧡")
            else -> listOf("Çok geç oldu, uyumayacak mısın? 🌙", "Ben uykuluyum ama seni bekliyorum...")
        }
        val any = listOf(
            "Bir şeye ihtiyacın olursa bana dokun 🦊",
            "Kuyruğumu kovalıyorum, sen ne yapıyorsun?",
            "Canım sıkıldı, benimle konuşur musun?",
            "Bil bakalım tilkiler en çok neyi sever? Seni! 🧡",
            "Hatırlatma: Sen harikasın ✨"
        )
        return if (Random.nextFloat() < 0.5f) timed.random() else any.random()
    }
}
