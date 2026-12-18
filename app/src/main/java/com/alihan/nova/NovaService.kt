package com.alihan.nova

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.DisplayMetrics
import android.view.Choreographer
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Nova'nın yaşadığı servis: ekrandaki tilki, konuşma balonu, fizik,
 * sesli dinleme/konuşma, arama ve yazma.
 */
class NovaService : Service(), SensorEventListener, TextToSpeech.OnInitListener {

    companion object {
        @Volatile var isRunning = false
        const val PREFS = "nova"
        const val KEY_NAME = "name"
        const val KEY_VOICE = "voice"
        const val KEY_CHATTER = "chatter"
        private const val CHANNEL = "nova_servis"

        private const val GRAVITY = 2600f
        private const val WALK_SPEED = 40f
        private const val MAX_SPEED = 4500f
        private const val SHAKE_THRESHOLD = 14f
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var fox: FoxView
    private lateinit var fParams: WindowManager.LayoutParams
    private lateinit var bubble: TextView
    private lateinit var bParams: WindowManager.LayoutParams

    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }
    private var looping = false
    private var lastFrame = 0L

    // ekran
    private var density = 1f
    private var size = 0
    private var screenW = 0
    private var screenH = 0
    private var navH = 0
    private var keyboardTop: Int? = null
    private var kbCheckTimer = 0f

    // fizik
    private var x = 0f
    private var y = 0f
    private var vx = 0f
    private var vy = 0f
    private var spinSpeed = 0f
    private var stateTimer = 3f
    private var wasShaken = false

    // zıplama (belirli bir noktaya)
    private var hopFromX = 0f
    private var hopFromY = 0f
    private var hopToX = 0f
    private var hopToY = 0f
    private var hopT = 0f
    private var hopDur = 0.6f
    private var hopHeight = 0f
    private var afterHop: (() -> Unit)? = null

    // konuşma
    private var bubbleTimer = 0f
    private var talkTimer = 0f
    private var chatterTimer = 150f
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var cancelledByUs = false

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
                Intent.ACTION_SCREEN_OFF -> { stopLoop(); if (listening) stopListening() }
                Intent.ACTION_SCREEN_ON -> startLoop()
            }
        }
    }

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private fun userName() = prefs.getString(KEY_NAME, "Alihan")?.ifBlank { "Alihan" } ?: "Alihan"
    private fun voiceOn() = prefs.getBoolean(KEY_VOICE, true)
    private fun chatterOn() = prefs.getBoolean(KEY_CHATTER, true)
    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun onBind(intent: Intent?): IBinder? = null

    // =====================================================================
    // Yaşam döngüsü
    // =====================================================================

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        isRunning = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        density = resources.displayMetrics.density
        size = (100 * density).toInt()
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        measureScreen()

        // Konuşma balonu (tilkinin arkasında kalsın diye önce eklenir)
        bubble = TextView(this).apply {
            setTextColor(Color.rgb(46, 51, 59))
            textSize = 15f
            maxWidth = (250 * density).toInt()
            val ph = (14 * density).toInt()
            val pv = (10 * density).toInt()
            setPadding(ph, pv, ph, pv)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 18 * density
                setStroke((2 * density).toInt(), Color.rgb(240, 138, 60))
            }
            visibility = View.GONE
            setOnClickListener { hideBubble() }
        }
        bParams = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        wm.addView(bubble, bParams)

        // Tilki – ekranın üstünden düşerek gelir
        fox = FoxView(this)
        fParams = overlayParams(size, size)
        x = screenW / 2f - size / 2f
        y = -size.toFloat()
        fParams.x = x.roundToInt()
        fParams.y = y.roundToInt()
        setMood(Mood.AIR, 0f)
        fox.setOnTouchListener { _, e -> handleTouch(e); true }
        wm.addView(fox, fParams)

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

        try {
            tts = TextToSpeech(this, this)
        } catch (t: Throwable) {
            CrashLog.soft(this, t, "ses motoru")
        }
        chatterTimer = rand(90f, 200f)

        startLoop()
        handler.postDelayed({
            if (isRunning) say("Merhaba ${userName()}! Ben Nova 🦊 Benimle konuşmak için bana dokun.")
        }, 1800)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        stopLoop()
        handler.removeCallbacksAndMessages(null)
        sensorManager?.unregisterListener(this)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        try { wm.removeView(fox) } catch (_: Exception) {}
        try { wm.removeView(bubble) } catch (_: Exception) {}
        tracker?.recycle()
        tracker = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        measureScreen()
    }

    // =====================================================================
    // Pencereler
    // =====================================================================

    private fun overlayParams(w: Int, h: Int): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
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

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Nova", NotificationManager.IMPORTANCE_MIN)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Nova ekranında 🦊")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        val mic = granted(Manifest.permission.RECORD_AUDIO)
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                if (mic) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                startForeground(1, n, type)
            } else if (Build.VERSION.SDK_INT >= 30 && mic) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(1, n)
            }
        } catch (e: Exception) {
            CrashLog.soft(this, e, "ön plan (mikrofonlu)")
            // Mikrofon türü reddedilirse (ör. arka plandan yeniden başlatma) mikrofonsuz devam
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(1, n)
                }
            } catch (e2: Exception) {
                CrashLog.write(this, e2, "ön plan (mikrofonsuz)")
                throw e2
            }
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

    private fun floorLine(): Float = (keyboardTop ?: (screenH - navH)).toFloat()
    private fun floorY() = floorLine() - size * 0.92f
    private fun minX() = -size * 0.22f
    private fun maxX() = screenW - size * 0.78f
    private fun minY() = -size * 0.12f

    // =====================================================================
    // Döngü
    // =====================================================================

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!looping) return
            val dt = if (lastFrame == 0L) 0.016f
            else ((frameTimeNanos - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrame = frameTimeNanos
            try {
                step(dt)
            } catch (t: Throwable) {
                CrashLog.soft(this@NovaService, t, "kare döngüsü")
            }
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
        kbCheckTimer -= dt
        if (kbCheckTimer <= 0f) {
            kbCheckTimer = 0.4f
            keyboardTop = NovaAccessibilityService.instance?.keyboardTop()
        }

        update(dt)

        val nx = x.roundToInt()
        val ny = y.roundToInt()
        if (nx != fParams.x || ny != fParams.y) {
            fParams.x = nx
            fParams.y = ny
            try { wm.updateViewLayout(fox, fParams) } catch (_: Exception) {}
        }
        fox.invalidate()
        updateBubble(dt)
    }

    // =====================================================================
    // Konuşma balonu + ses
    // =====================================================================

    private fun say(text: String, speak: Boolean = voiceOn()) {
        bubble.text = text
        bubble.visibility = View.VISIBLE
        bubbleTimer = max(3f, text.length * 0.075f + 1.8f)
        var spoke = false
        if (speak && ttsReady) {
            try {
                val clean = text.filter { it.isLetterOrDigit() || it.isWhitespace() || it in ".,!?'\"():-" }
                tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "nova" + SystemClock.uptimeMillis())
                spoke = true
            } catch (t: Throwable) {
                CrashLog.soft(this, t, "konuşma")
            }
        }
        if (!spoke) {
            talkTimer = min(3f, text.length * 0.05f)
        }
    }

    private fun showListeningBubble(text: String) {
        bubble.text = text
        bubble.visibility = View.VISIBLE
        bubbleTimer = 30f
    }

    private fun hideBubble() {
        bubble.visibility = View.GONE
        bubbleTimer = 0f
    }

    private fun updateBubble(dt: Float) {
        if (talkTimer > 0f) {
            talkTimer -= dt
            if (talkTimer <= 0f && !(tts?.isSpeaking ?: false)) fox.talking = false
            else fox.talking = true
        }
        if (bubble.visibility != View.VISIBLE) return
        if (!listening) {
            bubbleTimer -= dt
            if (bubbleTimer <= 0f) { hideBubble(); return }
        }
        val bw = bubble.width
        val bh = bubble.height
        if (bw == 0 || bh == 0) return
        val margin = 6 * density
        val bx = (x + size * 0.5f - bw / 2f).coerceIn(margin, max(margin, screenW - bw - margin))
        var by = y + size * 0.06f - bh
        if (by < 28 * density) by = y + size * 0.95f
        val ix = bx.roundToInt()
        val iy = by.roundToInt()
        if (ix != bParams.x || iy != bParams.y) {
            bParams.x = ix
            bParams.y = iy
            try { wm.updateViewLayout(bubble, bParams) } catch (_: Exception) {}
        }
    }

    override fun onInit(status: Int) {
        try { initTts(status) } catch (t: Throwable) { CrashLog.soft(this, t, "ses motoru açılış") }
    }

    private fun initTts(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val t = tts ?: return
        val r = t.setLanguage(NovaBrain.TR)
        ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        t.setPitch(1.4f)
        t.setSpeechRate(1.05f)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { handler.post { fox.talking = true } }
            override fun onDone(utteranceId: String?) { handler.post { fox.talking = false } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { handler.post { fox.talking = false } }
        })
    }

    // =====================================================================
    // Dinleme
    // =====================================================================

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { showListeningBubble("Dinliyorum... 👂") }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { showListeningBubble("Hmm... 🤔") }
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!t.isNullOrBlank()) showListeningBubble("“$t”")
        }

        override fun onResults(results: Bundle?) {
            listening = false
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (t.isNullOrBlank()) {
                setMood(Mood.IDLE, rand(2f, 4f))
                say("Seni duyamadım, bana tekrar dokunup söyler misin?")
            } else {
                handleSpeech(t)
            }
        }

        override fun onError(error: Int) {
            val wasOurs = cancelledByUs
            cancelledByUs = false
            listening = false
            if (fox.mood == Mood.LISTEN) setMood(Mood.IDLE, rand(2f, 4f))
            if (wasOurs) return
            val msg = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    "Seni duyamadım, bana tekrar dokunup söyler misin?"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Seni duymam için mikrofon izni lazım. Nova uygulamasından izin verir misin?"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "İnternet yok gibi, seni anlayamadım 😔"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Bir saniye, kulaklarım meşgul. Tekrar dener misin?"
                else -> "Bir şeyler ters gitti, tekrar dener misin?"
            }
            say(msg)
        }
    }

    private fun startListening() {
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            say("Seni duyabilmem için mikrofon izni lazım. Nova uygulamasını açıp izin verir misin?")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            say("Bu telefonda ses tanıma bulamadım 😔 Google uygulaması yüklü mü?")
            return
        }
        tts?.stop()
        fox.talking = false
        talkTimer = 0f
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(recognitionListener)
            }
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        listening = true
        cancelledByUs = false
        if (fox.mood != Mood.AIR && fox.mood != Mood.HOP) setMood(Mood.LISTEN, 999f)
        showListeningBubble("Dinliyorum... 👂")
        try {
            recognizer?.startListening(i)
        } catch (_: Exception) {
            listening = false
            setMood(Mood.IDLE, 2f)
            say("Kulaklarım açılmadı, tekrar dener misin?")
        }
    }

    private fun stopListening() {
        cancelledByUs = true
        try { recognizer?.cancel() } catch (_: Exception) {}
        listening = false
        if (fox.mood == Mood.LISTEN) setMood(Mood.IDLE, rand(2f, 4f))
        hideBubble()
    }

    private fun handleSpeech(text: String) {
        when (val c = NovaBrain.parse(text, userName())) {
            is Command.Call -> doCall(c.name)
            is Command.Write -> doWrite(c.text)
            is Command.Chat -> {
                say(c.reply)
                when (c.action) {
                    ChatAction.SLEEP -> setMood(Mood.SLEEP, 25f)
                    ChatAction.DANCE -> { setMood(Mood.HAPPY, 2f); fox.heartTimer = 1.5f }
                    ChatAction.NONE -> setMood(Mood.IDLE, rand(3f, 5f))
                }
            }
        }
    }

    // =====================================================================
    // Arama
    // =====================================================================

    private fun doCall(spoken: String) {
        if (!granted(Manifest.permission.READ_CONTACTS)) {
            setMood(Mood.IDLE, 3f)
            say("Rehberine bakabilmem için izin lazım. Nova uygulamasından izinleri açar mısın?")
            return
        }
        val match = findContact(spoken)
        if (match == null) {
            setMood(Mood.IDLE, 3f)
            say("Rehberinde \"$spoken\" diye birini bulamadım 🤔")
            return
        }
        setMood(Mood.WAVE, 2f)
        say("${match.first} aranıyor... 📞")
        handler.postDelayed({ placeCall(match.second) }, 1600)
    }

    private fun placeCall(number: String) {
        val uri = Uri.parse("tel:" + Uri.encode(number))
        val action = if (granted(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        try {
            startActivity(Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            say("Aramayı başlatamadım 😔")
        }
    }

    private fun findContact(spoken: String): Pair<String, String>? {
        val s = NovaBrain.norm(spoken)
        if (s.isEmpty()) return null
        var best: Pair<String, String>? = null
        var bestScore = 0
        try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                val iN = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val iP = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (iN < 0 || iP < 0) return@use
                while (c.moveToNext()) {
                    val dn = c.getString(iN) ?: continue
                    val num = c.getString(iP) ?: continue
                    val cn = NovaBrain.norm(dn)
                    if (cn.isEmpty()) continue
                    val first = cn.substringBefore(' ')
                    // "ahmeti" -> "ahmet", "medine hanımı" -> "medine hanım" gibi ekleri tolere et
                    val score = when {
                        s == cn -> 1000 + cn.length
                        s.startsWith(cn) && s.length - cn.length <= 4 -> 800 + cn.length
                        s.length >= 3 && cn.startsWith(s) -> 600 + s.length
                        first.length >= 3 && (s == first ||
                                (s.startsWith(first) && s.length - first.length <= 4)) -> 400 + first.length
                        else -> 0
                    }
                    if (score > bestScore) {
                        bestScore = score
                        best = dn to num
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }
        return best
    }

    // =====================================================================
    // Yazma (klavyeye zıpla + yaz)
    // =====================================================================

    private fun doWrite(text: String) {
        val a11y = NovaAccessibilityService.instance
        if (a11y == null) {
            setMood(Mood.IDLE, 3f)
            say("Yazabilmem için \"Nova klavye yardımcısı\"nı açman lazım. Nova uygulamasındaki 3. adıma bak 🦊")
            return
        }
        val node = a11y.focusedInput()
        if (node == null) {
            setMood(Mood.IDLE, 3f)
            say("Önce mesaj yazacağın yere dokun, klavye açılsın; sonra bana söyle ✍️")
            return
        }
        keyboardTop = a11y.keyboardTop()
        val targetX = minX() + size * 0.05f
        val targetY = floorY()
        say("Tamam, yazıyorum! ✍️")
        startHop(targetX, targetY, 0.7f) {
            setMood(Mood.TYPE, 999f)
            typeText(a11y, node, text)
        }
    }

    private fun typeText(a11y: NovaAccessibilityService, node: AccessibilityNodeInfo, text: String) {
        val base = a11y.existingText(node)
        val prefix = if (base.isEmpty() || base.endsWith(" ")) base else "$base "
        val total = text.length
        val stepLen = max(1, ceil(total / 70.0).toInt())
        var i = 0
        val r = object : Runnable {
            override fun run() {
                i = min(total, i + stepLen)
                val ok = a11y.setText(node, prefix + text.substring(0, i))
                if (!ok && i <= stepLen) {
                    setMood(Mood.IDLE, 3f)
                    say("Bu kutuya yazamadım 😔 Mesaj kutusuna dokunup tekrar dener misin?")
                    return
                }
                if (i < total) {
                    handler.postDelayed(this, 45)
                } else {
                    setMood(Mood.HAPPY, 1.6f)
                    fox.heartTimer = 1.5f
                    say("Yazdım! Göndermeyi sana bırakıyorum 😊")
                }
            }
        }
        handler.post(r)
    }

    // =====================================================================
    // Beyin + fizik
    // =====================================================================

    private fun setMood(m: Mood, duration: Float) {
        fox.mood = m
        fox.moodTime = 0f
        stateTimer = duration
    }

    private fun rand(a: Float, b: Float) = a + Random.nextFloat() * (b - a)

    private fun startHop(tx: Float, ty: Float, dur: Float, then: () -> Unit) {
        hopFromX = x; hopFromY = y
        hopToX = tx; hopToY = ty
        hopT = 0f
        hopDur = dur
        hopHeight = 60 * density + max(0f, y - ty) * 0.25f
        vx = 0f; vy = 0f; spinSpeed = 0f
        fox.spin = 0f
        fox.facing = if (tx >= x) 1f else -1f
        afterHop = then
        setMood(Mood.HOP, 999f)
    }

    private fun pickNext() {
        val r = Random.nextFloat()
        if (keyboardTop != null) {
            // Klavye açıkken pek gezmesin, yazmana engel olmasın
            when {
                r < 0.6f -> setMood(Mood.SIT, rand(5f, 12f))
                r < 0.85f -> setMood(Mood.IDLE, rand(3f, 6f))
                else -> setMood(Mood.WAVE, 2f)
            }
            return
        }
        when {
            r < 0.40f -> {
                if (Random.nextBoolean()) fox.facing = -fox.facing
                setMood(Mood.WALK, rand(2f, 6f))
            }
            r < 0.60f -> setMood(Mood.IDLE, rand(2f, 5f))
            r < 0.78f -> setMood(Mood.SIT, rand(4f, 10f))
            r < 0.90f -> setMood(Mood.WAVE, 2f)
            else -> setMood(Mood.SLEEP, rand(10f, 25f))
        }
    }

    private fun backToGround() =
        setMood(if (listening) Mood.LISTEN else Mood.IDLE, if (listening) 999f else rand(1f, 3f))

    private fun update(dt: Float) {
        fox.tick(dt)
        val floor = floorY()
        val d = density

        when (fox.mood) {
            Mood.DRAG -> {}

            Mood.HOP -> {
                hopT += dt
                val f = min(1f, hopT / hopDur)
                x = hopFromX + (hopToX - hopFromX) * f
                y = hopFromY + (hopToY - hopFromY) * f - sin(PI.toFloat() * f) * hopHeight
                if (f >= 1f) {
                    x = hopToX; y = hopToY
                    val cb = afterHop
                    afterHop = null
                    if (cb != null) cb() else backToGround()
                }
            }

            Mood.AIR -> {
                vy += GRAVITY * d * dt
                x += vx * dt
                y += vy * dt
                fox.spin += spinSpeed * dt
                if (x < minX()) { x = minX(); vx = -vx * 0.6f; spinSpeed = -spinSpeed * 0.7f }
                if (x > maxX()) { x = maxX(); vx = -vx * 0.6f; spinSpeed = -spinSpeed * 0.7f }
                if (y < minY()) { y = minY(); vy = -vy * 0.5f }
                if (y >= floor) {
                    y = floor
                    if (vy > 600f * d) {
                        vy = -vy * 0.38f
                        vx *= 0.7f
                        spinSpeed *= 0.6f
                    } else {
                        vx = 0f; vy = 0f; spinSpeed = 0f
                        fox.spin = 0f
                        if (wasShaken) setMood(Mood.DIZZY, 2.5f) else backToGround()
                        wasShaken = false
                    }
                }
            }

            else -> {
                if (y < floor - 2f) {          // zemin aşağı indi (klavye kapandı / ekran döndü)
                    vx = 0f; vy = 0f
                    setMood(Mood.AIR, 0f)
                    return
                }
                if (y > floor + 2f) {          // zemin yükseldi (klavye açıldı): üstüne zıpla
                    val keep = fox.mood
                    startHop(x, floor, 0.5f) {
                        if (keep == Mood.TYPE || keep == Mood.LISTEN) setMood(keep, 999f) else backToGround()
                    }
                    return
                }
                y = floor
                if (fox.mood == Mood.WALK) {
                    x += fox.facing * WALK_SPEED * d * dt
                    if (x < minX()) { x = minX(); fox.facing = 1f }
                    if (x > maxX()) { x = maxX(); fox.facing = -1f }
                }
                x = x.coerceIn(minX(), maxX())
                stateTimer -= dt
                if (stateTimer <= 0f) pickNext()

                // Ara sıra kendiliğinden konuşsun
                if (chatterOn() && !listening && bubble.visibility != View.VISIBLE &&
                    (fox.mood == Mood.IDLE || fox.mood == Mood.WALK || fox.mood == Mood.SIT)
                ) {
                    chatterTimer -= dt
                    if (chatterTimer <= 0f) {
                        chatterTimer = rand(120f, 300f)
                        setMood(Mood.WAVE, 2.2f)
                        say(NovaBrain.chatter(userName()))
                    }
                }
            }
        }
    }

    // =====================================================================
    // Dokunma
    // =====================================================================

    private fun addToTracker(e: MotionEvent) {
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
                    if (listening) stopListening()
                    vx = 0f; vy = 0f; spinSpeed = 0f
                    fox.spin = 0f
                    afterHop = null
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
        when {
            listening -> stopListening()
            fox.mood == Mood.SLEEP -> {
                vy = -900f * density
                vx = 0f
                wasShaken = false
                setMood(Mood.AIR, 0f)
                say("Ha? Uyumuyordum ki! 😳")
            }
            fox.mood == Mood.AIR || fox.mood == Mood.HOP || fox.mood == Mood.TYPE -> {}
            else -> startListening()
        }
    }

    // =====================================================================
    // Sallama
    // =====================================================================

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
        val mag = sqrt(lx * lx + ly * ly + lz * lz)
        val now = SystemClock.uptimeMillis()
        if (mag > SHAKE_THRESHOLD && now - lastShake > 350 &&
            fox.mood != Mood.DRAG && fox.mood != Mood.TYPE && fox.mood != Mood.HOP
        ) {
            lastShake = now
            if (listening) stopListening()
            val k = 160f * density
            val lim = MAX_SPEED * density
            vx = (vx - lx * k).coerceIn(-lim, lim)
            vy = (vy + ly * k - (300f + mag * 25f) * density).coerceIn(-lim, lim)
            spinSpeed += vx * 0.2f
            if (!wasShaken && Random.nextFloat() < 0.35f) say(listOf("Aaaa! 😵", "Yavaaaş!", "Wiii! 🌀").random(), speak = false)
            wasShaken = true
            setMood(Mood.AIR, 0f)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
