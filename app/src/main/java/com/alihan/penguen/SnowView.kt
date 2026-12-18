package com.alihan.penguen

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/**
 * Tüm ekranı kaplayan, dokunmaları geçiren kar katmanı.
 * Telefonu eğince kar o yöne savrulur, sallayınca kar taneleri dağılır.
 */
class SnowView(context: Context) : View(context) {

    private class Flake(
        var x: Float, var y: Float, var r: Float,
        var speed: Float, var phase: Float,
        var vx: Float = 0f, var vy: Float = 0f
    )

    /** Rüzgâr (px/sn) – telefonun eğiminden geliyor */
    var wind = 0f

    private val flakes = ArrayList<Flake>()
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(45, 90, 110, 140) }

    private val count = 60

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (flakes.isEmpty() && w > 0 && h > 0) {
            repeat(count) { flakes.add(newFlake(w, h, anywhere = true)) }
        }
    }

    private fun newFlake(w: Int, h: Int, anywhere: Boolean): Flake {
        val r = (1.5f + Random.nextFloat() * 3.5f) * d
        return Flake(
            x = Random.nextFloat() * w,
            y = if (anywhere) Random.nextFloat() * h else -r * 2f,
            r = r,
            speed = (25f + (r / d) * 12f) * d,
            phase = Random.nextFloat() * 6.28f
        )
    }

    fun burst(power: Float) {
        for (f in flakes) {
            f.vx += (Random.nextFloat() * 2f - 1f) * power * 40f * d
            f.vy -= Random.nextFloat() * power * 25f * d
        }
    }

    fun update(dt: Float) {
        val w = width
        val h = height
        if (w == 0 || h == 0) return
        val damp = (1f - 2f * dt).coerceAtLeast(0f)
        for (f in flakes) {
            f.phase += dt * 1.5f
            f.vx *= damp
            f.vy *= damp
            val sizeFactor = f.r / (5f * d)
            f.x += (wind * sizeFactor + sin(f.phase) * 12f * d + f.vx) * dt
            f.y += (f.speed + f.vy) * dt
            if (f.y > h + f.r) {
                val n = newFlake(w, h, anywhere = false)
                f.x = n.x; f.y = n.y; f.r = n.r; f.speed = n.speed; f.vx = 0f; f.vy = 0f
            }
            if (f.x < -10f * d) f.x += w + 20f * d
            if (f.x > w + 10f * d) f.x -= w + 20f * d
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (f in flakes) {
            // açık renkli ekranlarda da görünsün diye hafif kenar
            canvas.drawCircle(f.x, f.y, f.r + 0.8f * d, edge)
            paint.alpha = (150 + (f.r / d) * 20).toInt().coerceAtMost(255)
            canvas.drawCircle(f.x, f.y, f.r, paint)
        }
    }
}
