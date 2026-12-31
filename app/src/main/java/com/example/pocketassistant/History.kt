package com.example.pocketassistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

data class Entry(val time: Long, val text: String, val undone: Boolean)

// Encrypted log of things the assistant did. The key never leaves the Android Keystore
object History {
    // Only real actions are recorded, never message or notification contents
    private val actions = listOf(
        "Alarm request", "Timer", "Reminder ", "Deleted", "Added to", "Removed from", "Booked", "Moved",
        "Cancelled", "SMS to", "Opened", "Calling", "Flashlight", "Brightness set", "Phone set",
        "Location SMS", "Draft to", "Saved", "Asked ", "Play Store", "Searched the web", "Emergency contact saved"
    )

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("history", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder("history", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun all(c: Context): List<Entry> = runCatching {
        val bytes = Base64.decode(prefs(c).getString("data", null)!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val array = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12)))
        List(array.length()) {
            val o = array.getJSONObject(it)
            Entry(o.getLong("time"), o.getString("text"), o.getBoolean("undone"))
        }
    }.getOrDefault(emptyList())

    private fun save(c: Context, list: List<Entry>) {
        val array = JSONArray()
        list.forEach { array.put(JSONObject().put("time", it.time).put("text", it.text).put("undone", it.undone)) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val bytes = cipher.iv + cipher.doFinal(array.toString().toByteArray())
        prefs(c).edit().putString("data", Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }

    @Synchronized
    fun add(c: Context, text: String) {
        if (actions.none { text.startsWith(it) }) return
        save(c, (listOf(Entry(System.currentTimeMillis(), text.take(200), false)) + all(c)).take(100))
    }

    fun clear(c: Context) = prefs(c).edit().clear().apply()

    // Returns how to reverse an action, or null if it cannot be reversed safely
    fun undoFor(c: Context, entry: Entry): (() -> Unit)? {
        if (entry.undone) return null
        Regex("""^Reminder (\d+): """).find(entry.text)?.let { m ->
            val r = Reminders.all(c).find { it.id == m.groupValues[1].toInt() && it.text in entry.text }
                ?: return null
            return { Reminders.remove(c, r.id); mark(c, entry) }
        }
        Regex("""^Added to (.+?): (.+)$""").find(entry.text)?.let { m ->
            val (name, added) = m.destructured
            return {
                val lists = c.getSharedPreferences("lists", Context.MODE_PRIVATE)
                val array = JSONArray(Vault.open(lists.getString(name, "[]")!!))
                val left = List(array.length()) { array.getString(it) } - added.split("; ").toSet()
                if (left.isEmpty()) lists.edit().remove(name).apply()
                else lists.edit().putString(name, Vault.seal(JSONArray(left).toString())).apply()
                mark(c, entry)
            }
        }
        return null
    }

    @Synchronized
    private fun mark(c: Context, entry: Entry) =
        save(c, all(c).map { if (it == entry) it.copy(undone = true) else it })
}