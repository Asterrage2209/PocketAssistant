package com.example.pocketassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// The last 25 chat items, encrypted
object ChatStore {
    private fun prefs(c: Context) = c.getSharedPreferences("chat", Context.MODE_PRIVATE)

    fun load(c: Context): List<ChatItem> = runCatching {
        val array = JSONArray(Vault.open(prefs(c).getString("items", "[]")!!))
        List(array.length()) {
            val o = array.getJSONObject(it)
            ChatItem(Kind.valueOf(o.getString("kind")), o.getString("text"))
        }
    }.getOrDefault(emptyList())

    fun save(c: Context, chat: List<ChatItem>) {
        val array = JSONArray()
        chat.filter { it.kind != Kind.FILE }.takeLast(25)
            .forEach { array.put(JSONObject().put("kind", it.kind.name).put("text", it.text)) }
        prefs(c).edit().putString("items", Vault.seal(array.toString())).apply()
    }
}