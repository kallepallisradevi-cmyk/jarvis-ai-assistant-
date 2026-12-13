
package com.example.jarvis

import android.Manifest
import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.view.Gravity

class MainActivity : Activity() {

    private val microphoneRequest = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(30, 30, 30, 30)

        val title = TextView(this)
        title.text = "JARVIS AI ASSISTANT"
        title.textSize = 28f
        title.gravity = Gravity.CENTER

        val status = TextView(this)
        status.text = "Your personal AI assistant"
        status.textSize = 18f
        status.gravity = Gravity.CENTER

        val startButton = Button(this)
        startButton.text = "START JARVIS"

        val stopButton = Button(this)
        stopButton.text = "STOP JARVIS"

        layout.addView(title)
        layout.addView(status)
        layout.addView(startButton)
        layout.addView(stopButton)

        setContentView(layout)

        startButton.setOnClickListener {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    microphoneRequest
                )
            } else {
                startJarvis()
            }
        }

        stopButton.setOnClickListener {
            stopService(Intent(this, WakeWordService::class.java))
            status.text = "JARVIS stopped"
        }
    }

    private fun startJarvis() {
        val intent = Intent(this, WakeWordService::class.java)

        try {
            startForegroundService(intent)
            Toast.makeText(this, "JARVIS started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to start JARVIS", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == microphoneRequest &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startJarvis()
        } else {
            Toast.makeText(this, "Microphone permission required", Toast.LENGTH_LONG).show()
        }
    }
}
