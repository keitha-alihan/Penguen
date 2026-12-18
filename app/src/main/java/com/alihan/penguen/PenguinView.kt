package com.alihan.penguen

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Penguenin ruh halleri / hareketleri */
enum class Mood { IDLE, WALK, SIT, SLEEP, AIR, DRAG, DIZZY, HAPPY, WAVE }

/**
 * Penguen yavrusunu kodla çizen görünüm. Hiç resim dosyası yok;
 * her şey 100x100'lük bir tasarım alanında çiziliyor ve ölçekleniyor.
 * Zemin çizgisi y=90, penguenin merkezi x=50.
 */
class PenguinView(context: Context) : View(context) {

    var mood = Mood.IDLE
    var facing = 1f        // 1 = sağa bakıyor, -1 = sola
    var spin = 0f          // havadayken dönme açısı (derece)
    var time = 0f          // animasyon saati (sn)
    var moodTime = 0f      // bu ruh haline geçeli kaç sn oldu
    var heartTimer = 0f    // kalp efekti süresi

    private var blinkTimer = 2f
    private var blinking = false

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val path = Path()

    companion object {
        val BODY = Color.rgb(169, 178, 188)     // tüylü gri gövde
        val BELLY = Color.rgb(217, 222, 227)
        val FLIPPER = Color.rgb(142, 152, 163)
        val HEAD = Color.rgb(46, 51, 59)
        val DARK = Color.rgb(35, 38, 44)
        val ORANGE = Color.rgb(242, 166, 90)
        val CHEEK = Color.argb(170, 247, 168, 184)
        val STAR = Color.rgb(255, 213, 79)
        val ZZZ = Color.rgb(91, 125, 177)
        val HEART = Color.rgb(255, 107, 138)
        val SHADOW = Color.argb(35, 0, 0, 0)
    }

    fun tick(dt: Float) {
        time += dt
        moodTime += dt
        if (heartTimer > 0f) heartTimer -= dt
        blinkTimer -= dt
        if (blinking) {
            if (blinkTimer <= 0f) {
                blinking = false
                blinkTimer = 2f + Random.nextFloat() * 3f
            }
        } else if (blinkTimer <= 0f) {
            blinking = true
            blinkTimer = 0.12f
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val u = width / 100f
        canvas.save()
        canvas.scale(u, u)

        // Yerdeyken gölge
        if (mood != Mood.AIR && mood != Mood.DRAG) {
            p.color = SHADOW
            oval(canvas, 50f, 91f, 17f, 3f)
        }

        // --- Poz hesapla ---
        val t = time
        var bob = 0f
        var tilt = 0f
        var drop = 0f
        var liftL = 0f
        var liftR = 0f
        var flipL = 12f
        var flipR = 12f
        var dangle = false
        when (mood) {
            Mood.IDLE -> {
                bob = sin(t * 2.5f) * 0.8f
                flipL = 12f + sin(t * 2.5f) * 3f; flipR = flipL
            }
            Mood.WALK -> {
                val s = sin(t * 11f)
                tilt = s * 7f
                liftL = max(0f, s) * 3f
                liftR = max(0f, -s) * 3f
                bob = -abs(s) * 1.5f
                flipL = 18f + s * 6f; flipR = 18f - s * 6f
            }
            Mood.SIT -> {
                drop = 5f; flipL = 8f; flipR = 8f
                bob = sin(t * 2f) * 0.5f
            }
            Mood.SLEEP -> {
                drop = 6f; flipL = 5f; flipR = 5f
                bob = sin(t * 1.6f) * 0.9f
                tilt = 4f
            }
            Mood.AIR -> {
                dangle = true
                val f = sin(t * 22f) * 22f
                flipL = 120f + f; flipR = flipL
            }
            Mood.DRAG -> {
                dangle = true
                tilt = sin(t * 3f) * 10f
                flipL = 100f + sin(t * 14f) * 25f; flipR = flipL
            }
            Mood.DIZZY -> {
                tilt = sin(t * 4f) * 9f
                flipL = 25f; flipR = 25f
            }
            Mood.HAPPY -> {
                bob = -abs(sin(moodTime * 9f)) * 9f
                val f = sin(t * 16f) * 18f
                flipL = 70f + f; flipR = flipL
            }
            Mood.WAVE -> {
                flipL = 12f
                flipR = 110f + sin(t * 12f) * 30f
            }
        }

        canvas.save()
        if (mood == Mood.AIR) canvas.rotate(spin, 50f, 66f) else canvas.rotate(tilt, 50f, 90f)
        canvas.translate(50f, 90f + bob)
        canvas.scale(facing, 1f)
        drawPenguin(canvas, drop, liftL, liftR, flipL, flipR, dangle)
        canvas.restore()

        drawEffects(canvas)
        canvas.restore()
    }

    /** Ayak ortası (0,0) noktasında, yukarısı negatif y. */
    private fun drawPenguin(
        c: Canvas, drop: Float, liftL: Float, liftR: Float,
        flipL: Float, flipR: Float, dangle: Boolean
    ) {
        // Gövde + tüy kabarıklıkları
        p.color = BODY
        oval(c, 0f, -24f + drop, 21f, 24f)
        c.drawCircle(-19f, -34f + drop, 5f, p)
        c.drawCircle(19f, -34f + drop, 5f, p)
        c.drawCircle(-21f, -22f + drop, 4.5f, p)
        c.drawCircle(21f, -22f + drop, 4.5f, p)
        c.drawCircle(-17f, -10f + drop, 4.5f, p)
        c.drawCircle(17f, -10f + drop, 4.5f, p)

        // Karın
        p.color = BELLY
        oval(c, 0f, -17f + drop, 14f, 15f)

        // Ayaklar
        p.color = ORANGE
        if (mood == Mood.SIT || mood == Mood.SLEEP) {
            oval(c, -9f, -2f, 6.5f, 3.2f)
            oval(c, 9f, -2f, 6.5f, 3.2f)
        } else {
            val fy = if (dangle) 2f else -1f
            oval(c, -8f, fy - liftL, 6f, 3f)
            oval(c, 8f, fy - liftR, 6f, 3f)
        }

        // Kanatçıklar (sol dışa = +açı, sağ dışa = -açı)
        p.color = FLIPPER
        flipper(c, -19f, -30f + drop, flipL)
        flipper(c, 19f, -30f + drop, -flipR)

        // Kafa
        p.color = HEAD
        c.drawCircle(0f, -48f + drop, 18f, p)

        // Beyaz yüz maskesi (baktığı yöne biraz kayık)
        val fx = 2f
        p.color = Color.WHITE
        c.drawCircle(-6f + fx, -46f + drop, 8.5f, p)
        c.drawCircle(6f + fx, -46f + drop, 8.5f, p)
        oval(c, fx, -41f + drop, 10f, 7f)

        // Yanaklar
        p.color = CHEEK
        oval(c, -11f + fx, -40f + drop, 3.2f, 2f)
        oval(c, 11f + fx, -40f + drop, 3.2f, 2f)

        // Gözler
        drawEye(c, -5.5f + fx, -47f + drop)
        drawEye(c, 5.5f + fx, -47f + drop)

        // Gaga
        p.color = ORANGE
        path.reset()
        path.moveTo(fx - 2.5f, -42.5f + drop)
        path.lineTo(fx + 2.5f, -42.5f + drop)
        path.lineTo(fx, -39.5f + drop)
        path.close()
        c.drawPath(path, p)

        // Havadayken şaşkın "o" ağız
        if (mood == Mood.AIR || mood == Mood.DRAG) {
            p.color = DARK
            oval(c, fx, -37.3f + drop, 1.5f, 1.7f)
        }
    }

    private fun drawEye(c: Canvas, ex: Float, ey: Float) {
        stroke.color = DARK
        stroke.strokeWidth = 1.6f
        when {
            mood == Mood.SLEEP -> {           // kapalı göz ︶
                rect.set(ex - 3f, ey - 3f, ex + 3f, ey + 2f)
                c.drawArc(rect, 20f, 140f, false, stroke)
            }
            mood == Mood.HAPPY -> {           // mutlu göz ^
                rect.set(ex - 3f, ey - 1f, ex + 3f, ey + 4f)
                c.drawArc(rect, 200f, 140f, false, stroke)
            }
            mood == Mood.DIZZY -> {           // sersem X göz
                c.drawLine(ex - 2.5f, ey - 2.5f, ex + 2.5f, ey + 2.5f, stroke)
                c.drawLine(ex - 2.5f, ey + 2.5f, ex + 2.5f, ey - 2.5f, stroke)
            }
            blinking -> c.drawLine(ex - 2.8f, ey, ex + 2.8f, ey, stroke)
            else -> {
                val big = mood == Mood.AIR || mood == Mood.DRAG
                p.color = DARK
                oval(c, ex, ey, if (big) 3.8f else 3.2f, if (big) 4.6f else 4f)
                p.color = Color.WHITE
                c.drawCircle(ex + 1f, ey - 1.6f, if (big) 1.5f else 1.2f, p)
            }
        }
    }

    private fun drawEffects(c: Canvas) {
        when (mood) {
            Mood.SLEEP -> {
                for (i in 0..2) {
                    val ph = (time * 0.5f + i / 3f) % 1f
                    text.color = ZZZ
                    text.alpha = ((1f - ph) * 255).toInt()
                    text.textSize = 7f + ph * 6f
                    c.drawText("z", 64f + ph * 14f, 42f - ph * 28f, text)
                }
            }
            Mood.DIZZY -> {
                for (i in 0..2) {
                    val a = time * 5f + i * 2.094f
                    star(c, 50f + cos(a) * 16f, 22f + sin(a) * 4f, 3f)
                }
            }
            else -> {}
        }
        if (heartTimer > 0f) {
            text.color = HEART
            text.alpha = (min(1f, heartTimer) * 255).toInt()
            text.textSize = 14f
            c.drawText("♥", 68f, 20f - (1.5f - heartTimer) * 8f, text)
        }
    }

    private fun flipper(c: Canvas, px: Float, py: Float, angle: Float) {
        c.save()
        c.translate(px, py)
        c.rotate(angle)
        rect.set(-4f, -2f, 4f, 16f)
        c.drawOval(rect, p)
        c.restore()
    }

    private fun star(c: Canvas, cx: Float, cy: Float, r: Float) {
        path.reset()
        for (k in 0 until 10) {
            val rr = if (k % 2 == 0) r else r * 0.45f
            val ang = (-PI / 2 + k * PI / 5).toFloat()
            val px = cx + cos(ang) * rr
            val py = cy + sin(ang) * rr
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        p.color = STAR
        c.drawPath(path, p)
    }

    private fun oval(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float) {
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
        c.drawOval(rect, p)
    }
}
