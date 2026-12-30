package com.example.pocketassistant

import android.content.Context
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import org.json.JSONArray

class NotesTools(
    private val context: Context,
    private val log: (String) -> Unit,
    private val confirm: (String, () -> Unit) -> Unit
) : ToolSet {

    private val prefs = context.getSharedPreferences("lists", Context.MODE_PRIVATE)

    @Tool(description = "Save an idea or a piece of information as a note")
    fun saveNote(@ToolParam(description = "The note text") text: String) = add("notes", listOf(text))

    @Tool(description = "Add items to a shopping, to-do or other list")
    fun addToList(
        @ToolParam(description = "List name, such as shopping or to-do") list: String,
        @ToolParam(description = "Each item separately") items: List<String>
    ) = add(list, items)

    @Tool(description = "Read a list. Use the list name notes to read saved notes")
    fun readList(@ToolParam(description = "List name") list: String): Map<String, String> {
        val name = clean(list)
        val items = load(name)
        return result(if (items.isEmpty()) "The $name list is empty" else "$name: ${items.joinToString("; ")}")
    }

    @Tool(description = "Show the names of all saved lists")
    fun listNames(): Map<String, String> =
        result(if (prefs.all.isEmpty()) "No lists yet" else "Lists: ${prefs.all.keys.sorted().joinToString()}")

    @Tool(description = "Remove items or notes from a list, or delete the whole list")
    fun removeFromList(
        @ToolParam(description = "List name, or notes") list: String,
        @ToolParam(description = "Items to remove. Empty to delete the whole list") items: List<String>
    ): Map<String, String> {
        val name = clean(list)
        val current = load(name)
        if (current.isEmpty()) return result("The $name list is empty")

        // Exact match first, then part of the text
        val matches = if (items.isEmpty()) current else items.flatMap { wanted ->
            current.filter { it.equals(wanted, true) }
                .ifEmpty { current.filter { it.contains(wanted, true) } }
        }.distinct()
        if (matches.isEmpty()) return result("Not found in the $name list")

        confirm("Remove from $name: ${matches.joinToString("; ")}?") {
            save(name, load(name) - matches.toSet())
            log("Removed from $name: ${matches.joinToString("; ")}")
        }
        return result("Waiting for the user to tap Confirm. Nothing removed yet.")
    }

    private fun add(list: String, items: List<String>): Map<String, String> {
        val name = clean(list)
        val current = load(name)
        val new = items.map { it.trim() }.filter { it.isNotEmpty() }
            .distinct().filter { item -> current.none { it.equals(item, true) } }
        if (new.isEmpty()) return result("Nothing new to add to $name")
        save(name, current + new)
        return result("Added to $name: ${new.joinToString("; ")}")
    }

    // "Shopping list" and "shopping" mean the same list
    private fun clean(list: String) = list.trim().lowercase().removeSuffix(" list").ifEmpty { "to-do" }

    private fun load(name: String): List<String> {
        val array = JSONArray(Vault.open(prefs.getString(name, "[]")!!))
        return List(array.length()) { array.getString(it) }
    }

    private fun save(name: String, items: List<String>) {
        if (items.isEmpty()) prefs.edit().remove(name).apply()
        else prefs.edit().putString(name, Vault.seal(JSONArray(items).toString())).apply()
    }

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to message)
    }
}