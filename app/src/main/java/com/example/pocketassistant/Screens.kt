package com.example.pocketassistant

import android.Manifest.permission as P
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.app.NotificationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActionCard(text: String) {
    val (icon, title) = when {
        text.startsWith("Alarm") || text.startsWith("Timer") -> "⏰" to "Clock"
        text.startsWith("Reminder") -> "🔔" to "Reminder"
        text.startsWith("Calling") || text.startsWith("Missed") -> "📞" to "Phone"
        text.startsWith("SMS") || text.startsWith("Draft") -> "✉️" to "Message"
        text.startsWith("Booked") || text.startsWith("Moved") -> "📅" to "Calendar"
        text.startsWith("Added") || text.startsWith("Removed") -> "📝" to "Lists"
        text.startsWith("Spent") -> "₹" to "Expenses"
        text.startsWith("Emergency") || text.startsWith("Location SMS") -> "🆘" to "Emergency"
        text.startsWith("Routine") || text.startsWith("Step") -> "🔁" to "Routine"
        else -> "⚙️" to "Assistant"
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp)) {
            // The app's own icon replaces the general gear symbol
            if (icon == "⚙️") Image(painterResource(R.drawable.app_logo), null, Modifier.size(28.dp))
            else Text(icon, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(text)
            }
        }
    }
}

private class Access(val title: String, val why: String, val permissions: List<String> = emptyList(), val settings: String = "")

private val ACCESS = listOf(
    Access("Contacts and calls", "Find people, call them, show missed calls", listOf(P.READ_CONTACTS, P.CALL_PHONE, P.READ_CALL_LOG)),
    Access("SMS", "Send messages you confirm and total bank spending", listOf(P.SEND_SMS, P.READ_SMS)),
    Access("Calendar", "Create and check meetings", listOf(P.READ_CALENDAR, P.WRITE_CALENDAR)),
    Access("Notifications", "Show your reminders", listOf(P.POST_NOTIFICATIONS)),
    Access("Location", "Directions, where you are, emergency SMS", listOf(P.ACCESS_COARSE_LOCATION, P.ACCESS_FINE_LOCATION)),
    Access("Microphone", "Voice commands", listOf(P.RECORD_AUDIO)),
    Access("Notification access", "Summarize messages, emails and alerts", settings = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    Access("Change settings", "Set screen brightness", settings = Settings.ACTION_MANAGE_WRITE_SETTINGS),
    Access("Do Not Disturb access", "Silence the phone", settings = Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
    Access("Floating bubble", "Give commands while using other apps", settings = Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
    Access("All files", "Find your documents and photos", settings = Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
)

@Composable
fun PermissionsScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose {} }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val own = Uri.parse("package:${context.packageName}")

    fun granted(a: Access): Boolean = when (a.settings) {
        "" -> a.permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS -> Settings.Secure.getString(
            context.contentResolver, "enabled_notification_listeners")?.contains(context.packageName) == true
        Settings.ACTION_MANAGE_WRITE_SETTINGS -> Settings.System.canWrite(context)
        Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS ->
            context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION -> Settings.canDrawOverlays(context)
        else -> Environment.isExternalStorageManager()
    }

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Text("What the assistant can access", style = MaterialTheme.typography.titleLarge)
        Text("Allow only what you want to use.")
        LazyColumn(Modifier.weight(1f)) {
            items(ACCESS) { a ->
                val on = remember(refresh) { granted(a) }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.title, style = MaterialTheme.typography.titleMedium)
                        Text(a.why, style = MaterialTheme.typography.bodySmall)
                    }
                    if (on) Text("✓ Allowed") else OutlinedButton(onClick = {
                        if (a.settings.isEmpty()) launcher.launch(a.permissions.toTypedArray())
                        else {
                            val needsPackage = a.settings == Settings.ACTION_MANAGE_WRITE_SETTINGS ||
                                    a.settings == Settings.ACTION_MANAGE_OVERLAY_PERMISSION ||
                                    a.settings == Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
                            context.startActivity(if (needsPackage) Intent(a.settings, own) else Intent(a.settings))
                        }
                    }) { Text("Allow") }
                }
            }
        }
        TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, own)) }) {
            Text("No prompt? Open app settings")
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
    }
}

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(History.all(context)) }
    var asking by remember { mutableStateOf(false) }
    val format = remember { SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH) }

    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            Text("Activity history", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { asking = true }) { Text("Clear") }
        }
        if (entries.isEmpty()) Text("Nothing yet")
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(format.format(Date(entry.time)), style = MaterialTheme.typography.labelSmall)
                        Text(entry.text)
                        if (entry.undone) Text("Undone", color = MaterialTheme.colorScheme.error)
                        History.undoFor(context, entry)?.let { undo ->
                            TextButton(onClick = { undo(); entries = History.all(context) }) { Text("Undo") }
                        }
                    }
                }
            }
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Delete all history?") },
        confirmButton = {
            TextButton(onClick = { History.clear(context); entries = emptyList(); asking = false }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } }
    )
}