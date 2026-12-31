package com.example.pocketassistant

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import kotlin.math.abs

// A small button over other apps that opens a command box.
// The view is always removed in hide(), so holding it here is safe
@SuppressLint("StaticFieldLeak", "ClickableViewAccessibility", "SetTextI18n")
object FloatingBubble {
    private var view: View? = null
    private var scope: CoroutineScope? = null

    private var model: ChatViewModel? = null

    // Takes the bubble off the screen until the user asks for it again
    private fun remove(c: Context) {
        c.getSharedPreferences("ui", 0).edit().putBoolean("bubbleOff", true).apply()
        hide()
        Toast.makeText(c, "Bubble removed. Bring it back from the notification", Toast.LENGTH_SHORT).show()
    }

    fun restore(c: Context) {
        c.getSharedPreferences("ui", 0).edit().putBoolean("bubbleOff", false).apply()
        model?.let { show(c, it) }
    }

    fun show(context: Context, vm: ChatViewModel) {
        model = vm
        if (context.getSharedPreferences("ui", 0).getBoolean("bubbleOff", false)) return
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, "Allow Floating bubble in Permissions", Toast.LENGTH_LONG).show()
            return
        }
        collapsed(context.applicationContext, vm)
    }

    fun hide() {
        scope?.cancel()
        scope = null
        view?.let { runCatching { it.context.getSystemService(WindowManager::class.java).removeView(it) } }
        view = null
    }

    private fun params(width: Int, flags: Int) = WindowManager.LayoutParams(
        width, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; y = 250 }

    private fun rounded(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = 60f }

    private fun collapsed(c: Context, vm: ChatViewModel) {
        hide()
        val manager = c.getSystemService(WindowManager::class.java)
        val size = (60 * c.resources.displayMetrics.density).toInt()
        val button = ImageView(c).apply {
            setImageResource(R.drawable.app_logo)
            contentDescription = "Open Pocket Assistant"
            setOnClickListener { expanded(c, vm) }
        }
        val place = params(size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply { height = size }
        // Start where the user last left it, on the right edge the first time
        val saved = c.getSharedPreferences("ui", 0)
        val screen = c.resources.displayMetrics
        place.x = saved.getInt("bubbleX", screen.widthPixels - size)
        place.y = saved.getInt("bubbleY", 250)
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        // Drag anywhere to move, tap to open
        button.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = place.x; startY = place.y
                    touchX = e.rawX; touchY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    place.x = (startX + (e.rawX - touchX).toInt()).coerceIn(0, screen.widthPixels - size)
                    place.y = (startY + (e.rawY - touchY).toInt()).coerceIn(0, screen.heightPixels - size)
                    manager.updateViewLayout(v, place)
                }
                MotionEvent.ACTION_UP ->
                    if (abs(e.rawX - touchX) < 15 && abs(e.rawY - touchY) < 15) v.performClick()
                    // Dropping it near the bottom edge removes it
                    else if (place.y > screen.heightPixels * 0.82) remove(c)
                    else saved.edit().putInt("bubbleX", place.x).putInt("bubbleY", place.y).apply()
            }
            true
        }
        manager.addView(button, place)
        view = button
    }

    private fun expanded(c: Context, vm: ChatViewModel) {
        hide()
        val output = TextView(c).apply { setTextColor(Color.BLACK); maxLines = 6 }
        val input = EditText(c).apply {
            hint = "Type a command"; setTextColor(Color.BLACK); setHintTextColor(Color.GRAY)
        }
        fun button(label: String, action: () -> Unit) = Button(c).apply {
            text = label
            setOnClickListener { action() }
        }
        fun row(vararg views: View) = LinearLayout(c).apply { views.forEach { addView(it) } }
        val confirm = row(button("Confirm") { vm.answer(true) }, button("Cancel") { vm.answer(false) })
        val panel = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 24)
            background = rounded(Color.WHITE)
            addView(output)
            addView(confirm)
            addView(input)
            addView(row(
                button("Send") { vm.send(input.text.toString()); input.text.clear() },
                button("Open app") {
                    c.startActivity(Intent(c, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                },
                button("Close") { collapsed(c, vm) },
                button("Remove") { remove(c) }
            ))
        }
        c.getSystemService(WindowManager::class.java).addView(
            panel, params((c.resources.displayMetrics.widthPixels * 0.9).toInt(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            ).apply { x = (c.resources.displayMetrics.widthPixels * 0.05).toInt() }
        )
        view = panel
        scope = MainScope().apply {
            launch {
                vm.state.collect {
                    output.text = it.pending?.question ?: it.chat.lastOrNull()?.text ?: it.status
                    confirm.visibility = if (it.pending != null) View.VISIBLE else View.GONE
                }
            }
        }
    }
}