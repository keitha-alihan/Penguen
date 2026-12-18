package com.alihan.nova

import android.content.Context
import android.os.SystemClock
import android.provider.ContactsContract
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Rehberde esnek isim arama: ekleri, yanlış duyulan harfleri tolere eder. */
object ContactMatcher {

    data class Contact(val name: String, val number: String)
    data class Match(val contact: Contact, val score: Float)

    private val TR = Locale("tr", "TR")
    private var cache: List<Contact> = emptyList()
    private var cacheTime = 0L

    fun fold(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase(TR)) {
            val c = when (ch) {
                'ı' -> 'i'; 'ş' -> 's'; 'ğ' -> 'g'; 'ü' -> 'u'; 'ö' -> 'o'; 'ç' -> 'c'
                'â' -> 'a'; 'î' -> 'i'; 'û' -> 'u'
                else -> ch
            }
            if (c.isLetterOrDigit() || c == ' ') sb.append(c)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun lev(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    private fun sim(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        return 1f - lev(a, b).toFloat() / max(a.length, b.length)
    }

    // Türkçe hâl ekleri (ı/i/u/ü harfleri sadeleştirilmiş hâlde)
    private val suffixes = listOf(
        "yla", "yle", "ya", "ye", "yi", "yu", "ni", "nu", "na", "ne", "la", "le", "i", "u", "a", "e"
    )

    private fun variants(word: String): Set<String> {
        val out = linkedSetOf(word)
        for (suf in suffixes) {
            if (word.endsWith(suf) && word.length - suf.length >= 3) out.add(word.dropLast(suf.length))
        }
        return out
    }

    /** Söylenen ifadeyi (ör. "medine hanimi") bir rehber adına (ör. "Medine Hanım") ne kadar benziyor */
    fun score(spoken: String, contactName: String): Float {
        val sp = fold(spoken)
        val cn = fold(contactName)
        if (sp.isEmpty() || cn.isEmpty()) return 0f
        val sTok = sp.split(' ')
        val cTok = cn.split(' ')
        var best = sim(sp, cn)

        // son kelimedeki eki at: "medine hanimi" -> "medine hanim"
        for (v in variants(sTok.last())) {
            val phrase = (sTok.dropLast(1) + v).joinToString(" ")
            best = max(best, sim(phrase, cn))
            if (cn.startsWith(phrase) && phrase.length >= 3) best = max(best, 0.86f)
            // tek kelime söylendiyse rehberdeki herhangi bir kelimeye (ad/soyad) benzesin
            if (sTok.size == 1) {
                for ((i, t) in cTok.withIndex()) {
                    val w = if (i == 0) 0.93f else 0.88f
                    best = max(best, sim(v, t) * w)
                }
            }
        }
        // birden fazla kelime: kelime kelime ortalama
        if (sTok.size >= 2 && cTok.size >= 2) {
            val n = min(sTok.size, cTok.size)
            var sum = 0f
            for (i in 0 until n) {
                val s = if (i == sTok.size - 1) variants(sTok[i]).maxOf { sim(it, cTok[i]) } else sim(sTok[i], cTok[i])
                sum += s
            }
            best = max(best, sum / n * 0.97f)
        }
        return best
    }

    fun contacts(ctx: Context): List<Contact> {
        val now = SystemClock.elapsedRealtime()
        if (cache.isNotEmpty() && now - cacheTime < 5 * 60_000) return cache
        val list = ArrayList<Contact>()
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ), null, null, null
            )?.use { c ->
                val iN = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val iP = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (iN >= 0 && iP >= 0) {
                    while (c.moveToNext()) {
                        val n = c.getString(iN) ?: continue
                        val p = c.getString(iP) ?: continue
                        list.add(Contact(n, p))
                    }
                }
            }
        } catch (t: Throwable) {
            CrashLog.soft(ctx, t, "rehber okuma")
        }
        // aynı kişinin aynı numarası iki kez gelmesin
        cache = list.distinctBy { it.name + "|" + it.number.filter { ch -> ch.isDigit() }.takeLast(10) }
        cacheTime = now
        return cache
    }

    /** Birkaç duyulma ihtimalini (Google'ın alternatifleri) dener, en iyi iki farklı kişiyi döndürür */
    fun find(ctx: Context, spokenOptions: List<String>): List<Match> {
        val all = contacts(ctx)
        val bestByName = HashMap<String, Match>()
        for (c in all) {
            var s = 0f
            for (sp in spokenOptions) s = max(s, score(sp, c.name))
            val prev = bestByName[c.name]
            if (prev == null || s > prev.score) bestByName[c.name] = Match(c, s)
        }
        return bestByName.values.sortedByDescending { it.score }.take(3)
    }
}
