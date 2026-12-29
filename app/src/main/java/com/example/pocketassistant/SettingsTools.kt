package com.example.pocketassistant

import android.app.*
import android.content.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet

class SettingsTools(private val context: Context, private val log: (String) -> Unit) : ToolSet {

    @Tool(description = "Turn the flashlight on or off")
    fun setFlashlight(@ToolParam(description = "True for on") on: Boolean): Map<String, String> = attempt {
        val camera = context.getSystemService(CameraManager::class.java)
        val id = camera.cameraIdList.first {
            camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        camera.setTorchMode(id, on)
        if (on) "Flashlight on" else "Flashlight off"
    }

    @Tool(description = "Set screen brightness")
    fun setBrightness(@ToolParam(description = "Percent, 0 to 100") percent: Int): Map<String, String> = attempt {
        if (!Settings.System.canWrite(context)) {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
            return@attempt "Permission needed. Allow it on the screen that opened, then ask again"
        }
        val level = percent.coerceIn(0, 100)
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, (level * 255 / 100).coerceAtLeast(1))
        "Brightness set to $level percent"
    }

    @Tool(description = "Change the phone's sound mode to silent, vibrate or normal")
    fun setSoundMode(
        @ToolParam(description = "silent, vibrate or normal") mode: String,
        @ToolParam(description = "Minutes until the old mode returns. 0 to keep it") minutes: Int = 0
    ): Map<String, String> = attempt {
        val target = when (mode.lowercase()) {
            "silent" -> AudioManager.RINGER_MODE_SILENT
            "vibrate" -> AudioManager.RINGER_MODE_VIBRATE
            "normal" -> AudioManager.RINGER_MODE_NORMAL
            else -> return@attempt "Unknown mode: $mode"
        }
        if (!context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
            open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return@attempt "Permission needed. Allow this app on the screen that opened, then ask again"
        }
        val audio = context.getSystemService(AudioManager::class.java)
        val prefs = context.getSharedPreferences("sound", Context.MODE_PRIVATE)
        // Remember the mode from before the first timed change
        val old = prefs.getInt("old", audio.ringerMode)
        val alarms = context.getSystemService(AlarmManager::class.java)
        alarms.cancel(RestoreSoundReceiver.pending(context))
        prefs.edit().clear().apply()
        audio.ringerMode = target
        if (minutes <= 0) return@attempt "Phone set to $mode"

        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit().putInt("old", old).putLong("until", until).apply()
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, RestoreSoundReceiver.pending(context))
        "Phone set to $mode for $minutes minutes"
    }

    @Tool(description = "Turn Bluetooth on or off")
    fun openBluetooth(): Map<String, String> = attempt {
        open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        "Opened Bluetooth settings. The user must tap the switch"
    }

    private fun open(intent: Intent) = context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun attempt(block: () -> String): Map<String, String> {
        val message = try { block() } catch (e: Exception) { "Failed: ${e.message}" }
        log(message)
        return mapOf("result" to message)
    }
}

// Puts the sound mode back, and reschedules that after a restart
class RestoreSoundReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val prefs = c.getSharedPreferences("sound", Context.MODE_PRIVATE)
        if (!prefs.contains("old")) return
        val until = prefs.getLong("until", 0)
        if (until > System.currentTimeMillis()) {
            c.getSystemService(AlarmManager::class.java)
                .setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, pending(c))
        } else {
            runCatching {
                c.getSystemService(AudioManager::class.java).ringerMode = prefs.getInt("old", 2)
            }
            prefs.edit().clear().apply()
        }
    }

    companion object {
        fun pending(c: Context): PendingIntent = PendingIntent.getBroadcast(
            c, 0, Intent(c, RestoreSoundReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}