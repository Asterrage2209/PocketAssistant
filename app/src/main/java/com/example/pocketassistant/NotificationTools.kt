package com.example.pocketassistant

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.LocalDate
import java.time.ZoneId

data class Alert(val key: String, val app: String, val text: String, val category: String?, val time: Long)

class NotificationTools(
    private val context: Context,
    private val log: (String) -> Unit,
    private val summarize: (String) -> Unit
) : ToolSet {

    // Urgency is decided by fixed rules, so the result is predictable
    private val urgentWords = Regex(
        """\b(urgent|asap|emergency|immediately|deadline|due today|overdue|failed|missed call)\b""",
        RegexOption.IGNORE_CASE
    )

    @Tool(description = "Tell what the user missed: summarize today's notifications and show urgent ones")
    fun missedNotifications(
        @ToolParam(description = "True if only urgent ones are wanted") urgentOnly: Boolean = false
    ): Map<String, String> {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        if (enabled?.contains(context.packageName) != true) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return result("Allow notification access on the screen that opened, then ask again")
        }
        val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val today = MessageListener.alerts().filter { it.time >= midnight }
        val urgent = today.filter {
            it.category == Notification.CATEGORY_CALL || it.category == Notification.CATEGORY_ALARM ||
                    it.category == "missed_call" || urgentWords.containsMatchIn(it.text)
        }
        if (today.isEmpty()) return result("No notifications captured today")
        if (urgent.isNotEmpty())
            log("Urgent:\n" + urgent.takeLast(5).joinToString("\n") { "${it.app}: ${it.text.take(150)}" })
        else log("Nothing marked urgent")

        if (!urgentOnly) {
            summarize(today.takeLast(25).joinToString("\n") { "${it.app}: ${it.text.take(200)}" })
            log("Summarizing ${minOf(today.size, 25)} of ${today.size} notifications")
        }
        return mapOf("result" to "Shown to the user by the app. Say nothing else")
    }

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to message)
    }
}