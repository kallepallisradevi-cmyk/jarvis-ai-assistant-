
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
import android.os.PowerManager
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
    private var stopRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var isSpeaking = false
    private var isListening = false
    private var isStopListening = false
    private var waitingForCommand = false
    private var isProcessing = false
    private var ttsReady = false

    private val channelId = "jarvis_wake_channel"

    private val apiUrl =
        "https://jarvis-ai-assistant-ten-dun.vercel.app/api/chat"

    override fun onCreate() {
        super.onCreate()

        createNotificationChannel()

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("JARVIS is active")
            .setContentText("Listening for commands")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        startForeground(1, notification)

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "JARVIS::VoiceService"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }

        textToSpeech = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                textToSpeech?.language = Locale("te", "IN")

                textToSpeech?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {

                        override fun onStart(id: String?) {
                            handler.post {
                                isSpeaking = true
                                if (id == "JARVIS_REPLY") {
                                    startStopListening()
                                }
                            }
                        }

                        override fun onDone(id: String?) {
                            handler.post {
                                isSpeaking = false
                                stopRecognizer?.cancel()
                                isStopListening = false

                                if (id == "JARVIS_WAKE") {
                                    waitingForCommand = true
                                }

                                if (!isProcessing) {
                                    startListening("en-IN")
                                }
                            }
                        }

                        override fun onError(id: String?) {
                            handler.post {
                                isSpeaking = false
                                stopRecognizer?.cancel()
                                isStopListening = false

                                if (id == "JARVIS_WAKE") {
                                    waitingForCommand = true
                                }

                                if (!isProcessing) {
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

            stopRecognizer =
                SpeechRecognizer.createSpeechRecognizer(this)

            stopRecognizer?.setRecognitionListener(stopListener)

            startListening("en-IN")
        }
    }

    private fun recognitionIntent(language: String): Intent {
        return Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }

    private fun startListening(language: String) {
        if (isSpeaking || isListening || isProcessing) return

        try {
            isListening = true
            speechRecognizer?.startListening(
                recognitionIntent(language)
            )
        } catch (e: Exception) {
            isListening = false
            restartListening(language)
        }
    }

    override fun onResults(results: Bundle?) {
        isListening = false

        val text = results
            ?.getStringArrayList(
                SpeechRecognizer.RESULTS_RECOGNITION
            )
            ?.firstOrNull()
            ?.trim()
            .orEmpty()

        if (text.isBlank()) {
            restartListening("en-IN")
            return
        }

        val command = text.lowercase(Locale.ROOT)

        if (isStopCommand(command)) {
            stopSpeaking()
            return
        }

        if (waitingForCommand) {
            waitingForCommand = false
            sendCommandToAI(text)
            return
        }

        if (command.contains("jarvis")) {
            respondToWakeWord()
        } else {
            restartListening("en-IN")
        }
    }

    private fun isStopCommand(text: String): Boolean {
        return text == "stop" ||
            text.contains("stop jarvis") ||
            text == "ఆపు" ||
            text.contains("ఆపేయ్") ||
            text.contains("చాలు")
    }

    private fun respondToWakeWord() {
        if (!ttsReady) return

        waitingForCommand = false

        textToSpeech?.language = Locale("te", "IN")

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
                connection =
                    URL(apiUrl).openConnection() as HttpURLConnection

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

                connection.outputStream.use {
                    it.write(
                        request.toString().toByteArray(Charsets.UTF_8)
                    )
                }

                val code = connection.responseCode

                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                val data = JSONObject(response)

                if (code !in 200..299) {
                    throw Exception(
                        data.optString("error", "AI error")
                    )
                }

                val answer = data.optString("answer", "").trim()

                if (answer.isBlank()) {
                    throw Exception("Empty AI answer")
                }

                handler.post {
                    isProcessing = false
                    speak(answer)
                }

            } catch (e: Exception) {
                handler.post {
                    isProcessing = false
                    speak(
                        "క్షమించండి. AI కనెక్షన్‌లో సమస్య వచ్చింది."
                    )
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun speak(message: String) {
        if (!ttsReady || message.isBlank()) return

        val telugu = message.any {
            it in '\u0C00'..'\u0C7F'
        }

        textToSpeech?.language = if (telugu) {
            Locale("te", "IN")
        } else {
            Locale("en", "IN")
        }

        textToSpeech?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "JARVIS_REPLY"
        )
    }

    private fun startStopListening() {
        if (!isSpeaking || isStopListening) return

        try {
            isStopListening = true
            stopRecognizer?.startListening(
                recognitionIntent("en-IN")
            )
        } catch (e: Exception) {
            isStopListening = false
            handler.postDelayed({
                if (isSpeaking) startStopListening()
            }, 800)
        }
    }

    private val stopListener =
        object : RecognitionListener {

            override fun onResults(results: Bundle?) {
                isStopListening = false

                val text = results
                    ?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    ?.firstOrNull()
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()

                if (isStopCommand(text)) {
                    stopSpeaking()
                } else if (isSpeaking) {
                    handler.postDelayed({
                        startStopListening()
                    }, 400)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    ?.firstOrNull()
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()

                if (isStopCommand(text)) {
                    stopSpeaking()
                }
            }

            override fun onError(error: Int) {
                isStopListening = false

                if (isSpeaking) {
                    handler.postDelayed({
                        startStopListening()
                    }, 800)
                }
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                isStopListening = false
            }
            override fun onEvent(
                eventType: Int,
                params: Bundle?
            ) {}
        }

    private fun stopSpeaking() {
        textToSpeech?.stop()
        stopRecognizer?.cancel()

        isStopListening = false
        isSpeaking = false
        waitingForCommand = false

        handler.postDelayed({
            startListening("en-IN")
        }, 500)
    }

    private fun restartListening(language: String) {
        handler.postDelayed({
            if (!isSpeaking && !isProcessing && !isListening) {
                startListening(language)
            }
        }, 1200)
    }

    override fun onError(error: Int) {
        isListening = false

        if (!isSpeaking && !isProcessing) {
            restartListening("en-IN")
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

            getSystemService(
                NotificationManager::class.java
            ).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        speechRecognizer?.cancel()
        speechRecognizer?.destroy()

        stopRecognizer?.cancel()
        stopRecognizer?.destroy()

        textToSpeech?.stop()
        textToSpeech?.shutdown()

        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }

        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
