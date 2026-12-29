package com.example.pocketassistant

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Keeps recent chat messages in memory only; nothing is written to storage
class MessageListener : NotificationListenerService() {

    override fun onListenerConnected() {
        activeNotifications?.forEach { onNotificationPosted(it) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        remember(sbn)
        if (sbn.packageName !in APPS) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras
        var from = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: return
        if (sbn.packageName == "com.google.android.gm") from = "Email from $from"
        synchronized(messages) {
            if (from to text !in messages) messages.add(from to text)
            if (messages.size > 50) messages.removeAt(0)
        }
    }

    // Every app's alerts, for "what did I miss". Kept in memory only
    private fun remember(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        var text = "$title: ${n.extras.getCharSequence(Notification.EXTRA_TEXT) ?: ""}"
        // Hide one-time passwords
        if (Regex("""\b(otp|code|password)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text))
            text = text.replace(Regex("""\b\d{4,8}\b"""), "••••")
        val app = runCatching {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(sbn.packageName, 0)
            ).toString()
        }.getOrDefault(sbn.packageName.substringAfterLast('.'))
        synchronized(alerts) {
            // An updated notification replaces its older version
            alerts.removeAll { it.key == sbn.key }
            alerts.add(Alert(sbn.key, app, text, n.category, sbn.postTime))
            if (alerts.size > 100) alerts.removeAt(0)
        }
    }

    companion object {
        private val alerts = mutableListOf<Alert>()
        fun alerts() = synchronized(alerts) { alerts.toList() }

        private val APPS = setOf(
            "com.google.android.gm", "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger",
            "com.google.android.apps.messaging", "com.samsung.android.messaging"
        )
        private val messages = mutableListOf<Pair<String, String>>()
        fun recent() = synchronized(messages) { messages.toList() }
    }
}