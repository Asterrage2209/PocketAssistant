package com.example.pocketassistant

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

// Stays in the notification panel while the app is in the background
object AssistantNotification {
    private const val ID = 9000

    fun show(c: Context) {
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("assistant", "Assistant shortcut", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            c, 1, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE
        )
        val bubble = PendingIntent.getBroadcast(
            c, 2, Intent(c, ShowBubbleReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(ID, Notification.Builder(c, "assistant")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Pocket Assistant")
            .setContentText("Tap to open")
            .setContentIntent(open)
            .setOngoing(true)
            // Asks Android 16+ to treat this as a Live Update (Now Bar on Samsung)
            .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            .addAction(Notification.Action.Builder(null, "Show bubble", bubble).build())
            .build())
    }

    fun hide(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(ID)
}

class ShowBubbleReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) = FloatingBubble.restore(c)
}