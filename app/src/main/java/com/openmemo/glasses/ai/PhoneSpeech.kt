package com.openmemo.glasses.ai

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech

/** What the phone itself can do for listening and speaking, for Home's agent card. */
object PhoneSpeech {
    /**
     * Whether Phone listening can work: Android hands it to the phone's default recognizer, and fails when none
     * is set, even with recognition apps installed (GrapheneOS sets none).
     */
    fun hasDefaultRecognizer(context: Context): Boolean {
        val chosen = try {
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
        } catch (_: SecurityException) {
            return SpeechRecognizer.isRecognitionAvailable(context)
        }
        return ComponentName.unflattenFromString(chosen.orEmpty()) != null && SpeechRecognizer.isRecognitionAvailable(context)
    }

    fun hasOnDeviceRecognizer(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** Whether a text-to-speech engine (such as SherpaTTS) is installed for the phone voice. */
    fun hasTtsEngine(context: Context): Boolean =
        context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).isNotEmpty()
}
