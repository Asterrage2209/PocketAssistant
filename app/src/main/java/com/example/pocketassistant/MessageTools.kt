package com.example.pocketassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet

class MessageTools(
    private val context: Context,
    private val log: (String) -> Unit,
    private val confirm: (String, () -> Unit) -> Unit
) : ToolSet {

    // Message text waiting to be summarized by a model that has no tools
    @Volatile var toSummarize: String? = null

    // What the user typed or spoke
    @Volatile var userText: String = ""

    // Subject and body of a draft waiting for the user to pick an address
    @Volatile private var waiting: Pair<String, String>? = null

    private val emailPattern = Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+""")

    fun finishDraft(reply: String): Boolean {
        val (subject, body) = waiting ?: return false
        waiting = null
        val address = emailPattern.find(reply)?.value ?: return false
        userText = reply
        draftEmail(address, subject, body)
        return true
    }

    private val speaker: TextToSpeech = TextToSpeech(context) {}

    @Tool(description = "Send a text message to a contact")
    fun sendMessage(
        @ToolParam(description = "Contact name") name: String,
        @ToolParam(description = "The message, written as the user would send it") text: String,
        @ToolParam(description = "sms or whatsapp. Default: sms") app: String = "sms"
    ): Map<String, String> {
        // The model sometimes picks SMS for an email address, so redirect it
        if ("@" in name) return draftEmail(name, "Message", text)
        if (!allowed(Manifest.permission.READ_CONTACTS)) return result("Contacts permission is not allowed")
        val found = find(name)
        if (found.isEmpty()) return result("No contact found for $name")
        val (who, number) = found.singleOrNull()
            ?: return result("Ask the user which one: ${found.take(5).joinToString("; ") { "${it.first} ${it.second}" }}")

        if (app.equals("whatsapp", true)) {
            var digits = number.filter(Char::isDigit).trimStart('0')
            if (digits.length == 10) digits = "91$digits" // assumes an Indian number
            val link = Uri.parse("https://wa.me/$digits?text=${Uri.encode(text)}")
            return try {
                context.startActivity(Intent(Intent.ACTION_VIEW, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                result("Opened WhatsApp for $who. The user must tap send")
            } catch (e: Exception) {
                result("Could not open WhatsApp: ${e.message}")
            }
        }

        if (!allowed(Manifest.permission.SEND_SMS)) return result("SMS permission is not allowed")
        confirm("Send SMS to $who ($number): \"$text\"?") {
            try {
                val sms = context.getSystemService(SmsManager::class.java)
                sms.sendMultipartTextMessage(number, null, sms.divideMessage(text), null, null)
                log("SMS to $who handed to the phone for sending")
            } catch (e: Exception) {
                log("Could not send: ${e.message}")
            }
        }
        return result("Waiting for the user to tap Confirm. Not sent yet")
    }

    @Tool(description = "Read aloud or summarize recently received messages")
    fun recentMessages(
        @ToolParam(description = "Sender or group name. Empty for all") from: String = "",
        @ToolParam(description = "True to read aloud, false to summarize") readAloud: Boolean = false
    ): Map<String, String> = show(from, readAloud, false)

    @Tool(description = "Read aloud or summarize recently received emails")
    fun recentEmails(
        @ToolParam(description = "Sender name. Empty for all") from: String = "",
        @ToolParam(description = "True to read aloud, false to summarize") readAloud: Boolean = false
    ): Map<String, String> = show(from, readAloud, true)

    @Tool(description = "Write an email or a reply and open it as a draft")
    fun draftEmail(
        @ToolParam(description = "Contact name or email address") to: String,
        @ToolParam(description = "Subject") subject: String,
        @ToolParam(description = "Polite email body") body: String
    ): Map<String, String> {
        // An address given in the command is used as it is
        var address = emailPattern.find(userText)?.value ?: to.trim()
        if ("@" !in address) {
            if (!allowed(Manifest.permission.READ_CONTACTS)) return result("Contacts permission is not allowed")
            val found = emails(address)
            if (found.isEmpty()) return result("No email address found for $to. Ask the user for it")
            address = found.singleOrNull() ?: run {
                waiting = subject to body
                return result("Ask the user which address: ${found.take(5).joinToString()}")
            }
        }
        val link = "mailto:$address?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
        return open(Intent(Intent.ACTION_SENDTO, Uri.parse(link)), "Draft to $address opened. The user must tap send")
    }

    @Tool(description = "Search for an email in Gmail")
    fun findEmail(@ToolParam(description = "Sender or keywords") query: String): Map<String, String> =
        open(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.gm")
            .putExtra("query", query), "Searching Gmail for $query")

    private fun open(intent: Intent, done: String): Map<String, String> = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        result(done)
    } catch (e: Exception) {
        result("Could not open the email app: ${e.message}")
    }

    private fun emails(name: String): List<String> {
        val all = mutableListOf<String>()
        val table = android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI
        context.contentResolver.query(
            table, arrayOf("data1"), "display_name LIKE ?", arrayOf("%$name%"), null
        )?.use { while (it.moveToNext()) it.getString(0)?.let(all::add) }
        return all.distinctBy { it.lowercase() }
    }

    private fun show(from: String, readAloud: Boolean, emailsOnly: Boolean): Map<String, String> {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        if (enabled?.contains(context.packageName) != true) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return result("Allow notification access on the screen that opened, then ask again")
        }
        val messages = MessageListener.recent()
            .filter { it.first.startsWith("Email from ") == emailsOnly && it.first.contains(from, true) }
            .takeLast(15)
        if (messages.isEmpty()) return result(if (emailsOnly) "No recent email notifications" else "No recent messages found")
        val text = messages.joinToString("\n") { "${it.first}: ${it.second.take(300)}" }
        if (readAloud) {
            log(text)
            speaker.speak(text.take(3000), TextToSpeech.QUEUE_FLUSH, null, "messages")
            return mapOf("result" to "Read aloud to the user")
        }
        toSummarize = text
        log("Summarizing ${messages.size} messages")
        return mapOf("result" to "The app will show the summary. Say nothing else")
    }

    // Returns (name, number) pairs, preferring a full name match
    private fun find(name: String): List<Pair<String, String>> {
        val all = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%${name.trim()}%"), null
        )?.use {
            while (it.moveToNext()) all.add((it.getString(0) ?: continue) to (it.getString(1) ?: continue))
        }
        return all.filter { it.first.equals(name.trim(), true) }.ifEmpty { all }
            .distinctBy { it.second.filter(Char::isDigit).takeLast(10) }
    }

    fun shutdown() = speaker.shutdown()

    private fun allowed(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to message)
    }
}