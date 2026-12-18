package com.alihan.nova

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

/** Nova'nın hâlleri */
enum class Mood { IDLE, WALK, SIT, SLEEP, AIR, DRAG, DIZZY, HAPPY, WAVE, LISTEN, HOP, TYPE }

/**
 * Yavru tilki Nova'yı kodla çizen görünüm.
 * 100x100'lük tasarım alanı; zemin y=90, tilkinin ortası x=50.
 */
class FoxView(context: Context) : View(context) {

    var mood = Mood.IDLE
    var facing = 1f
    var spin = 0f
    var time = 0f
    var moodTime = 0f
    var heartTimer = 0f
    var talking = false

    private var blinkTimer = 2f
    private var blinking = false

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val path = Path()

    companion object {
        val FUR = Color.rgb(240, 138, 60)
        val FUR_DARK = Color.rgb(222, 117, 44)
        val CREAM = Color.rgb(255, 243, 227)
        val BROWN = Color.rgb(90, 58, 42)
        val EAR_IN = Color.rgb(255, 214, 196)
        val DARK = Color.rgb(35, 38, 44)
        val MOUTH = Color.rgb(122, 46, 46)
        val CHEEK = Color.argb(150, 247, 140, 160)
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

        val airborne = mood == Mood.AIR || mood == Mood.DRAG || mood == Mood.HOP
        if (!airborne) {
            p.color = SHADOW
            oval(canvas, 50f, 91f, 17f, 3f)
        }

        val t = time
        var bob = 0f
        var tilt = 0f
        var drop = 0f
        var liftL = 0f
        var liftR = 0f
        var wag = sin(t * 3f) * 8f
        var headTilt = 0f
        var earPerk = 0f
        var earDroop = 0f
        var armL = Float.NaN   // NaN = kol görünmüyor
        var armR = Float.NaN
        var dangle = false

        when (mood) {
            Mood.IDLE -> bob = sin(t * 2.5f) * 0.8f
            Mood.WALK -> {
                val s = sin(t * 11f)
                tilt = s * 5f
                liftL = max(0f, s) * 3f
                liftR = max(0f, -s) * 3f
                bob = -abs(s) * 1.5f
                wag = sin(t * 11f) * 12f
            }
            Mood.SIT -> { drop = 5f; bob = sin(t * 2f) * 0.5f; wag = sin(t * 1.5f) * 5f }
            Mood.SLEEP -> {
                drop = 6f; bob = sin(t * 1.6f) * 0.9f
                tilt = 4f; earDroop = 1f; wag = 0f
            }
            Mood.AIR, Mood.DRAG -> {
                dangle = true
                wag = sin(t * 20f) * 18f
                armL = 140f + sin(t * 18f) * 20f
                armR = armL
                if (mood == Mood.DRAG) tilt = sin(t * 3f) * 10f
                earPerk = 4f
            }
            Mood.HOP -> {
                dangle = true
                armL = 150f; armR = 150f
                earPerk = 3f
                wag = 20f
            }
            Mood.DIZZY -> { tilt = sin(t * 4f) * 9f; earDroop = 0.6f }
            Mood.HAPPY -> {
                bob = -abs(sin(moodTime * 9f)) * 9f
                wag = sin(t * 18f) * 20f
                armL = 120f + sin(t * 16f) * 15f; armR = armL
                earPerk = 2f
            }
            Mood.WAVE -> {
                armR = 140f + sin(t * 12f) * 30f
                wag = sin(t * 6f) * 12f
            }
            Mood.LISTEN -> {
                drop = 4f
                headTilt = 10f + sin(t * 1.5f) * 2f
                earPerk = 4f + sin(t * 9f) * 0.8f
                wag = sin(t * 5f) * 6f
            }
            Mood.TYPE -> {
                drop = 3f
                armL = 35f + abs(sin(t * 18f)) * 20f
                armR = 35f + abs(sin(t * 18f + 1.6f)) * 20f
                headTilt = -6f
                wag = sin(t * 8f) * 10f
            }
        }

        canvas.save()
        if (mood == Mood.AIR) canvas.rotate(spin, 50f, 66f) else canvas.rotate(tilt, 50f, 90f)
        canvas.translate(50f, 90f + bob)
        canvas.scale(facing, 1f)
        drawFox(canvas, drop, liftL, liftR, wag, headTilt, earPerk, earDroop, armL, armR, dangle)
        canvas.restore()

        drawEffects(canvas)
        canvas.restore()
    }

    private fun drawFox(
        c: Canvas, drop: Float, liftL: Float, liftR: Float, wag: Float,
        headTilt: Float, earPerk: Float, earDroop: Float,
        armL: Float, armR: Float, dangle: Boolean
    ) {
        // Kuyruk (arkada)
        c.save()
        c.translate(-13f, -9f + drop)
        c.rotate(-50f + wag)
        p.color = FUR_DARK
        oval(c, 0f, -13f, 8.5f, 14.5f)
        p.color = CREAM
        c.drawCircle(0f, -25f, 5.5f, p)
        c.restore()

        // Gövde
        p.color = FUR
        oval(c, 0f, -20f + drop, 17f, 19f)
        p.color = CREAM
        oval(c, 2f, -22f + drop, 9f, 12f)

        // Arka ayaklar
        p.color = BROWN
        if (mood == Mood.SIT || mood == Mood.SLEEP || mood == Mood.LISTEN || mood == Mood.TYPE) {
            oval(c, -7f, -2f, 6f, 3.5f)
            oval(c, 8f, -2f, 6f, 3.5f)
        } else {
            val fy = if (dangle) 2f else -1.5f
            oval(c, -7f, fy - liftL, 5f, 3.5f)
            oval(c, 7f, fy - liftR, 5f, 3.5f)
        }

        // Ön patiler (kollar)
        if (!armL.isNaN()) arm(c, -11f, -28f + drop, armL)
        if (!armR.isNaN()) arm(c, 12f, -28f + drop, -armR)

        // --- Kafa grubu ---
        c.save()
        c.rotate(headTilt, 0f, -32f + drop)
        val hy = -47f + drop

        // Kulaklar
        ear(c, -1f, hy, earPerk, earDroop)
        ear(c, 1f, hy, earPerk, earDroop)

        // Kafa
        p.color = FUR
        oval(c, 0f, hy, 20f, 17.5f)

        val fx = 2f
        // Yanak tüyleri + beyaz ağız bölgesi
        p.color = CREAM
        path.reset()
        path.moveTo(-21f + fx, hy + 4f); path.lineTo(-10f + fx, hy + 1f); path.lineTo(-12f + fx, hy + 12f); path.close()
        path.moveTo(21f + fx, hy + 4f); path.lineTo(10f + fx, hy + 1f); path.lineTo(12f + fx, hy + 12f); path.close()
        c.drawPath(path, p)
        oval(c, fx, hy + 7f, 12f, 8.5f)

        // Yanak pembeliği
        p.color = CHEEK
        oval(c, -11f + fx, hy + 6f, 3.2f, 2f)
        oval(c, 13f + fx, hy + 6f, 3.2f, 2f)

        // Gözler
        drawEye(c, -7f + fx, hy - 1f)
        drawEye(c, 7f + fx, hy - 1f)

        // Burun
        p.color = DARK
        oval(c, fx, hy + 4.5f, 2.4f, 1.7f)

        // Ağız
        stroke.color = DARK
        stroke.strokeWidth = 1f
        when {
            talking -> {
                p.color = MOUTH
                oval(c, fx, hy + 9f, 2.2f, 0.7f + abs(sin(time * 14f)) * 2.2f)
            }
            mood == Mood.AIR || mood == Mood.DRAG -> {
                p.color = MOUTH
                oval(c, fx, hy + 9f, 1.6f, 1.9f)
            }
            else -> {
                rect.set(fx - 3f, hy + 5.5f, fx, hy + 8.5f)
                c.drawArc(rect, 0f, 180f, false, stroke)
                rect.set(fx, hy + 5.5f, fx + 3f, hy + 8.5f)
                c.drawArc(rect, 0f, 180f, false, stroke)
            }
        }
        c.restore()
    }

    /** side: -1 sol kulak, 1 sağ kulak */
    private fun ear(c: Canvas, side: Float, hy: Float, perk: Float, droop: Float) {
        val bx1 = side * 18f; val by1 = hy - 5f
        val bx2 = side * 5f; val by2 = hy - 14f
        val tx = side * (14f + droop * 8f)
        val ty = hy - 31f - perk + droop * 10f
        p.color = FUR
        tri(c, bx1, by1, bx2, by2, tx, ty)
        // iç kulak
        val cx = (bx1 + bx2 + tx) / 3f
        val cy = (by1 + by2 + ty) / 3f
        p.color = EAR_IN
        tri(c, lerp(bx1, cx, 0.45f), lerp(by1, cy, 0.45f),
            lerp(bx2, cx, 0.45f), lerp(by2, cy, 0.45f),
            lerp(tx, cx, 0.35f), lerp(ty, cy, 0.35f))
        // kahverengi uç
        p.color = BROWN
        tri(c, tx, ty, lerp(tx, bx1, 0.32f), lerp(ty, by1, 0.32f), lerp(tx, bx2, 0.32f), lerp(ty, by2, 0.32f))
    }

    private fun arm(c: Canvas, px: Float, py: Float, angle: Float) {
        c.save()
        c.translate(px, py)
        c.rotate(angle)
        p.color = FUR
        rect.set(-3.5f, -1f, 3.5f, 12f)
        c.drawOval(rect, p)
        p.color = BROWN
        c.drawCircle(0f, 11f, 3.3f, p)
        c.restore()
    }

    private fun drawEye(c: Canvas, ex: Float, ey: Float) {
        stroke.color = DARK
        stroke.strokeWidth = 1.6f
        when {
            mood == Mood.SLEEP -> {
                rect.set(ex - 3f, ey - 3f, ex + 3f, ey + 2f)
                c.drawArc(rect, 20f, 140f, false, stroke)
            }
            mood == Mood.HAPPY || mood == Mood.HOP -> {
                rect.set(ex - 3f, ey - 1f, ex + 3f, ey + 4f)
                c.drawArc(rect, 200f, 140f, false, stroke)
            }
            mood == Mood.DIZZY -> {
                c.drawLine(ex - 2.5f, ey - 2.5f, ex + 2.5f, ey + 2.5f, stroke)
                c.drawLine(ex - 2.5f, ey + 2.5f, ex + 2.5f, ey - 2.5f, stroke)
            }
            blinking -> c.drawLine(ex - 2.8f, ey, ex + 2.8f, ey, stroke)
            else -> {
                val big = mood == Mood.AIR || mood == Mood.DRAG || mood == Mood.LISTEN
                p.color = DARK
                oval(c, ex, ey, if (big) 3.6f else 3.2f, if (big) 4.4f else 4f)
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
                    c.drawText("z", 66f + ph * 14f, 40f - ph * 26f, text)
                }
            }
            Mood.DIZZY -> {
                for (i in 0..2) {
                    val a = time * 5f + i * 2.094f
                    star(c, 50f + cos(a) * 17f, 22f + sin(a) * 4f, 3f)
                }
            }
            else -> {}
        }
        if (heartTimer > 0f) {
            text.color = HEART
            text.alpha = (min(1f, heartTimer) * 255).toInt()
            text.textSize = 14f
            c.drawText("♥", 72f, 18f - (1.5f - heartTimer) * 8f, text)
        }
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

    private fun tri(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        path.reset()
        path.moveTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
        c.drawPath(path, p)
    }

    private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

    private fun oval(c: Canvas, cx: Float, cy: Float, rx: Float, ry: Float) {
        rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
        c.drawOval(rect, p)
    }
}
