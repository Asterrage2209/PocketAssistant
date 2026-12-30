package com.example.pocketassistant

import android.app.*
import android.content.*
import java.time.*
import java.time.format.DateTimeFormatter
import org.json.JSONObject

val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]")

data class Reminder(val id: Int, val text: String, val start: LocalDateTime, val repeat: String) {
    // Next time this should ring. A one-time reminder has only its start.
    fun next(now: LocalDateTime = LocalDateTime.now()): LocalDateTime {
        if (repeat == "none") return start
        return generateSequence(0L) { it + 1 }.map {
            when (repeat) {
                "daily" -> start.plusDays(it)
                "weekly" -> start.plusWeeks(it)
                else -> start.plusMonths(it)
            }
        }.first { it.isAfter(now) }
    }
}

object Reminders {
    private fun prefs(c: Context) = c.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    fun all(c: Context): List<Reminder> = prefs(c).all.values.map {
        val j = JSONObject(Vault.open(it as String))
        Reminder(j.getInt("id"), j.getString("text"),
            LocalDateTime.parse(j.getString("start"), TIME_FORMAT), j.getString("repeat"))
    }.sortedBy { it.next() }

    fun add(c: Context, text: String, start: LocalDateTime, repeat: String): Reminder {
        val id = (all(c).maxOfOrNull { it.id } ?: 0) + 1
        val r = Reminder(id, text, start, repeat)
        val json = JSONObject().put("id", id).put("text", text)
            .put("start", start.format(TIME_FORMAT)).put("repeat", repeat)
        prefs(c).edit().putString("$id", Vault.seal(json.toString())).apply()
        schedule(c, r)
        return r
    }

    fun remove(c: Context, id: Int) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, id))
        prefs(c).edit().remove("$id").apply()
    }

    fun schedule(c: Context, r: Reminder) {
        val millis = r.next().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        c.getSystemService(AlarmManager::class.java)
            .setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending(c, r.id))
    }

    private fun pending(c: Context, id: Int) = PendingIntent.getBroadcast(
        c, id, Intent(c, ReminderReceiver::class.java).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val r = Reminders.all(c).find { it.id == intent.getIntExtra("id", -1) } ?: return
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("reminders", "Reminders", NotificationManager.IMPORTANCE_HIGH))
        manager.notify(r.id, Notification.Builder(c, "reminders")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Reminder").setContentText(r.text).build())
        if (r.repeat == "none") Reminders.remove(c, r.id) else Reminders.schedule(c, r)
    }
}

// Scheduled alarms are lost on restart, so set them again
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Reminders.all(c).forEach { Reminders.schedule(c, it) }
        }
    }
}