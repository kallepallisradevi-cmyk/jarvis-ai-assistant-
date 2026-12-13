
package com.example.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class WakeWordService : Service(), RecognitionListener {

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var isSpeaking = false
    private var isListening = false
    private var waitingForCommand = false
    private var isProcessing = false

    private val channelId = "jarvis_wake_channel"

    private val apiUrl =
        "https://jarvis-ai-assistant-ten-dun.vercel.app/api/chat"

    override fun onCreate() {
        super.onCreate()

        createNotificationChannel()

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("JARVIS is active")
            .setContentText("Listening for JARVIS wake word")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        startForeground(1, notification)

        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale("te", "IN")

                textToSpeech?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {

                        override fun onStart(id: String?) {
                            isSpeaking = true
                        }

                        override fun onDone(id: String?) {
                            handler.post {
                                isSpeaking = false

                                if (id == "JARVIS_WAKE") {
                                    waitingForCommand = true
                                    startListening("te-IN")
                                } else if (!isProcessing) {
                                    startListening("en-IN")
                                }
                            }
                        }

                        override fun onError(id: String?) {
                            handler.post {
                                isSpeaking = false

                                if (id == "JARVIS_WAKE") {
                                    waitingForCommand = true
                                    startListening("te-IN")
                                } else if (!isProcessing) {
                                    startListening("en-IN")
                                }
                            }
                        }
                    }
                )
            }
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer =
                SpeechRecognizer.createSpeechRecognizer(this)

            speechRecognizer?.setRecognitionListener(this)

            startListening("en-IN")
        } else {
            speak("Speech recognition is not available.")
        }
    }

    private fun startListening(language: String) {
        if (isSpeaking || isListening || isProcessing) return

        val intent = Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        try {
            isListening = true
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            restartListening(language)
        }
    }

    override fun onResults(results: Bundle?) {
        isListening = false

        val matches = results?.getStringArrayList(
            SpeechRecognizer.RESULTS_RECOGNITION
        )

        val spokenText =
            matches?.firstOrNull()?.trim() ?: ""

        if (spokenText.isBlank()) {
            restartListening(if (waitingForCommand) "te-IN" else "en-IN")
            return
        }

        if (waitingForCommand) {
            waitingForCommand = false
            sendCommandToAI(spokenText)
            return
        }

        if (spokenText.lowercase(Locale.ROOT).contains("jarvis")) {
            respondToWakeWord()
        } else {
            restartListening("en-IN")
        }
    }

    private fun respondToWakeWord() {
        waitingForCommand = false

        textToSpeech?.speak(
            "చెప్పండి, నేను వింటున్నాను",
            TextToSpeech.QUEUE_FLUSH,
            null,
            "JARVIS_WAKE"
        )
    }

    private fun sendCommandToAI(command: String) {
        isProcessing = true

        executor.execute {
            var connection: HttpURLConnection? = null

            try {
                connection = (URL(apiUrl).openConnection()
                    as HttpURLConnection)

                connection.requestMethod = "POST"
                connection.connectTimeout = 20000
                connection.readTimeout = 30000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=UTF-8"
                )

                val request = JSONObject()
                request.put("message", command)

                connection.outputStream.use { output ->
                    output.write(
                        request.toString().toByteArray(Charsets.UTF_8)
                    )
                }

                val responseCode = connection.responseCode

                val responseStream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val responseText =
                    responseStream.bufferedReader().use {
                        it.readText()
                    }

                val data = JSONObject(responseText)

                if (responseCode !in 200..299) {
                    throw Exception(
                        data.optString(
                            "error",
                            "AI connection failed"
                        )
                    )
                }

                val answer = data.optString("answer", "")

                if (answer.isBlank()) {
                    throw Exception("AI returned an empty answer")
                }

                handler.post {
                    isProcessing = false
                    speak(answer)
                }

            } catch (e: Exception) {
                handler.post {
                    isProcessing = false
                    speak("క్షమించండి. AI కనెక్షన్‌లో సమస్య వచ్చింది.")
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun speak(message: String) {
        if (message.isBlank()) return

        val language =
            if (message.any { it in '\u0C00'..'\u0C7F' }) {
                Locale("te", "IN")
            } else {
                Locale("en", "IN")
            }

        textToSpeech?.language = language

        textToSpeech?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "JARVIS_REPLY"
        )
    }

    private fun restartListening(language: String) {
        handler.postDelayed({
            if (!isSpeaking && !isProcessing) {
                startListening(language)
            }
        }, 1500)
    }

    override fun onError(error: Int) {
        isListening = false

        if (!isProcessing && !isSpeaking) {
            restartListening(
                if (waitingForCommand) "te-IN" else "en-IN"
            )
        }
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}

    override fun onEndOfSpeech() {
        isListening = false
    }

    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "JARVIS Background Listening",
                NotificationManager.IMPORTANCE_LOW
            )

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        speechRecognizer?.destroy()
        speechRecognizer = null

        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null

        executor.shutdownNow()

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
