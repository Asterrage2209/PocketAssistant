package com.example.pocketassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog.Calls
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class Contact(val name: String, val number: String, val type: String)

class CallTools(
    private val context: Context,
    private val log: (String) -> Unit
) : ToolSet {

    @Tool(description = "Phone a person from contacts")
    fun callContact(
        @ToolParam(description = "Contact name as the user said it") name: String,
        @ToolParam(description = "True to use the speaker. Default: false") speaker: Boolean = false,
        @ToolParam(description = "mobile, home, work or other, only if the user chose one. Default: empty") type: String = ""
    ): Map<String, String> {
        if (!allowed(Manifest.permission.READ_CONTACTS))
            return result(false, "Contacts permission is not allowed")
        val wanted = name.trim().lowercase()
        if (wanted.isEmpty()) return result(false, "No name given")

        val all = contacts()
        // Best match first: full name, then whole words, then part of a name
        val exact = all.filter { it.name.lowercase() == wanted }
        val words = all.filter { c ->
            val parts = c.name.lowercase().split(" ")
            wanted.split(" ").all { it in parts }
        }
        val partial = all.filter { wanted in it.name.lowercase() }
        var found = exact.ifEmpty { words }.ifEmpty { partial }
        if (type.isNotEmpty()) found = found.filter { it.type.equals(type, true) }.ifEmpty { found }

        if (found.isEmpty()) return result(false, "No contact found for $name")
        // Never guess between people or numbers, or call on a partial match
        if (found.size > 1 || (exact.isEmpty() && words.isEmpty())) {
            val choices = found.take(5).joinToString("; ") { "${it.name} (${it.type}) ${it.number}" }
            return result(false, "Ask the user which one: $choices")
        }
        return dial(found[0].number, found[0].name, speaker)
    }

    @Tool(description = "Call the last dialled number again")
    fun redial(): Map<String, String> {
        val last = callLog(Calls.OUTGOING_TYPE, 1)
            ?: return result(false, "Call log permission is not allowed")
        val call = last.firstOrNull() ?: return result(false, "No outgoing calls found")
        return dial(call.first, call.second, false)
    }

    @Tool(description = "Show recent missed calls")
    fun missedCalls(): Map<String, String> {
        val calls = callLog(Calls.MISSED_TYPE, 5)
            ?: return result(false, "Call log permission is not allowed")
        val format = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)
        val text = calls.joinToString("; ") { "${it.second} on ${format.format(Date(it.third))}" }
        return result(true, if (text.isEmpty()) "No missed calls" else "Missed calls: $text")
    }

    private fun dial(number: String, who: String, speaker: Boolean): Map<String, String> {
        if (!allowed(Manifest.permission.CALL_PHONE))
            return result(false, "Phone permission is not allowed")
        val intent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))
            .putExtra(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, speaker)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            result(true, "Calling $who")
        } catch (e: Exception) {
            result(false, "Could not call: ${e.message}")
        }
    }

    private fun contacts(): List<Contact> {
        val list = mutableListOf<Contact>()
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE),
            null, null, null
        )?.use {
            while (it.moveToNext()) {
                val type = when (it.getInt(2)) {
                    Phone.TYPE_MOBILE -> "mobile"
                    Phone.TYPE_HOME -> "home"
                    Phone.TYPE_WORK -> "work"
                    else -> "other"
                }
                list.add(Contact(it.getString(0) ?: continue, it.getString(1) ?: continue, type))
            }
        }
        // The same number is often saved twice (phone, Google, WhatsApp)
        return list.distinctBy { it.name.lowercase() + it.number.filter(Char::isDigit).takeLast(10) }
    }

    // Returns (number, name, time), newest first, or null without permission
    private fun callLog(type: Int, limit: Int): List<Triple<String, String, Long>>? {
        if (!allowed(Manifest.permission.READ_CALL_LOG)) return null
        val list = mutableListOf<Triple<String, String, Long>>()
        context.contentResolver.query(
            Calls.CONTENT_URI, arrayOf(Calls.NUMBER, Calls.CACHED_NAME, Calls.DATE),
            "${Calls.TYPE} = ?", arrayOf("$type"), "${Calls.DATE} DESC"
        )?.use {
            while (list.size < limit && it.moveToNext()) {
                val number = it.getString(0) ?: continue
                val saved = it.getString(1)
                list.add(Triple(number, if (saved.isNullOrEmpty()) number else saved, it.getLong(2)))
            }
        }
        return list
    }

    private fun allowed(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun result(ok: Boolean, message: String): Map<String, String> {
        log(message)
        return mapOf("status" to if (ok) "success" else "failed", "message" to message)
    }
}