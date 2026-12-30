package com.openmemo.glasses.bluetooth

import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log

/**
 * Routes Android voice recognition input to the MemoMind One Bluetooth HFP/SCO microphone
 * when connected, and cleanly restores normal audio routing when listening stops.
 */
object BluetoothMicRouter {

    private const val TAG = "OpenMemoAudio"

    @Volatile
    private var scoActive = false

    fun acquireGlassesMic(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val scoDevice = am.availableCommunicationDevices.firstOrNull { dev ->
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (scoDevice != null) {
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    val ok = am.setCommunicationDevice(scoDevice)
                    scoActive = ok
                    Log.i(TAG, "setCommunicationDevice(${scoDevice.productName}, type=${scoDevice.type}) -> $ok")
                    return@runCatching ok
                }
                Log.i(TAG, "No Bluetooth SCO mic available; using phone microphone")
                false
            } else {
                @Suppress("DEPRECATION")
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                @Suppress("DEPRECATION")
                am.startBluetoothSco()
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = true
                scoActive = true
                true
            }
        }.getOrElse { e ->
            Log.w(TAG, "Failed to acquire Bluetooth mic: ${e.message}")
            false
        }
    }

    fun releaseGlassesMic(context: Context) {
        if (!scoActive) return
        scoActive = false
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
            am.mode = AudioManager.MODE_NORMAL
            Log.i(TAG, "Released Bluetooth SCO mic")
        }
    }

    /**
     * Calls [onOpen] once, on the main thread, when the Bluetooth stack reports the headset's audio link (SCO)
     * connected: the glasses mic link is open. Returns a function that stops watching.
     */
    fun watchLinkOpen(context: Context, onOpen: () -> Unit): () -> Unit {
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) != BluetoothHeadset.STATE_AUDIO_CONNECTED) return
                runCatching { app.unregisterReceiver(this) }
                Log.i(TAG, "Bluetooth mic link open")
                onOpen()
            }
        }
        // A protected broadcast that only the Bluetooth stack sends, from its own process.
        ContextCompat.registerReceiver(
            app, receiver, IntentFilter(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED
        )
        return { runCatching { app.unregisterReceiver(receiver) } }
    }
}
