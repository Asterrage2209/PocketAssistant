package com.example.pocketassistant

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray

data class RoutineStatus(val name: String, val paused: Boolean = false, val asking: String? = null)

class RoutineManager(
    context: Context,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ChatState>,
    private val execute: (String) -> Unit
) {
    private val prefs = context.getSharedPreferences("routines", Context.MODE_PRIVATE)
    private var recording: String? = null
    private val steps = mutableListOf<String>()
    private var job: Job? = null

    private fun rx(p: String) = Regex("^\\s*(?:please\\s+)?(?:$p)[\\s.!]*$", RegexOption.IGNORE_CASE)
    // Accepts both "routine good night" and "good night routine"
    private val named = "(?:the\\s+|my\\s+|a\\s+|an\\s+)?(?:new\\s+)?(?:routine\\s+(?:called\\s+|named\\s+)?(.+?)|(.+?)\\s+routine)"
    private val create = rx("(?:add|create|make)\\s+$named")
    private val start = rx("(?:start|run)\\s+$named")
    private val delete = rx("(?:delete|remove)\\s+$named")
    private val control = rx("(stop|pause|resume|continue)(?:\\s+.*routine.*)?")
    private val finish = rx("done|save|save routine|finish|that'?s it|routine is over|end routine")
    private val list = rx("(?:show|list)\\s+(?:my\\s+)?routines")

    private fun Regex.name(text: String) = matchEntire(text)?.groupValues?.drop(1)
        ?.firstOrNull { it.isNotBlank() }?.trim()?.lowercase()

    private fun say(text: String, kind: Kind = Kind.ACTION) =
        state.update { it.copy(chat = it.chat + ChatItem(kind, text)) }

    // Returns true if the message was about routines
    fun handle(text: String): Boolean {
        val running = state.value.routine
        val command = control.matchEntire(text)?.groupValues?.get(1)?.lowercase()
        val isMine = recording != null || running != null || command?.let { "routine" in text.lowercase() } == true ||
                listOf(create, start, delete, list).any { it.matches(text) }
        if (!isMine) return false
        say(text, Kind.USER)

        val recordingName = recording
        when {
            recordingName != null -> record(recordingName, text)
            running != null -> when (command) {
                "pause" -> ask("pause")
                "stop" -> ask("stop")
                "resume", "continue" -> setPaused(false)
                else -> say("Routine ${running.name} is running. Pause or stop it first")
            }
            command != null -> say("No routine is running")
            list.matches(text) -> say(
                if (prefs.all.isEmpty()) "No routines yet" else "Routines: ${prefs.all.keys.joinToString()}")
            create.matches(text) -> {
                recording = create.name(text)
                steps.clear()
                say("Recording \"$recording\". Send one command at a time. Say done to save, or cancel")
            }
            start.matches(text) -> run(start.name(text)!!)
            else -> remove(delete.name(text)!!)
        }
        return true
    }

    private fun record(name: String, text: String) {
        when {
            text.trim().equals("cancel", true) -> {
                recording = null
                say("Routine discarded")
            }
            finish.matches(text) -> {
                if (steps.isEmpty()) return say("Add at least one command, or cancel")
                val saved = steps.toList()
                state.update {
                    it.copy(pending = Pending("Save routine \"$name\" with ${saved.size} steps?") {
                        prefs.edit().putString(name, Vault.seal(JSONArray(saved).toString())).apply()
                        recording = null
                        say("Saved. Say start routine $name")
                    })
                }
            }
            listOf(create, start, delete).any { it.matches(text) } || control.matches(text) ||
                    text.contains("emergency", true) || text.trim().equals("sos", true) ->
                say("That can't be a routine step")
            else -> {
                steps.add(text.trim())
                say("Step ${steps.size} added. Add another, or say done")
            }
        }
    }

    private fun run(name: String) {
        val saved = prefs.getString(name, null) ?: return say("No routine called $name")
        val array = JSONArray(Vault.open(saved))
        state.update { it.copy(routine = RoutineStatus(name), pending = null) }
        job = scope.launch {
            for (i in 0 until array.length()) {
                // Wait while paused, while a question is open, or while the model is busy
                state.first { it.ready && it.pending == null && it.routine?.paused == false && it.routine.asking == null }
                say("Routine step ${i + 1} of ${array.length()}")
                execute(array.getString(i))
                state.first { it.ready && it.pending == null }
                delay(1500)
            }
            state.first { it.routine?.asking == null }
            state.update { it.copy(routine = null) }
            say("Routine $name finished")
        }
    }

    // Holds the next step while the user decides
    fun ask(what: String) = state.update { it.copy(routine = it.routine?.copy(asking = what)) }

    fun confirm(yes: Boolean) {
        val current = state.value.routine ?: return
        when {
            !yes -> state.update { it.copy(routine = current.copy(asking = null)) }
            current.asking == "pause" -> setPaused(true)
            else -> {
                stop()
                say("Routine ${current.name} stopped")
            }
        }
    }

    fun setPaused(paused: Boolean) =
        state.update { it.copy(routine = it.routine?.copy(paused = paused, asking = null)) }

    fun stop() {
        job?.cancel()
        state.update { it.copy(routine = null) }
    }

    private fun remove(name: String) {
        if (!prefs.contains(name)) return say("No routine called $name")
        state.update {
            it.copy(pending = Pending("Delete routine \"$name\"?") {
                prefs.edit().remove(name).apply()
                say("Deleted routine $name")
            })
        }
    }
}