package com.example.pocketassistant

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class Event(val id: Long, val title: String, val begin: Long, val end: Long, val repeats: Boolean)

private val SHOW = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)
private fun LocalDateTime.millis() = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
private fun Long.local() = LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())

class CalendarTools(
    private val context: Context,
    private val log: (String) -> Unit,
    private val confirm: (String, () -> Unit) -> Unit
) : ToolSet {

    @Tool(description = "Create a meeting or calendar event")
    fun createMeeting(
        @ToolParam(description = "Title, such as Meeting with Priya") title: String,
        @ToolParam(description = "Start as yyyy-MM-dd HH:mm") start: String,
        @ToolParam(description = "Length in minutes. Default: 60") minutes: Int = 60
    ): Map<String, String> {
        if (!allowed()) return result("Calendar permission is not allowed")
        val from = parse(start) ?: return result("Invalid date or time: $start")
        if (from.isBefore(LocalDateTime.now())) return result("That time has already passed")
        if (minutes !in 5..1440) return result("Length must be 5 minutes to 24 hours")

        val save = { insert(title, from, minutes) }
        val clash = clash(from, minutes) ?: return result(save())
        // Only a tap can double-book
        confirm("Clashes with ${clash.title}. Book $title at ${from.format(SHOW)} anyway?") { log(save()) }
        val free = nextFree(from, minutes).format(SHOW)
        return result("Not booked: clashes with ${clash.title}. Suggest $free to the user and ask.")
    }

    @Tool(description = "List the meetings on one date, with their ids")
    fun listMeetings(
        @ToolParam(description = "Date as yyyy-MM-dd") date: String
    ): Map<String, String> {
        if (!allowed()) return result("Calendar permission is not allowed")
        val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return result("Invalid date: $date")
        val list = events(day.atStartOfDay(), day.plusDays(1).atStartOfDay()).joinToString("; ") {
            "id ${it.id}: ${it.title}, ${it.begin.local().format(SHOW)}"
        }
        return result(list.ifEmpty { "No meetings on $date" })
    }

    @Tool(description = "Find free time between 9 AM and 7 PM on one date")
    fun findFreeTime(
        @ToolParam(description = "Date as yyyy-MM-dd") date: String
    ): Map<String, String> {
        if (!allowed()) return result("Calendar permission is not allowed")
        val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return result("Invalid date: $date")
        var cursor = day.atTime(9, 0)
        val close = day.atTime(19, 0)
        val gaps = mutableListOf<String>()
        for (e in events(cursor, close)) {
            if (e.begin.local().isAfter(cursor)) gaps.add("${cursor.toLocalTime()} to ${e.begin.local().toLocalTime()}")
            cursor = maxOf(cursor, e.end.local())
        }
        if (cursor.isBefore(close)) gaps.add("${cursor.toLocalTime()} to ${close.toLocalTime()}")
        return result(if (gaps.isEmpty()) "No free time on $date" else "Free on $date: ${gaps.joinToString()}")
    }

    @Tool(description = "Move a meeting. Call listMeetings first to get the id and its date")
    fun moveMeeting(
        @ToolParam(description = "Meeting id") id: Int,
        @ToolParam(description = "Current date of the meeting, yyyy-MM-dd") date: String,
        @ToolParam(description = "New start as yyyy-MM-dd HH:mm") newStart: String
    ): Map<String, String> {
        val e = find(id, date) ?: return result("No meeting with id $id on $date")
        if (e.repeats) return result("Repeating meetings must be changed in the Calendar app")
        val to = parse(newStart) ?: return result("Invalid date or time: $newStart")
        if (to.isBefore(LocalDateTime.now())) return result("That time has already passed")
        val length = e.end - e.begin
        val clash = clash(to, (length / 60000).toInt(), e.id)
        val warning = clash?.let { " This clashes with ${it.title}." } ?: ""
        confirm("Move ${e.title} to ${to.format(SHOW)}?$warning") {
            val values = ContentValues().apply {
                put(Events.DTSTART, to.millis())
                put(Events.DTEND, to.millis() + length)
            }
            val n = context.contentResolver.update(uri(e.id), values, null, null)
            log(if (n > 0) "Moved ${e.title} to ${to.format(SHOW)}" else "Could not move ${e.title}")
        }
        return result("Waiting for the user to tap Confirm. Not moved yet.$warning")
    }

    @Tool(description = "Cancel a meeting. Call listMeetings first to get the id and its date")
    fun cancelMeeting(
        @ToolParam(description = "Meeting id") id: Int,
        @ToolParam(description = "Date of the meeting, yyyy-MM-dd") date: String
    ): Map<String, String> {
        val e = find(id, date) ?: return result("No meeting with id $id on $date")
        if (e.repeats) return result("Repeating meetings must be cancelled in the Calendar app")
        confirm("Cancel ${e.title}, ${e.begin.local().format(SHOW)}?") {
            val n = context.contentResolver.delete(uri(e.id), null, null)
            log(if (n > 0) "Cancelled ${e.title}" else "Could not cancel ${e.title}")
        }
        return result("Waiting for the user to tap Confirm. Not cancelled yet.")
    }

    private fun insert(title: String, from: LocalDateTime, minutes: Int): String {
        // Use the main calendar that this phone is allowed to write to
        val calendar = context.contentResolver.query(
            Calendars.CONTENT_URI, arrayOf(Calendars._ID),
            "${Calendars.CALENDAR_ACCESS_LEVEL} >= ${Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${Calendars.VISIBLE} = 1",
            null, "${Calendars.IS_PRIMARY} DESC"
        )?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return "No writable calendar found"

        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, calendar)
            put(Events.TITLE, title)
            put(Events.DTSTART, from.millis())
            put(Events.DTEND, from.plusMinutes(minutes.toLong()).millis())
            put(Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
        }
        val saved = context.contentResolver.insert(Events.CONTENT_URI, values)
        return if (saved != null) "Booked $title, ${from.format(SHOW)}" else "Could not book $title"
    }

    // Timed events that overlap the range; all-day events are ignored
    private fun events(from: LocalDateTime, to: LocalDateTime): List<Event> {
        val range = Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(range, from.millis())
        ContentUris.appendId(range, to.millis())
        val list = mutableListOf<Event>()
        context.contentResolver.query(
            range.build(),
            arrayOf(Instances.EVENT_ID, Instances.TITLE, Instances.BEGIN, Instances.END, Instances.RRULE),
            "${Instances.ALL_DAY} = 0 AND ${Instances.VISIBLE} = 1", null, "${Instances.BEGIN} ASC"
        )?.use {
            while (it.moveToNext()) {
                val e = Event(it.getLong(0), it.getString(1) ?: "Untitled", it.getLong(2), it.getLong(3), it.getString(4) != null)
                if (e.begin < to.millis() && e.end > from.millis()) list.add(e)
            }
        }
        return list
    }

    private fun clash(from: LocalDateTime, minutes: Int, ignore: Long = -1) =
        events(from, from.plusMinutes(minutes.toLong())).firstOrNull { it.id != ignore }

    private fun nextFree(from: LocalDateTime, minutes: Int): LocalDateTime {
        var time = from
        while (true) time = (clash(time, minutes) ?: return time).end.local()
    }

    private fun find(id: Int, date: String): Event? {
        val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
        if (!allowed()) return null
        return events(day.atStartOfDay(), day.plusDays(1).atStartOfDay()).find { it.id == id.toLong() }
    }

    private fun uri(id: Long) = ContentUris.withAppendedId(Events.CONTENT_URI, id)
    private fun parse(text: String) = runCatching { LocalDateTime.parse(text, TIME_FORMAT) }.getOrNull()

    private fun allowed() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to message)
    }
}