package com.example.pocketassistant

import android.content.Context
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolSet
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class BriefingTools(private val context: Context, private val log: (String) -> Unit) : ToolSet {

    fun handle(text: String): Boolean {
        val asked = Regex(
            """^\s*(what does my day look like|what'?s my day( like)?|(give me )?(my )?(daily )?briefing|brief me)( today)?[\s?.!]*$""",
            RegexOption.IGNORE_CASE
        ).matches(text.replace('’', '\''))
        if (asked) dailyBriefing()
        return asked
    }

    @Tool(description = "Daily briefing: today's meetings, reminders and emails")
    fun dailyBriefing(): Map<String, String> {
        val today = LocalDate.now()
        val meetings = CalendarTools(context, {}, { _, _ -> })
            .listMeetings(today.toString())["result"].orEmpty()
            .replace(Regex("""id \d+: """), "").replace("; ", "\n")

        val time = DateTimeFormatter.ofPattern("h:mm a")
        val reminders = Reminders.all(context)
            .filter { it.next().toLocalDate() == today }
            .joinToString("\n") { "${it.next().format(time)}  ${it.text}" }

        val midnight = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val urgent = Regex("""\b(urgent|asap|deadline|important|due|action required)\b""", RegexOption.IGNORE_CASE)
        // Urgent-looking emails first, then the newest
        val emails = MessageListener.alerts()
            .filter { it.app == "Gmail" && it.time >= midnight }
            .sortedWith(compareByDescending<Alert> { urgent.containsMatchIn(it.text) }.thenByDescending { it.time })
            .take(5)
            .joinToString("\n") { it.text.take(120) }

        log("Meetings\n$meetings")
        log("Reminders\n${reminders.ifEmpty { "None for the rest of today" }}")
        log("New emails\n${emails.ifEmpty { "None captured today" }}")
        return mapOf("result" to "Briefing already shown to the user. Say nothing else")
    }
}