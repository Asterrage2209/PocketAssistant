package com.example.pocketassistant

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore

// "link" is the app's search address; %s is the search text. Empty: open and copy the text
private class App(val label: String, val names: String, val link: String = "")

private val APPS = listOf(
    App("YouTube Music", "youtube music|yt music", "https://music.youtube.com/search?q=%s"),
    App("YouTube", "youtube|yt", "https://www.youtube.com/results?search_query=%s"),
    App("Spotify", "spotify"), App("JioHotstar", "jiohotstar|hotstar|jio hotstar"),
    App("Netflix", "netflix", "https://www.netflix.com/search?q=%s"),
    App("Prime Video", "amazon prime video|prime video|amazon prime"),
    App("Blinkit", "blinkit", "https://blinkit.com/s/?q=%s"),
    App("Zepto", "zepto", "https://www.zeptonow.com/search?query=%s"),
    App("Swiggy", "swiggy instamart|instamart|swiggy", "https://www.swiggy.com/search?query=%s"),
    App("Zomato", "zomato"), App("BigBasket", "bigbasket|big basket", "https://www.bigbasket.com/ps/?q=%s"),
    App("Amazon", "amazon", "https://www.amazon.in/s?k=%s"),
    App("Flipkart", "flipkart", "https://www.flipkart.com/search?q=%s"),
    App("Myntra", "myntra", "https://www.myntra.com/%s"),
    App("Meesho", "meesho", "https://www.meesho.com/search?q=%s"),
    App("AJIO", "ajio", "https://www.ajio.com/search/?text=%s"),
    App("Nykaa", "nykaa", "https://www.nykaa.com/search/result/?q=%s"),
    App("BookMyShow", "bookmyshow|book my show"), App("District", "district"),
    App("IRCTC Rail Connect", "irctc"), App("MakeMyTrip", "makemytrip|make my trip"),
    App("redBus", "redbus|red bus"),
    App("Uber", "uber", "https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff[formatted_address]=%s"),
    App("Ola", "ola"), App("Rapido", "rapido")
)

// Commands for other apps. The user always finishes any order, booking, payment or install
class AppLauncher(private val context: Context, private val log: (String) -> Unit) {

    private fun rx(p: String) = Regex("^\\s*(?:can you\\s+)?(?:please\\s+)?$p[\\s.!?]*$", RegexOption.IGNORE_CASE)

    private val verb = "(?:play|watch|search for|search|find|order|buy|get|show|book|check|look for)(?:\\s+me)?"
    private val onApp = rx("$verb\\s+(.+)\\s+(?:on|in|from|at|using)\\s+([\\w ]+?)(?:\\s+app)?")
    private val appFirst = rx("(?:search|open)\\s+([\\w ]+?)\\s+(?:for|and search(?: for)?)\\s+(.+?)")
    private val ride = rx("book\\s+(?:me\\s+)?(?:an?\\s+)?(uber|ola|rapido)(?:\\s+(?:to|for)\\s+(.+?))?")
    private val install = rx("(?:install|download)\\s+(.+?)(?:\\s+app)?(?:\\s+from\\s+(?:the\\s+)?play\\s*store)?")
    private val tickets = rx(
        "(?:(?:find|search|show|book|get|check|look for)\\s+(?:for\\s+)?(?:me\\s+)?)?(?:the\\s+)?(?:movie\\s+)?" +
                "(?:tickets?\\s+(?:for|of)\\s+(.+?)|(.+?)\\s+(?:movie\\s+)?tickets?)"
    )
    private val play = rx("play\\s+(.+?)")
    private val open = rx("open\\s+(.+?)(?:\\s+app)?")

    fun handle(text: String): Boolean {
        ride.matchEntire(text)?.let { open(known(it.groupValues[1])!!, it.groupValues[2]); return true }
        val ownData = Regex("""\b(e?mails?|messages?|sms|pdfs?|files?|photos?|screenshots?|notifications?|meetings?|reminders?)\b""",
            RegexOption.IGNORE_CASE).containsMatchIn(text)
        onApp.matchEntire(text)?.takeUnless { ownData }?.let {
            val (what, name) = it.destructured
            val app = known(name)
            if (app != null) { open(app, what); return true }
            // An app that is not in the list, but is installed
            val shopping = Regex("""\b(order|buy|play|watch)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val other = if (shopping) find(name) else null
            if (other != null) { copyAndOpen(other, name, what); return true }
        }
        appFirst.matchEntire(text)?.let {
            val app = known(it.groupValues[1])
            if (app != null) { open(app, it.groupValues[2]); return true }
        }
        install.matchEntire(text)?.let {
            val what = it.groupValues[1]
            view("market://search?q=${Uri.encode(what)}&c=apps", "com.android.vending",
                "Play Store opened for $what. Check the app and tap Install")
            return true
        }
        tickets.matchEntire(text)?.let {
            open(known("bookmyshow")!!, it.groupValues[1].ifEmpty { it.groupValues[2] }); return true
        }
        play.matchEntire(text)?.let { open(known("spotify")!!, it.groupValues[1]); return true }
        // Only claim "open ..." if such an app exists
        val name = open.matchEntire(text)?.groupValues?.get(1) ?: return false
        val found = known(name)?.let { find(it.label) } ?: find(name) ?: return false
        launch(found, "Opened $name")
        return true
    }

    private fun known(name: String) = APPS.find { name.trim().lowercase() in it.names.split("|") }

    private fun open(app: App, query: String) {
        // "tickets for Dune" should search for "Dune"
        val what = query.replace(
            Regex("""^(movie )?tickets? (for|of) |( movie)? tickets?$""", RegexOption.IGNORE_CASE), "")
        val installed = find(app.label)
        when {
            app.label == "Spotify" -> start(
                Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .setPackage("com.spotify.music")
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    .putExtra(SearchManager.QUERY, what),
                "Asked Spotify to play $what"
            )
            what.isEmpty() && installed != null -> launch(installed, "Opened ${app.label}")
            app.link.isNotEmpty() -> view(app.link.format(Uri.encode(what)), installed,
                "Opened ${app.label} search for $what. You finish any order or booking")
            installed != null -> copyAndOpen(installed, app.label, what)
            else -> log("${app.label} is not installed")
        }
    }

    private fun copyAndOpen(app: String, label: String, what: String) {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("search", what))
        launch(app, "Opened $label. \"$what\" is copied: paste it into search")
    }

    // Package name of an installed app, found by the name shown under its icon
    private fun find(name: String): String? {
        fun plain(s: String) = s.lowercase().filter(Char::isLetterOrDigit)
        val wanted = plain(name)
        if (wanted.isEmpty()) return null
        val manager = context.packageManager
        val apps = manager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ).map { plain(it.loadLabel(manager).toString()) to it.activityInfo.packageName }
        return (apps.firstOrNull { it.first == wanted }
            ?: apps.firstOrNull { it.first.startsWith(wanted) })?.second
    }

    private fun view(link: String, app: String?, done: String) =
        start(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(app), done)

    private fun launch(app: String, done: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(app)
            ?: return log("Could not open that app")
        start(intent, done)
    }

    private fun start(intent: Intent, done: String) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            log(done)
        } catch (e: Exception) {
            log("Could not open it. Check that the app is installed")
        }
    }
}