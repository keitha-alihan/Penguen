package com.alihan.penguen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Penguenin yaşadığı servis: pencereleri ekler, fiziği ve beyni çalıştırır,
 * sallama sensörünü dinler.
 */
class PenguinService : Service(), SensorEventListener {

    companion object {
        @Volatile var isRunning = false
        const val PREFS = "penguen"
        const val KEY_SNOW = "snow"
        private const val CHANNEL = "penguen_servis"

        private const val GRAVITY = 2600f       // dp/sn²
        private const val WALK_SPEED = 42f      // dp/sn
        private const val MAX_SPEED = 4500f     // dp/sn
        private const val SHAKE_THRESHOLD = 14f // m/sn²
    }

    private lateinit var wm: WindowManager
    private lateinit var penguin: PenguinView
    private lateinit var pParams: WindowManager.LayoutParams
    private var snow: SnowView? = null

    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }
    private var looping = false
    private var lastFrame = 0L

    // ekran
    private var density = 1f
    private var size = 0
    private var screenW = 0
    private var screenH = 0
    private var navH = 0

    // fizik
    private var x = 0f
    private var y = 0f
    private var vx = 0f
    private var vy = 0f
    private var spinSpeed = 0f
    private var stateTimer = 3f
    private var wasShaken = false

    // sensör
    private var sensorManager: SensorManager? = null
    private val grav = FloatArray(3)
    private var gravReady = false
    private var lastShake = 0L

    // dokunma
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var offX = 0f
    private var offY = 0f
    private var tracker: VelocityTracker? = null
    private var touchSlop = 0

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> stopLoop()   // ekran kapalıyken pil harcamasın
                Intent.ACTION_SCREEN_ON -> startLoop()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        density = resources.displayMetrics.density
        size = (96 * density).toInt()
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        measureScreen()

        penguin = PenguinView(this)
        pParams = overlayParams(size, size, touchable = true)
        // Giriş: ekranın üstünden düşerek gelir
        x = screenW / 2f - size / 2f
        y = -size.toFloat()
        pParams.x = x.roundToInt()
        pParams.y = y.roundToInt()
        setMood(Mood.AIR, 0f)
        penguin.setOnTouchListener { _, e -> handleTouch(e); true }
        wm.addView(penguin, pParams)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }

        startLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        setSnow(prefs.getBoolean(KEY_SNOW, true))
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopLoop()
        sensorManager?.unregisterListener(this)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        try { wm.removeView(penguin) } catch (_: Exception) {}
        snow?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        snow = null
        tracker?.recycle()
        tracker = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        measureScreen()   // ekran döndü: zemin ve duvarlar değişti
    }

    // ---------- Pencereler ----------

    private fun overlayParams(w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }

    private fun setSnow(on: Boolean) {
        if (on && snow == null) {
            val v = SnowView(this)
            val lp = overlayParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                touchable = false
            )
            // Android 12+: dokunmaların alttaki uygulamalara geçmesi için en fazla 0.8
            lp.alpha = 0.8f
            wm.addView(v, lp)
            snow = v
            // penguen karın önünde kalsın
            try { wm.removeView(penguin) } catch (_: Exception) {}
            wm.addView(penguin, pParams)
        } else if (!on) {
            val old = snow ?: return
            try { wm.removeView(old) } catch (_: Exception) {}
            snow = null
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Penguen", NotificationManager.IMPORTANCE_MIN)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Penguen ekranında yaşıyor")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    @Suppress("DEPRECATION")
    private fun measureScreen() {
        val dm = DisplayMetrics()
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        display.getRealMetrics(dm)
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        navH = if (id > 0 && screenH > screenW) resources.getDimensionPixelSize(id) else 0
    }

    // Penguenin görünen sınırları (görünüm 100 birim, gövde 26..74, ayak dibi 92, kafa üstü 24)
    private fun floorY() = screenH - navH - size * 0.92f
    private fun minX() = -size * 0.26f
    private fun maxX() = screenW - size * 0.74f
    private fun minY() = -size * 0.24f

    // ---------- Döngü ----------

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!looping) return
            val dt = if (lastFrame == 0L) 0.016f
            else ((frameTimeNanos - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrame = frameTimeNanos
            step(dt)
            choreographer.postFrameCallback(this)
        }
    }

    private fun startLoop() {
        if (looping) return
        looping = true
        lastFrame = 0L
        choreographer.postFrameCallback(frame)
    }

    private fun stopLoop() {
        looping = false
        choreographer.removeFrameCallback(frame)
    }

    private fun step(dt: Float) {
        update(dt)
        val nx = x.roundToInt()
        val ny = y.roundToInt()
        if (nx != pParams.x || ny != pParams.y) {
            pParams.x = nx
            pParams.y = ny
            try { wm.updateViewLayout(penguin, pParams) } catch (_: Exception) {}
        }
        penguin.invalidate()
        snow?.let { it.update(dt); it.invalidate() }
    }

    // ---------- Beyin + fizik ----------

    private fun setMood(m: Mood, duration: Float) {
        penguin.mood = m
        penguin.moodTime = 0f
        stateTimer = duration
    }

    private fun rand(a: Float, b: Float) = a + Random.nextFloat() * (b - a)

    private fun pickNext() {
        val r = Random.nextFloat()
        when {
            r < 0.40f -> {
                if (Random.nextBoolean()) penguin.facing = -penguin.facing
                setMood(Mood.WALK, rand(2f, 6f))
            }
            r < 0.60f -> setMood(Mood.IDLE, rand(2f, 5f))
            r < 0.78f -> setMood(Mood.SIT, rand(4f, 10f))
            r < 0.90f -> setMood(Mood.WAVE, 2f)
            else -> setMood(Mood.SLEEP, rand(10f, 25f))
        }
    }

    private fun update(dt: Float) {
        penguin.tick(dt)
        val floor = floorY()
        val d = density

        when (penguin.mood) {
            Mood.DRAG -> { /* parmağı takip ediyor */ }

            Mood.AIR -> {
                vy += GRAVITY * d * dt
                x += vx * dt
                y += vy * dt
                penguin.spin += spinSpeed * dt
                if (x < minX()) { x = minX(); vx = -vx * 0.6f; spinSpeed = -spinSpeed * 0.7f }
                if (x > maxX()) { x = maxX(); vx = -vx * 0.6f; spinSpeed = -spinSpeed * 0.7f }
                if (y < minY()) { y = minY(); vy = -vy * 0.5f }
                if (y >= floor) {
                    y = floor
                    if (vy > 600f * d) {
                        // zıpla
                        vy = -vy * 0.38f
                        vx *= 0.7f
                        spinSpeed *= 0.6f
                    } else {
                        // yere kondu
                        vx = 0f; vy = 0f; spinSpeed = 0f
                        penguin.spin = 0f
                        if (wasShaken) setMood(Mood.DIZZY, 2.5f) else setMood(Mood.IDLE, rand(1f, 3f))
                        wasShaken = false
                    }
                }
            }

            else -> {
                // Yerdeki hâller: zemin aşağı kaydıysa (ekran döndü) düşsün
                if (y < floor - 2f) {
                    vx = 0f; vy = 0f
                    setMood(Mood.AIR, 0f)
                    return
                }
                y = floor
                if (penguin.mood == Mood.WALK) {
                    x += penguin.facing * WALK_SPEED * d * dt
                    if (x < minX()) { x = minX(); penguin.facing = 1f }
                    if (x > maxX()) { x = maxX(); penguin.facing = -1f }
                }
                x = x.coerceIn(minX(), maxX())
                stateTimer -= dt
                if (stateTimer <= 0f) pickNext()
            }
        }
    }

    // ---------- Dokunma ----------

    private fun addToTracker(e: MotionEvent) {
        // Pencere parmakla birlikte kaydığı için hız ekran koordinatıyla ölçülmeli
        val ev = MotionEvent.obtain(e)
        ev.setLocation(e.rawX, e.rawY)
        tracker?.addMovement(ev)
        ev.recycle()
    }

    private fun handleTouch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                offX = e.rawX - x; offY = e.rawY - y
                dragging = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                addToTracker(e)
            }
            MotionEvent.ACTION_MOVE -> {
                addToTracker(e)
                if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > touchSlop) {
                    dragging = true
                    vx = 0f; vy = 0f; spinSpeed = 0f
                    penguin.spin = 0f
                    setMood(Mood.DRAG, 0f)
                }
                if (dragging) {
                    x = e.rawX - offX
                    y = e.rawY - offY
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                addToTracker(e)
                if (dragging) {
                    // fırlat
                    tracker?.computeCurrentVelocity(1000)
                    val lim = MAX_SPEED * density
                    vx = (tracker?.xVelocity ?: 0f).coerceIn(-lim, lim)
                    vy = (tracker?.yVelocity ?: 0f).coerceIn(-lim, lim)
                    spinSpeed = vx * 0.15f
                    wasShaken = hypot(vx, vy) > 2500f * density
                    setMood(Mood.AIR, 0f)
                } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    onTap()
                }
                dragging = false
                tracker?.recycle()
                tracker = null
            }
        }
    }

    private fun onTap() {
        when (penguin.mood) {
            Mood.SLEEP -> {
                // uyurken dokunulursa irkilip zıplar
                vy = -900f * density
                vx = 0f
                wasShaken = false
                setMood(Mood.AIR, 0f)
            }
            Mood.AIR, Mood.DIZZY -> {}
            else -> {
                setMood(Mood.HAPPY, 1.5f)
                penguin.heartTimer = 1.5f
            }
        }
    }

    // ---------- Sallama ----------

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        if (!gravReady) {
            grav[0] = e.values[0]; grav[1] = e.values[1]; grav[2] = e.values[2]
            gravReady = true
            return
        }
        val a = 0.8f
        for (i in 0..2) grav[i] = a * grav[i] + (1 - a) * e.values[i]
        val lx = e.values[0] - grav[0]
        val ly = e.values[1] - grav[1]
        val lz = e.values[2] - grav[2]

        // Eğime göre kar savrulsun
        snow?.wind = -grav[0] * 12f * density

        val mag = sqrt(lx * lx + ly * ly + lz * lz)
        val now = SystemClock.uptimeMillis()
        if (mag > SHAKE_THRESHOLD && now - lastShake > 350 && penguin.mood != Mood.DRAG) {
            lastShake = now
            val k = 160f * density
            val lim = MAX_SPEED * density
            // Eylemsizlik: telefon sağa giderse penguen sola kayar
            vx = (vx - lx * k).coerceIn(-lim, lim)
            vy = (vy + ly * k - (300f + mag * 25f) * density).coerceIn(-lim, lim)
            spinSpeed += vx * 0.2f
            wasShaken = true
            setMood(Mood.AIR, 0f)
            snow?.burst(mag / 10f)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
