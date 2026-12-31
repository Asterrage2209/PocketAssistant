package com.example.pocketassistant

import android.content.Context
import android.content.Intent
import android.net.Uri

// Rules for what belongs on the web. Runs after the named-app rules
class WebRouter(private val context: Context, private val log: (String) -> Unit) {

    private fun words(p: String) = Regex("\\b($p)\\b", RegexOption.IGNORE_CASE)

    // Commands about the phone's own data or actions are never web searches
    private val phoneTask = words(
        "remind|reminder|note|list|add|send|text|message|e?mail|alarm|meeting|routine|call|sms|" +
                "pdf|file|photo|screenshot|notification|translate|rewrite|spend|spent"
    )
    // Needs live information, which the offline model does not have
    private val live = words("weather|temperature|forecast|will it rain|news|headlines|score|stock price|share price|price of|exchange rate")
    private val asked = Regex("""^\s*(?:please\s+)?(?:search(?: the web| online| google)?(?: for)?|google|look up)\s+(.+?)[\s.?!]*$""",
        RegexOption.IGNORE_CASE)

    fun handle(text: String): Boolean {
        if (phoneTask.containsMatchIn(text)) return false
        val query = asked.find(text)?.groupValues?.get(1)
            ?: text.trim().takeIf { live.containsMatchIn(it) } ?: return false
        val link = "https://www.google.com/search?q=${Uri.encode(query)}"
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            log("Searched the web for $query")
        } catch (e: Exception) {
            log("Could not open a browser")
        }
        return true
    }
}