package com.ncerv.livetaptiktok

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
        }
        root.addView(TextView(this).apply {
            text = "LiveTap TikTok"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "Coloca el marcador flotante sobre la zona del minijuego. Activa Accesibilidad para permitir los toques."
            textSize = 16f
            setPadding(0, 18, 0, 24)
        })
        root.addView(Button(this).apply {
            text = "1. Activar permiso de ventana flotante"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                } else startOverlay()
            }
        })
        root.addView(Button(this).apply {
            text = "2. Activar servicio de accesibilidad"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "Mostrar selector flotante"
            setOnClickListener {
                if (Settings.canDrawOverlays(this@MainActivity)) startOverlay()
            }
        })
        setContentView(root)
    }

    private fun startOverlay() {
        startService(Intent(this, TapOverlayService::class.java))
    }
}
