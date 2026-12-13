
package com.example.jarvis

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class WakeWordService : Service(), TextToSpeech.OnInitListener {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private var ttsReady = false
    private var stopped = false
    private var isSpeaking = false
    private var currentMode = "WAKE"

    private val handler = Handler(Looper.getMainLooper())
    private val channelId = "jarvis_channel"

    private val apiUrl =
        "https://jarvis-ai-assistant-ten-dun.vercel.app/api/chat"

    override fun onCreate() {
        super.onCreate()
        createChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("JARVIS is running")
            .setContentText("Voice assistant is active")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                1,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(1, notification)
        }

        startWakeListening()
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId,
                "JARVIS Assistant",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {

            val result = tts?.setLanguage(Locale("en", "IN"))

            ttsReady =
                result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED

            tts?.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {

                    override fun onStart(id: String?) {}

                    override fun onDone(id: String?) {
                        handler.post {
                            isSpeaking = false

                            if (!stopped) {
                                if (id == "WAKE_ACK") {
                                    startCommandListening()
                                } else {
                                    startWakeListening()
                                }
                            }
                        }
                    }

                    override fun onError(id: String?) {
                        handler.post {
                            isSpeaking = false
                            if (!stopped) startWakeListening()
                        }
                    }
                }
            )
        }
    }

    private fun speechIntent(): Intent {
        return Intent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE,
                "en-IN"
            )
            putExtra(
                RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                false
            )
            putExtra(
                RecognizerIntent.EXTRA_MAX_RESULTS,
                3
            )
        }
    }

    private fun resetRecognizer() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }

        recognizer = null
    }

    private fun listen(mode: String) {
        if (stopped || isSpeaking) return

        resetRecognizer()
        currentMode = mode

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("Speech recognition is not available")
            return
        }

        val newRecognizer =
            SpeechRecognizer.createSpeechRecognizer(this)

        recognizer = newRecognizer

        newRecognizer.setRecognitionListener(
            object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {}

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onEvent(
                    eventType: Int,
                    params: Bundle?
                ) {}

                override fun onPartialResults(
                    partialResults: Bundle?
                ) {}

                override fun onError(error: Int) {
                    handler.postDelayed({
                        if (!stopped && !isSpeaking) {
                            if (currentMode == "COMMAND") {
                                startCommandListening()
                            } else {
                                startWakeListening()
                            }
                        }
                    }, 700)
                }

                override fun onResults(results: Bundle?) {

                    val words = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull()?.trim() ?: ""

                    resetRecognizer()

                    if (words.isBlank()) {
                        startWakeListening()
                        return
                    }

                    if (currentMode == "WAKE") {

                        if (words.lowercase(Locale.ROOT)
                                .contains("jarvis")) {
                            speak(
                                "Yes, I am listening",
                                "WAKE_ACK"
                            )
                        } else {
                            startWakeListening()
                        }

                    } else {
                        handleCommand(words)
                    }
                }
            }
        )

        try {
            newRecognizer.startListening(speechIntent())
        } catch (_: Exception) {
            resetRecognizer()
            handler.postDelayed({
                if (!stopped) startWakeListening()
            }, 1000)
        }
    }

    private fun startWakeListening() {
        listen("WAKE")
    }

    private fun startCommandListening() {
        listen("COMMAND")
    }

    private fun handleCommand(command: String) {

        val text = command.lowercase(Locale.ROOT)

        when {

            text.contains("open youtube") ||
            text.contains("youtube open") -> {
                openApp(
                    "com.google.android.youtube",
                    "YouTube"
                )
            }

            text.contains("open instagram") ||
            text.contains("instagram open") -> {
                openApp(
                    "com.instagram.android",
                    "Instagram"
                )
            }

            text.contains("open whatsapp") ||
            text.contains("whatsapp open") -> {
                openApp(
                    "com.whatsapp",
                    "WhatsApp"
                )
            }

            text == "stop" ||
            text == "stop jarvis" -> {
                stopJarvisSpeech()
            }

            else -> {
                askAI(command)
            }
        }
    }

    private fun openApp(
        packageName: String,
        appName: String
    ) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(
                    packageName
                )

            if (launchIntent != null) {
                launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                )

                startActivity(launchIntent)
                speak("Opening $appName")
            } else {
                speak("$appName is not installed")
            }

        } catch (_: Exception) {
            speak("Unable to open $appName")
        }
    }

    private fun askAI(question: String) {

        resetRecognizer()

        Thread {
            var connection: HttpURLConnection? = null

            try {
                connection =
                    URL(apiUrl).openConnection()
                            as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.doOutput = true

                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                val body = JSONObject()
                    .put("message", question)
                    .toString()

                connection.outputStream.use {
                    it.write(
                        body.toByteArray(Charsets.UTF_8)
                    )
                }

                val code = connection.responseCode

                val stream =
                    if (code in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val response =
                    stream.bufferedReader().use {
                        it.readText()
                    }

                val json = JSONObject(response)

                val answer = json.optString(
                    "answer",
                    "Sorry, I could not get an answer."
                )

                handler.post {
                    speak(answer)
                }

            } catch (_: Exception) {

                handler.post {
                    speak(
                        "Sorry, I cannot connect to AI right now."
                    )
                }

            } finally {
                connection?.disconnect()
            }

        }.start()
    }

    private fun speak(
        message: String,
        utteranceId: String = "JARVIS_ANSWER"
    ) {

        if (!ttsReady || stopped) {
            startWakeListening()
            return
        }

        resetRecognizer()
        isSpeaking = true

        tts?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            utteranceId
        )
    }

    private fun stopJarvisSpeech() {
        isSpeaking = false
        tts?.stop()
        resetRecognizer()
        startWakeListening()
    }

    override fun onDestroy() {

        stopped = true
        isSpeaking = false

        handler.removeCallbacksAndMessages(null)

        resetRecognizer()

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
