package com.alihan.nova

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var errorBox: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var tgStatus: TextView
    private val dp by lazy { resources.displayMetrics.density }
    private val prefs by lazy { getSharedPreferences(NovaService.PREFS, MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        val pad = (22 * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad * 2)
            setBackgroundColor(Color.rgb(255, 244, 232))
        }

        root.addView(TextView(this).apply {
            text = "🦊 Nova"
            textSize = 32f
            setTextColor(Color.rgb(90, 58, 42))
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "\"Nova\" diye seslen ya da ona dokun, sonra konuş:\n\"Annemi ara\" • \"Şunu yaz: yarın geliyorum\" • \"Ne geldi?\" • \"Not al: süt al\""
            textSize = 14f
            setTextColor(Color.rgb(110, 90, 80))
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, pad / 2)
        })

        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.rgb(60, 90, 60))
            setPadding(0, 0, 0, pad / 2)
        }
        root.addView(status)

        // ---- Hata kutusu ----
        errorText = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.rgb(170, 30, 30))
            setTextIsSelectable(true)
            setBackgroundColor(Color.rgb(255, 228, 228))
            val p = (10 * dp).toInt()
            setPadding(p, p, p, p)
        }
        errorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "⚠️ Nova'da bir hata oldu. Kopyalayıp gönderirsen düzeltirim:"
                textSize = 14f
                setTextColor(Color.rgb(170, 30, 30))
            })
            addView(errorText)
            addView(button("Hatayı kopyala") {
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("Nova hata", CrashLog.read(this@MainActivity)))
                Toast.makeText(this@MainActivity, "Kopyalandı", Toast.LENGTH_SHORT).show()
            })
            addView(button("Hatayı temizle") { CrashLog.clear(this@MainActivity); updateStatus() })
            visibility = View.GONE
        }
        root.addView(errorBox)

        // ---- Nova ----
        root.addView(label("Nova"))
        root.addView(button("🦊 Nova'yı çağır") { startNova() })
        root.addView(button("🔊 Sesi dene") {
            val s = NovaService.instance
            if (s == null) toast("Önce Nova'yı çağır") else s.testVoice()
        })
        root.addView(button("Nova'yı yuvasına gönder (kapat)") {
            stopService(Intent(this, NovaService::class.java))
        })

        // ---- Kurulum ----
        root.addView(label("Kurulum"))
        root.addView(button("1) Ekranın üstünde gösterme izni") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(button("2) Mikrofon, rehber ve arama izinleri") {
            requestPermissions(
                arrayOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE
                ), 7
            )
        })
        root.addView(button("3) Klavyeye yazma yardımcısı") {
            toast("Listeden \"Nova klavye yardımcısı\"nı aç")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("4) Bildirim okuma izni") {
            toast("Listeden \"Nova\"yı bulup aç")
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: Throwable) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        })
        root.addView(note("3. veya 4. adımda ayar gri/kısıtlı görünürse: aşağıdaki düğme → sağ üst ⋮ → \"Kısıtlanmış ayarlara izin ver\"."))
        root.addView(button("Uygulama ayarlarını aç") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        root.addView(button("Türkçe ses paketini kur (ses çıkmıyorsa)") {
            try {
                startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
            } catch (_: Throwable) {
                toast("Ayarlar → Genel yönetim → Metin okuma → Türkçe")
            }
        })

        // ---- Ayarlar ----
        root.addView(label("Ayarlar"))
        root.addView(small("Sana nasıl hitap etsin?"))
        root.addView(textField(NovaService.KEY_NAME, "Alihan", "Adın"))
        root.addView(check("Sesli konuşsun 🔊", NovaService.KEY_VOICE, true))
        root.addView(check("\"Nova\" diye seslenince uyansın 👂", NovaService.KEY_WAKE, true) {
            if (NovaService.isRunning) startNova()
        })
        root.addView(note("Ekran açıkken mikrofon dinlemede kalır (üstte yeşil nokta görünür). Ekran kapanınca dinlemez, pil harcamaz."))
        root.addView(check("Ara sıra kendiliğinden konuşsun 💬", NovaService.KEY_CHATTER, true))
        root.addView(check("Gelen bildirimleri sesli oku 🔔", NovaService.KEY_NOTIF, true))
        root.addView(check("Gece 23:00–07:00 arası bildirimleri sessiz göster 🌙", NovaService.KEY_QUIET, true))
        root.addView(small("Okunmasın (uygulama adları, virgülle): ör. Instagram, Trendyol"))
        root.addView(textField(NovaService.KEY_MUTED, "", "Örn: Instagram, Gmail"))

        // ---- Telegram ----
        root.addView(label("Telegram kanalı (notlar ve kayıtlar)"))
        root.addView(note(
            "1) Telegram'da @BotFather'a /newbot yaz, botuna bir ad ver, sana verdiği anahtarı (token) aşağıya yapıştır.\n" +
                    "2) Bir kanal oluştur, botu kanala yönetici olarak ekle ve kanala herhangi bir mesaj at.\n" +
                    "3) \"Kanalı bul\"a bas, sonra \"Deneme mesajı gönder\"."
        ))
        root.addView(textField(Telegram.KEY_TOKEN, "", "Bot anahtarı (123456:ABC...)", secret = true))
        tgStatus = small("")
        root.addView(tgStatus)
        root.addView(button("Kanalı bul") {
            val token = prefs.getString(Telegram.KEY_TOKEN, "")?.trim().orEmpty()
            if (token.isEmpty()) {
                toast("Önce bot anahtarını yapıştır")
            } else {
                tgStatus.text = "Aranıyor..."
                Telegram.detectChat(this, token) { id, info ->
                    if (id != null) {
                        prefs.edit().putString(Telegram.KEY_CHAT, id).putString(Telegram.KEY_CHAT_TITLE, info).apply()
                        toast("Bulundu: $info")
                    } else {
                        toast(info)
                    }
                    updateStatus()
                }
            }
        })
        root.addView(button("Deneme mesajı gönder") {
            Telegram.send(this, "🦊 Nova bağlandı! Notlarını ve kayıtlarını buraya atacağım.") { ok, msg ->
                toast(if (ok) "Gönderildi ✅" else "Olmadı: $msg")
            }
        })
        root.addView(check("Yaptıklarımı kaydet (aramalar, notlar)", NovaService.KEY_TG_LOG, true))
        root.addView(check("Bildirim özetlerini de kanala at", NovaService.KEY_NOTIF_TG, false))

        // ---- VDS ----
        root.addView(label("VDS (makinam)"))
        root.addView(note("VDS'te nova_vds ajanı çalışınca Telegram kanalına adresi ve anahtarı yazar; buraya kopyala. Sonra \"Nova, makinamda ne var?\" de."))
        root.addView(small("VDS adresi (ör. 185.12.34.56:8765)"))
        root.addView(textField(Vds.KEY_HOST, "", "IP:port"))
        root.addView(small("VDS anahtarı"))
        root.addView(textField(Vds.KEY_KEY, "", "Anahtar", secret = true))
        root.addView(button("VDS bağlantısını dene") {
            toast("Deneniyor...")
            Vds.call(this, "ping") { ok, msg -> toast(if (ok) "✅ $msg" else "❌ $msg") }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateStatus()
        if (NovaService.isRunning) startNova()
    }

    // ---------- yardımcılar ----------

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun label(t: String) = TextView(this).apply {
        text = t
        textSize = 18f
        setTextColor(Color.rgb(90, 58, 42))
        setPadding(0, (22 * dp).toInt(), 0, (4 * dp).toInt())
    }

    private fun small(t: String) = TextView(this).apply {
        text = t
        textSize = 14f
        setTextColor(Color.rgb(90, 70, 60))
        setPadding(0, (8 * dp).toInt(), 0, 0)
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        textSize = 12.5f
        setTextColor(Color.rgb(130, 110, 100))
        setPadding(0, (6 * dp).toInt(), 0, (2 * dp).toInt())
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        textSize = 15f
        setOnClickListener {
            onClick()
            postDelayed({ updateStatus() }, 500)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = (8 * dp).toInt() }
    }

    private fun check(t: String, key: String, def: Boolean, after: (() -> Unit)? = null) = CheckBox(this).apply {
        text = t
        textSize = 15f
        isChecked = prefs.getBoolean(key, def)
        setOnCheckedChangeListener { _, v ->
            prefs.edit().putBoolean(key, v).apply()
            after?.invoke()
        }
    }

    private fun textField(key: String, def: String, hintText: String, secret: Boolean = false) = EditText(this).apply {
        setText(prefs.getString(key, def))
        hint = hintText
        isSingleLine = true
        if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(key, s?.toString()?.trim() ?: "").apply()
            }
        })
    }

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun a11yOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.contains("$packageName/")
    }

    private fun notifOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        return enabled.contains("$packageName/")
    }

    private fun startNova() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Önce 1. adımdaki izni ver 🙂")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startForegroundService(Intent(this, NovaService::class.java))
    }

    private fun updateStatus() {
        fun m(ok: Boolean) = if (ok) "✅" else "⬜"
        val overlay = Settings.canDrawOverlays(this)
        val perms = has(Manifest.permission.RECORD_AUDIO) && has(Manifest.permission.READ_CONTACTS) &&
                has(Manifest.permission.CALL_PHONE)
        val running = NovaService.isRunning
        status.text = buildString {
            append("${m(overlay)} Ekran   ${m(perms)} Mikrofon/rehber   ${m(a11yOn())} Yazma   ${m(notifOn())} Bildirim\n")
            append(if (running) "🦊 Nova ekranında" else "Nova yuvasında")
            if (running) {
                append("\nSes: ${NovaService.voiceStatus}   •   \"Nova\" dinleme: ${NovaService.wakeStatus}")
            }
        }
        if (::tgStatus.isInitialized) {
            val title = prefs.getString(Telegram.KEY_CHAT_TITLE, "").orEmpty()
            tgStatus.text = if (Telegram.isReady(this)) "Bağlı kanal: ${title.ifBlank { prefs.getString(Telegram.KEY_CHAT, "").orEmpty() }} ✅"
            else "Telegram henüz bağlı değil"
        }
        val err = CrashLog.read(this)
        errorText.text = err
        errorBox.visibility = if (err.isBlank()) View.GONE else View.VISIBLE
    }
}
