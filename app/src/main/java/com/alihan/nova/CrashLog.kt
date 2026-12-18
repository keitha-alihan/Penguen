package com.alihan.nova

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Çökmeleri bir dosyaya yazar; uygulama ekranında gösterilir. */
object CrashLog {

    private var installed = false
    private var softCount = 0

    fun file(ctx: Context) = File(ctx.filesDir, "son_hata.txt")

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write(app, e, "ÇÖKME (${t.name})")
            previous?.uncaughtException(t, e)
        }
    }

    /** Uygulamayı kapatmayan hatalar (en fazla birkaç tane kaydedilir) */
    fun soft(ctx: Context, e: Throwable, where: String) {
        if (softCount >= 3) return
        softCount++
        write(ctx, e, where)
    }

    fun write(ctx: Context, e: Throwable, where: String) {
        try {
            val sw = StringWriter()
            e.printStackTrace(PrintWriter(sw))
            val head = SimpleDateFormat("dd.MM HH:mm:ss", Locale.US).format(Date()) +
                    " | $where | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ${Build.MODEL}\n"
            file(ctx).appendText(head + sw.toString().take(4000) + "\n\n")
        } catch (_: Throwable) {
        }
    }

    fun read(ctx: Context): String = try {
        val f = file(ctx)
        if (f.exists()) f.readText().takeLast(6000) else ""
    } catch (_: Throwable) { "" }

    fun clear(ctx: Context) {
        try { file(ctx).delete() } catch (_: Throwable) {}
    }
}
