
package com.example.jarvis

import android.app.*
import android.content.Intent
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class WakeWordService : Service(), TextToSpeech.OnInitListener {

    private var mainRecognizer: SpeechRecognizer? = null
    private var stopRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isSpeaking = false
    private var stopped = false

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
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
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
                            if (isSpeaking) {
                                isSpeaking = false
                                stopStopListening()
                                startWakeListening()
                            }
                        }
                    }

                    override fun onError(id: String?) {
                        handler.post {
                            isSpeaking = false
                            stopStopListening()
                            startWakeListening()
                        }
                    }
                }
            )
        }
    }

    private fun createRecognizer(): SpeechRecognizer? {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("Speech recognition is not available")
            return null
        }
        return SpeechRecognizer.createSpeechRecognizer(this)
    }

    private fun speechIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
    }

    private fun startWakeListening() {
        if (isSpeaking || stopped) return

        mainRecognizer?.destroy()
        mainRecognizer = createRecognizer() ?: return

        mainRecognizer?.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    retryWakeListening()
                }

                override fun onResults(results: Bundle?) {
                    val words = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull()?.lowercase(Locale.ROOT) ?: ""

                    if (words.contains("jarvis")) {
                        speak("Yes, I am listening")
                        handler.postDelayed({
                            if (!isSpeaking) startCommandListening()
                        }, 1200)
                    } else {
                        retryWakeListening()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        try {
            mainRecognizer?.startListening(speechIntent())
        } catch (_: Exception) {
            retryWakeListening()
        }
    }

    private fun retryWakeListening() {
        handler.postDelayed({
            if (!isSpeaking && !stopped) startWakeListening()
        }, 700)
    }

    private fun startCommandListening() {
        if (isSpeaking || stopped) return

        mainRecognizer?.destroy()
        mainRecognizer = createRecognizer() ?: return

        mainRecognizer?.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    handler.postDelayed({
                        if (!isSpeaking) startCommandListening()
                    }, 500)
                }

                override fun onResults(results: Bundle?) {
                    val command = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull()?.trim() ?: ""

                    if (command.isNotBlank()) {
                        handleCommand(command)
                    } else {
                        startCommandListening()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        try {
            mainRecognizer?.startListening(speechIntent())
        } catch (_: Exception) {
            startWakeListening()
        }
    }

    private fun handleCommand(command: String) {
        val text = command.lowercase(Locale.ROOT)

        when {
            text.contains("open youtube") -> openApp(
                "com.google.android.youtube", "YouTube"
            )

            text.contains("open instagram") -> openApp(
                "com.instagram.android", "Instagram"
            )

            text.contains("open whatsapp") -> openApp(
                "com.whatsapp", "WhatsApp"
            )

            text == "stop" || text == "stop jarvis" -> {
                stopJarvisSpeech()
            }

            else -> askAI(command)
        }
    }

    private fun openApp(packageName: String, appName: String) {
        try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
        mainRecognizer?.destroy()
        mainRecognizer = null

        Thread {
            try {
                val connection =
                    URL(apiUrl).openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type", "application/json"
                )

                val body = JSONObject()
                    .put("message", question)
                    .toString()

                connection.outputStream.use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                }

                val responseCode = connection.responseCode
                val stream = if (responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                connection.disconnect()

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
                    speak("Sorry, I cannot connect to AI right now.")
                }
            }
        }.start()
    }

    private fun speak(message: String) {
        if (!ttsReady || stopped) return

        isSpeaking = true
        mainRecognizer?.cancel()
        mainRecognizer?.destroy()
        mainRecognizer = null

        startStopListening()

        tts?.speak(
            message,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "JARVIS_ANSWER"
        )
    }

    private fun startStopListening() {
        stopStopListening()
        stopRecognizer = createRecognizer() ?: return

        stopRecognizer?.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (isSpeaking && !stopped) {
                        handler.postDelayed({
                            startStopListening()
                        }, 400)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val words = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull()?.lowercase(Locale.ROOT) ?: ""

                    if (isStopCommand(words)) {
                        stopJarvisSpeech()
                    } else if (isSpeaking && !stopped) {
                        startStopListening()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val words = partialResults?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )?.firstOrNull()?.lowercase(Locale.ROOT) ?: ""

                    if (isStopCommand(words)) {
                        stopJarvisSpeech()
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )

        try {
            stopRecognizer?.startListening(speechIntent())
        } catch (_: Exception) {}
    }

    private fun isStopCommand(text: String): Boolean {
        return text.contains("stop") ||
            text.contains("ఆపు") ||
            text.contains("ఆపేయ్") ||
            text.contains("చాలు")
    }

    private fun stopStopListening() {
        stopRecognizer?.cancel()
        stopRecognizer?.destroy()
        stopRecognizer = null
    }

    private fun stopJarvisSpeech() {
        isSpeaking = false
        tts?.stop()
        stopStopListening()
        startWakeListening()
    }

    override fun onDestroy() {
        stopped = true
        isSpeaking = false

        handler.removeCallbacksAndMessages(null)

        mainRecognizer?.destroy()
        stopRecognizer?.destroy()
        tts?.stop()
        tts?.shutdown()

        mainRecognizer = null
        stopRecognizer = null
        tts = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
