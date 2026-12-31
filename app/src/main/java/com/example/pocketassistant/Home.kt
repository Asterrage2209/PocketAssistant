package com.example.pocketassistant

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

// A command ending in a space is only typed into the box for the user to finish
private val TILES = listOf(
    "💬 Ask anything" to "", "📞 Call" to "Call ", "📋 Daily briefing" to "What does my day look like?",
    "🔔 Reminders" to "What reminders do I have?", "📅 Meetings" to "What meetings do I have today?",
    "✉️ Messages" to "Summarize my recent messages", "₹ Spending" to "How much did I spend this week?",
    "📝 Notes" to "Show my notes", "🔁 Routines" to "Show my routines", "🔦 Flashlight" to "Turn on the flashlight"
)
private val PAGES = listOf("🧠 AI model" to "model", "🕘 History" to "history",
    "🔐 Permissions" to "access", "🗄️ Your data" to "data")

@Composable
fun HomeScreen(vm: ChatViewModel, onPage: (String) -> Unit, onCommand: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    var sos by remember { mutableStateOf(false) }

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Same height as one line of the title
            Image(painterResource(R.drawable.app_logo), null, Modifier.size(36.dp))
            Spacer(Modifier.width(10.dp))
            Text("Pocket Assistant", style = MaterialTheme.typography.headlineMedium)
        }
        Text(state.status, style = MaterialTheme.typography.labelMedium)
        Button(
            onClick = { sos = true },
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("🆘 SOS", style = MaterialTheme.typography.titleLarge) }

        LazyVerticalGrid(
            GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // First row: Ask anything and AI model
            item { Tile(TILES[0].first) { onCommand(TILES[0].second) } }
            item { Tile(PAGES[0].first) { onPage(PAGES[0].second) } }
            items(TILES.drop(1)) { (label, command) -> Tile(label) { onCommand(command) } }
            items(PAGES.drop(1)) { (label, page) -> Tile(label) { onPage(page) } }
        }
    }
    // One tap on a home screen is easy to make by accident
    if (sos) AlertDialog(
        onDismissRequest = { sos = false },
        title = { Text("Send emergency alert?") },
        text = { Text("Sends your location and calls your emergency contact.") },
        confirmButton = { Button(onClick = { sos = false; onCommand("emergency") }) { Text("Send") } },
        dismissButton = { TextButton(onClick = { sos = false }) { Text("Cancel") } }
    )
}

@Composable
private fun Tile(label: String, onClick: () -> Unit) =
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth().height(72.dp)) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text(label) }
    }

@Composable
fun ModelScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importModel(uri)
    }
    Column(Modifier.safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text("← Back") }
        Text("AI model", style = MaterialTheme.typography.titleLarge)
        Text("1. Download gemma-4-E2B-it.litertlm (about 2.6 GB) from the official page. Use Wi-Fi.")
        Text("2. Import that file. Keep about 6 GB free, and stay on this screen.")
        Button(onClick = {
            val page = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/tree/main"
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)))
        }, modifier = Modifier.fillMaxWidth()) { Text("Download from Hugging Face") }
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("Import downloaded model")
        }
        Text(state.setup.ifEmpty { state.status })
    }
}

@Composable
fun DataScreen(vm: ChatViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val folder = File(context.applicationInfo.dataDir, "shared_prefs")
    var version by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val names = mapOf("chat" to "Recent chat", "lists" to "Notes and lists", "reminders" to "Reminders",
        "routines" to "Routines", "places" to "Saved places", "emergency" to "Emergency contact",
        "history" to "Activity history")

    Column(Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
        TextButton(onClick = onBack) { Text("← Back") }
        Text("Your data", style = MaterialTheme.typography.titleLarge)
        Text("Stored in this app's private folder. Other apps and file managers cannot open it.")
        Text(folder.path, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
        key(version) {
            names.forEach { (file, label) ->
                val size = File(folder, "$file.xml").length()
                Text("$label: $file.xml, " + if (size == 0L) "empty" else "$size bytes, values encrypted",
                    Modifier.padding(vertical = 4.dp))
            }
        }
        Button(onClick = { asking = true }, Modifier.padding(top = 16.dp)) { Text("Delete all saved data") }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Delete all saved data?") },
        text = { Text("Removes chat, notes, reminders, routines, places, contact and history.") },
        confirmButton = {
            TextButton(onClick = {
                Reminders.all(context).forEach { Reminders.remove(context, it.id) }
                names.keys.forEach {
                    context.getSharedPreferences(it, 0).edit().clear().commit()
                }
                vm.clearChat()
                version++
                asking = false
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } }
    )
}