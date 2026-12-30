package com.example.pocketassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import android.telephony.SmsManager

// No model involved: only the user's own words can start this
class EmergencyHelper(
    private val context: Context,
    private val log: (String) -> Unit,
    private val confirm: (String, () -> Unit) -> Unit
) {
    private val prefs = context.getSharedPreferences("emergency", Context.MODE_PRIVATE)
    private var choosing = false

    private val trigger = Regex(
        """^\s*(please\s+)?(emergency|sos|send\s+(an\s+)?sos|this is an emergency|(call|alert)\s+(my\s+)?emergency contact)[\s!.]*$""",
        RegexOption.IGNORE_CASE
    )
    private val change = Regex(
        """^\s*(set|change)\s+(my\s+)?emergency contact[\s.]*$""", RegexOption.IGNORE_CASE
    )

    fun handle(text: String): Boolean {
        if (trigger.matches(text)) {
            val number = prefs.getString("number", null)?.let(Vault::open)
            if (number == null) ask() else alert(Vault.open(prefs.getString("name", number)!!), number)
            return true
        }
        if (change.matches(text)) {
            ask()
            return true
        }
        if (!choosing) return false
        if (text.trim().equals("cancel", true)) {
            choosing = false
            log("Emergency contact not changed")
        } else choose(text.trim())
        return true
    }

    private fun ask() {
        choosing = true
        log("Who is your emergency contact? Give a contact name or phone number. In a real emergency now, dial 112")
    }

    private fun choose(answer: String) {
        val digits = answer.filter(Char::isDigit)
        val found = if (digits.length >= 10 && answer.none(Char::isLetter)) listOf(answer to answer)
        else find(answer)
        if (found.size != 1) {
            log(if (found.isEmpty()) "No contact found. Type the name or number again, or cancel"
            else "Type the number you want: " + found.take(5).joinToString("; ") { "${it.first} ${it.second}" })
            return
        }
        val (name, number) = found[0]
        choosing = false
        confirm("Save $name ($number) as emergency contact? Saying \"emergency\" will then send your location and call them without asking.") {
            prefs.edit().putString("name", Vault.seal(name)).putString("number", Vault.seal(number)).apply()
            log("Emergency contact saved. Say \"emergency\" to alert them")
        }
    }

    private fun find(name: String): List<Pair<String, String>> {
        if (!allowed(Manifest.permission.READ_CONTACTS)) return emptyList()
        val all = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER),
            "${Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"), null
        )?.use {
            while (it.moveToNext()) all.add((it.getString(0) ?: continue) to (it.getString(1) ?: continue))
        }
        return all.distinctBy { it.second.filter(Char::isDigit).takeLast(10) }
    }

    // Get a location (waiting at most 8 seconds), then send the SMS, then call
    private fun alert(name: String, number: String) {
        log("Emergency: getting your location")
        val handler = Handler(Looper.getMainLooper())
        val cancel = CancellationSignal()
        var done = false

        fun finish(location: Location?) {
            if (done) return
            done = true
            sendSms(name, number, location ?: lastKnown())
            call(name, number)
        }
        handler.postDelayed({ cancel.cancel(); finish(null) }, 8000)
        try {
            val manager = context.getSystemService(LocationManager::class.java)
            manager.getCurrentLocation(LocationManager.FUSED_PROVIDER, cancel, context.mainExecutor) { finish(it) }
        } catch (e: Exception) {
            finish(null)
        }
    }

    private fun lastKnown(): Location? {
        if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val manager = context.getSystemService(LocationManager::class.java)
        return manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    private fun sendSms(name: String, number: String, here: Location?) {
        try {
            val where = here?.let {
                val minutes = (System.currentTimeMillis() - it.time) / 60000
                "My location ($minutes min ago): https://maps.google.com/?q=${it.latitude},${it.longitude}"
            } ?: "My location is not available."
            val sms = context.getSystemService(SmsManager::class.java)
            sms.sendMultipartTextMessage(number, null, sms.divideMessage("EMERGENCY. I need help. $where"), null, null)
            log("Location SMS to $name handed to the phone for sending")
        } catch (e: Exception) {
            log("Could not send SMS: ${e.message}")
        }
    }

    private fun call(name: String, number: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))
                    .putExtra(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            log("Calling $name")
        } catch (e: Exception) {
            log("Could not call: ${e.message}. Dial $number yourself")
        }
    }

    private fun allowed(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
}