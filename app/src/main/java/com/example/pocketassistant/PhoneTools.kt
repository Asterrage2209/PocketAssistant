package com.example.pocketassistant

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.LocalDateTime

class PhoneTools(
    private val context: Context,
    private val log: (String) -> Unit,
    private val confirm: (String, () -> Unit) -> Unit
) : ToolSet {

    // What the user actually typed, set before each message goes to the model
    @Volatile var userText: String = ""

    // The unfinished request that userText is answering, if any
    @Volatile var request: String = ""

    // Reads "in 5 seconds" or "after 1 hour and 30 minutes" without using the model
    private fun typedDelay(): Long? {
        val unit = "(?:seconds?|secs?|minutes?|mins?|hours?|hrs?)"
        val phrase = Regex("""\b(?:in|after)\s+((?:\d+\s*$unit\b\s*(?:and\s+)?)+)""", RegexOption.IGNORE_CASE)
            .find(userText) ?: return null
        return Regex("""(\d+)\s*([smh])""", RegexOption.IGNORE_CASE)
            .findAll(phrase.groupValues[1])
            .sumOf {
                val size = when (it.groupValues[2].lowercase()) { "h" -> 3600L; "m" -> 60L; else -> 1L }
                it.groupValues[1].toLong() * size
            }
    }

    // An alarm waiting for the user to say AM or PM
    @Volatile private var waiting: Triple<Int, Int, Boolean>? = null

    // The hour typed as 1 to 12 with no AM, PM or time of day, such as "at 2"
    private fun unclearHour(words: String): Pair<Int, Int>? {
        val hasPeriod = Regex("""\d\s*[ap]\.?m\b|morning|afternoon|evening|night|noon""", RegexOption.IGNORE_CASE)
        if (hasPeriod.containsMatchIn(userText)) return null
        val match = Regex("""\b(?:$words)\s+([1-9]|1[0-2])(?:[.:]([0-5]\d))?(?![\d:])(?!\s*(?:sec|min|hour|day))""",
            RegexOption.IGNORE_CASE).find(userText) ?: return null
        return match.groupValues[1].toInt() to (match.groupValues[2].toIntOrNull() ?: 0)
    }

    // Handles a short answer such as "pm" without using the model
    fun finishAlarm(reply: String): Boolean {
        val (hour, minute, everyDay) = waiting ?: return false
        val word = Regex("""(?<![a-z])(a\.?m(?![a-z])|p\.?m(?![a-z])|morning|afternoon|evening|night)""",
            RegexOption.IGNORE_CASE).find(reply)?.groupValues?.get(1)?.lowercase()
        if (word == null || reply.length > 30) return false
        waiting = null
        val pm = when {
            word.startsWith("p") || word == "afternoon" || word == "evening" -> true
            word == "night" -> hour in 5..11
            else -> false
        }
        userText = ""
        setAlarm(hour % 12 + if (pm) 12 else 0, minute, "Alarm", everyDay)
        return true
    }

    // Plain alarm commands are read directly, so the model cannot guess or misreport
    fun directAlarm(text: String): Boolean {
        val match = Regex(
            """^\s*(?:please\s+)?(?:(?:set|create)\s+(?:an?\s+)?alarm\s+(?:for|at)|wake\s+me(?:\s+up)?\s+at)\s+""" +
                    """(\d{1,2})(?:[.:](\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?(?:\s+tomorrow)?[\s.!?]*$""",
            RegexOption.IGNORE_CASE
        ).find(text) ?: return false
        val (typed, mins, period) = match.destructured
        val hour = typed.toInt()
        val minute = mins.toIntOrNull() ?: 0
        if (hour > 23 || minute > 59 || (period.isNotEmpty() && hour !in 1..12)) return false

        userText = ""
        if (period.isNotEmpty()) {
            val pm = period.startsWith("p", ignoreCase = true)
            setAlarm(hour % 12 + if (pm) 12 else 0, minute)
        } else if (hour in 1..12 && !typed.startsWith("0")) {
            waiting = Triple(hour, minute, false)
            log("Should that be %d:%02d AM or PM?".format(hour, minute))
        } else {
            setAlarm(hour, minute)
        }
        return true
    }

    @Tool(description = "Set an alarm in the Clock app. Always use this to wake the user up")
    fun setAlarm(
        @ToolParam(description = "Hour in 24-hour format, 0 to 23") hour: Int,
        @ToolParam(description = "Minute, 0 to 59. Default: 0") minute: Int = 0,
        @ToolParam(description = "Short label. Default: Alarm") label: String = "Alarm",
        @ToolParam(description = "True to ring every day. Default: false") everyDay: Boolean = false
    ): Map<String, String> {
        // Never trust the model's values without checking them
        if (hour !in 0..23 || minute !in 0..59) return result(false, "Invalid time $hour:$minute")

        unclearHour("at|for")?.let { (h, m) ->
            waiting = Triple(h, m, everyDay)
            val ask = "Should that be %d:%02d AM or PM?".format(h, m)
            log(ask)
            // Not a failure: tell the model so, or it invents a reason
            return mapOf("status" to "waiting", "message" to "Not an error. Reply with only this question: $ask")
        }

        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (everyDay) intent.putExtra(AlarmClock.EXTRA_DAYS, ArrayList((1..7).toList()))

        return try {
            context.startActivity(intent)
            result(true, "Alarm request for %02d:%02d sent to Clock".format(hour, minute))
        } catch (e: Exception) {
            result(false, "Could not set alarm: ${e.message}")
        }
    }

    @Tool(description = "Start a countdown timer right now")
    fun setTimer(
        @ToolParam(description = "Total length in seconds") seconds: Int,
        @ToolParam(description = "Short label. Default: Timer") label: String = "Timer"
    ): Map<String, String> {
        if (seconds !in 1..86400) return result(false, "Timer must be 1 second to 24 hours")
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            result(true, "Timer request for $seconds seconds sent to Clock")
        } catch (e: Exception) {
            result(false, "Could not start timer: ${e.message}")
        }
    }

    @Tool(description = "Timer that must start later, such as 'a 2 minute timer after 1 minute'")
    fun setDelayedTimer(
        @ToolParam(description = "Seconds to wait before the timer starts") delaySeconds: Int,
        @ToolParam(description = "Length of the timer in seconds") durationSeconds: Int
    ): Map<String, String> {
        if (delaySeconds !in 1..86400 || durationSeconds !in 1..86400)
            return result(false, "Delay and length must each be 1 second to 24 hours")
        if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
            return result(false, "Please allow notifications for this app")
        val start = LocalDateTime.now().plusSeconds(delaySeconds.toLong())
        val end = start.plusSeconds(durationSeconds.toLong())
        Reminders.add(context, "Your $durationSeconds second timer has started", start, "none")
        Reminders.add(context, "Your $durationSeconds second timer is done", end, "none")
        return result(true, "Timer starts ${start.format(TIME_FORMAT)}, ends ${end.format(TIME_FORMAT)}")
    }

    @Tool(description = "Create a reminder about a task. Never use this to wake the user up")
    fun addReminder(
        @ToolParam(description = "What to remind about") text: String,
        @ToolParam(description = "Date and time as yyyy-MM-dd HH:mm. Leave empty if inSeconds is used") time: String = "",
        @ToolParam(description = "For 'in 30 seconds' or 'in 5 minutes': the delay converted to seconds. Otherwise 0") inSeconds: Int = 0,
        @ToolParam(description = "none, daily, weekly or monthly. Default: none") repeat: String = "none"
    ): Map<String, String> {
        val isMessage = Regex("""^\s*(please\s+)?(text|message|sms|whatsapp|send|email|mail|reply|tell(?!\s+me\b))\b""",
            RegexOption.IGNORE_CASE).containsMatchIn(userText)
        if (isMessage && !userText.contains("remind", ignoreCase = true))
            return result(false, "No reminder made. This is a message request, so use sendMessage")
        // The app does the date arithmetic for relative times, not the model
        val delay = typedDelay()?.takeIf { repeat == "none" } ?: inSeconds.toLong()
        val start = if (delay > 0) LocalDateTime.now().plusSeconds(delay)
        else runCatching { LocalDateTime.parse(time, TIME_FORMAT) }.getOrNull()
            ?: return result(false, "Invalid date or time: $time")
        // Alarm and wake-up requests always go to Clock, even if the model picks a reminder
        val asked = "$request $userText"
        if (Regex("""\b(alarm|wake)\b""", RegexOption.IGNORE_CASE).containsMatchIn(asked) &&
            !asked.contains("remind", ignoreCase = true)
        ) return setAlarm(start.hour, start.minute, "Alarm", repeat == "daily")
        if (repeat !in listOf("none", "daily", "weekly", "monthly"))
            return result(false, "Unsupported repeat: $repeat")
        if (repeat == "none" && !start.isAfter(LocalDateTime.now()))
            return result(false, "That time has already passed")
        if (delay <= 0) unclearHour("at")?.let { (h, m) ->
            if (userText.contains("wake", ignoreCase = true)) waiting = Triple(h, m, repeat == "daily")
            return result(false, "Should that be %d:%02d AM or PM?".format(h, m))
        }
        if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled())
            return result(false, "Please allow notifications for this app")
        val r = Reminders.add(context, text, start, repeat)
        return result(true, "Reminder ${r.id}: $text, ${r.next().format(TIME_FORMAT)}, repeat $repeat")
    }

    @Tool(description = "List saved reminders with their ids")
    fun listReminders(): Map<String, String> {
        val list = Reminders.all(context).joinToString("; ") {
            "id ${it.id}: ${it.text}, ${it.next().format(TIME_FORMAT)}, repeat ${it.repeat}"
        }
        return result(true, list.ifEmpty { "No reminders" })
    }

    @Tool(description = "Delete a reminder by id. Call listReminders first to find the id")
    fun deleteReminder(@ToolParam(description = "Reminder id") id: Int): Map<String, String> {
        val r = Reminders.all(context).find { it.id == id }
            ?: return result(false, "No reminder with id $id")
        confirm("Delete reminder: ${r.text}?") {
            Reminders.remove(context, id)
            log("Deleted reminder: ${r.text}")
        }
        return mapOf("status" to "waiting", "message" to "Ask the user to tap Confirm. Not deleted yet.")
    }

    private fun result(ok: Boolean, message: String): Map<String, String> {
        log(message)
        return mapOf("status" to if (ok) "success" else "failed", "message" to message)
    }
}