package com.alihan.penguen

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var snowBox: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        val pad = (24 * dp).toInt()
        val prefs = getSharedPreferences(PenguinService.PREFS, MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(Color.rgb(234, 244, 255))
        }

        root.addView(TextView(this).apply {
            text = "🐧 Penguen"
            textSize = 30f
            setTextColor(Color.rgb(46, 51, 59))
            gravity = Gravity.CENTER
        })

        root.addView(TextView(this).apply {
            text = "Ekranında yaşayan küçük arkadaşın.\n" +
                    "Dokun: sevinir • Sürükle ve fırlat: uçar • Telefonu salla: yuvarlanır"
            textSize = 15f
            setTextColor(Color.rgb(90, 100, 115))
            gravity = Gravity.CENTER
            setPadding(0, pad / 2, 0, pad)
        })

        status = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, pad / 2)
        }
        root.addView(status)

        snowBox = CheckBox(this).apply {
            text = "Ekranda kar yağsın ❄"
            textSize = 16f
            isChecked = prefs.getBoolean(PenguinService.KEY_SNOW, true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(PenguinService.KEY_SNOW, checked).apply()
                if (PenguinService.isRunning) startPenguin()
            }
        }
        root.addView(snowBox)

        root.addView(button("1) Ekranın üstünde gösterme izni ver") { openOverlaySettings() })
        root.addView(button("2) Penguen'i çağır") { startPenguin() })
        root.addView(button("Penguen'i yuvasına gönder (kapat)") {
            stopService(Intent(this, PenguinService::class.java))
            updateStatus()
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setOnClickListener {
                onClick()
                postDelayed({ updateStatus() }, 300)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * resources.displayMetrics.density).toInt() }
        }

    private fun openOverlaySettings() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun startPenguin() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Önce 1. adımdaki izni ver 🙂", Toast.LENGTH_LONG).show()
            openOverlaySettings()
            return
        }
        startForegroundService(Intent(this, PenguinService::class.java))
    }

    private fun updateStatus() {
        val perm = Settings.canDrawOverlays(this)
        status.text = when {
            !perm -> "İzin henüz verilmedi"
            PenguinService.isRunning -> "Penguen ekranında 🐧"
            else -> "İzin tamam, penguen yuvasında"
        }
        status.setTextColor(if (perm) Color.rgb(46, 125, 80) else Color.rgb(190, 80, 60))
    }
}
