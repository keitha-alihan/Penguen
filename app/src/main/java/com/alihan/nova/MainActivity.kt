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
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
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
    private val dp by lazy { resources.displayMetrics.density }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        val pad = (22 * dp).toInt()
        val prefs = getSharedPreferences(NovaService.PREFS, MODE_PRIVATE)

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
            text = "Ekranında yaşayan küçük tilki asistanın.\nBana dokun ve konuş: \"Ahmet'i ara\", \"şunu yaz: yarın geliyorum\", \"nasılsın?\""
            textSize = 15f
            setTextColor(Color.rgb(110, 90, 80))
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, pad / 2)
        })

        status = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, pad / 2)
        }
        root.addView(status)

        // Hata kutusu (bir çökme olduysa görünür)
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
                text = "⚠️ Nova'da bir hata oldu. Bu kırmızı yazının ekran görüntüsünü at ya da kopyalayıp gönder:"
                textSize = 14f
                setTextColor(Color.rgb(170, 30, 30))
            })
            addView(errorText)
            addView(button("Hatayı kopyala") {
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("Nova hata", CrashLog.read(this@MainActivity)))
                Toast.makeText(this@MainActivity, "Kopyalandı, sohbete yapıştırabilirsin", Toast.LENGTH_SHORT).show()
            })
            addView(button("Hatayı temizle") { CrashLog.clear(this@MainActivity); updateStatus() })
            visibility = android.view.View.GONE
        }
        root.addView(errorBox)

        root.addView(label("Sana nasıl hitap etsin?"))
        root.addView(EditText(this).apply {
            setText(prefs.getString(NovaService.KEY_NAME, "Alihan"))
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    prefs.edit().putString(NovaService.KEY_NAME, s?.toString()?.trim() ?: "").apply()
                }
            })
        })

        root.addView(CheckBox(this).apply {
            text = "Sesli konuşsun 🔊"
            textSize = 16f
            isChecked = prefs.getBoolean(NovaService.KEY_VOICE, true)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(NovaService.KEY_VOICE, v).apply() }
        })
        root.addView(CheckBox(this).apply {
            text = "Ara sıra kendiliğinden konuşsun 💬"
            textSize = 16f
            isChecked = prefs.getBoolean(NovaService.KEY_CHATTER, true)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(NovaService.KEY_CHATTER, v).apply() }
        })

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
        root.addView(button("3) Klavyeye yazma yardımcısını aç") {
            Toast.makeText(
                this,
                "Listeden \"Nova klavye yardımcısı\"nı bulup aç. Gri/kısıtlı görünüyorsa aşağıdaki nota bak.",
                Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(TextView(this).apply {
            text = "Not: 3. adımda ayar gri ve \"kısıtlı ayar\" diyorsa: Ayarlar → Uygulamalar → Nova → sağ üstteki ⋮ → \"Kısıtlı ayarlara izin ver\". Sonra 3. adımı tekrar dene. Nova mesajlarını okumaz ve göndermez; sadece söylediğini yazar, gönder tuşuna sen basarsın."
            textSize = 13f
            setTextColor(Color.rgb(130, 110, 100))
            setPadding(0, (8 * dp).toInt(), 0, 0)
        })
        root.addView(button("Uygulama ayarlarını aç (kısıtlı ayar için)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        root.addView(label("Nova"))
        root.addView(button("🦊 Nova'yı çağır") { startNova() })
        root.addView(button("Nova'yı yuvasına gönder (kapat)") {
            stopService(Intent(this, NovaService::class.java))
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
        // Mikrofon izni yeni verildiyse servisi tazele
        if (NovaService.isRunning) startNova()
    }

    private fun label(t: String) = TextView(this).apply {
        text = t
        textSize = 17f
        setTextColor(Color.rgb(90, 58, 42))
        setPadding(0, (20 * dp).toInt(), 0, (4 * dp).toInt())
    }

    private fun button(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        textSize = 15f
        setOnClickListener {
            onClick()
            postDelayed({ updateStatus() }, 400)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = (8 * dp).toInt() }
    }

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun a11yOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.contains(packageName + "/")
    }

    private fun startNova() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Önce 1. adımdaki izni ver 🙂", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startForegroundService(Intent(this, NovaService::class.java))
    }

    private fun updateStatus() {
        fun mark(ok: Boolean) = if (ok) "✅" else "⬜"
        val overlay = Settings.canDrawOverlays(this)
        val perms = has(Manifest.permission.RECORD_AUDIO) && has(Manifest.permission.READ_CONTACTS) &&
                has(Manifest.permission.CALL_PHONE)
        status.text = "${mark(overlay)} Ekran izni   ${mark(perms)} Mikrofon/rehber   ${mark(a11yOn())} Yazma\n" +
                if (NovaService.isRunning) "Nova ekranında 🦊" else "Nova yuvasında"
        status.setTextColor(Color.rgb(70, 110, 70))
        val err = CrashLog.read(this)
        errorText.text = err
        errorBox.visibility = if (err.isBlank()) android.view.View.GONE else android.view.View.VISIBLE
    }
}
