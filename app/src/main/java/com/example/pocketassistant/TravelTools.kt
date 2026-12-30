package com.example.pocketassistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class TravelTools(private val context: Context, private val log: (String) -> Unit) : ToolSet {

    private val places = context.getSharedPreferences("places", Context.MODE_PRIVATE)
    private fun key(name: String) = name.trim().lowercase().removePrefix("my ")
        .let { if (it == "work") "office" else it }
    private fun resolve(place: String) = places.getString(key(place), null)?.let(Vault::open) ?: place

    @Tool(description = "Save the address of a named place such as home or office")
    fun savePlace(
        @ToolParam(description = "Name, such as home") name: String,
        @ToolParam(description = "Full address, or current for where the user is now") address: String
    ): Map<String, String> {
        var value = address
        if ("current" in address.lowercase() || address.trim().equals("here", true)) {
            val here = location() ?: return result("Location not available. Allow location and turn on GPS")
            value = "${here.latitude},${here.longitude}"
        }
        places.edit().putString(key(name), Vault.seal(value)).apply()
        return result("Saved ${key(name)}: $value")
    }

    @Tool(description = "Start directions or navigation to a place in Google Maps")
    fun directions(
        @ToolParam(description = "Destination name or address") destination: String,
        @ToolParam(description = "car, bike, walk or transit. Default: car") mode: String = "car"
    ): Map<String, String> {
        // Without a saved address, Maps would just guess what "home" means
        if (key(destination) in listOf("home", "office") && !places.contains(key(destination)))
            return result("No ${key(destination)} address saved. Ask the user for it, or to save the current location while there")
        val to = Uri.encode(resolve(destination))
        val link = when (mode.lowercase()) {
            "transit" -> "https://www.google.com/maps/dir/?api=1&destination=$to&travelmode=transit"
            "walk" -> "google.navigation:q=$to&mode=w"
            "bike" -> "google.navigation:q=$to&mode=l" // two-wheeler
            else -> "google.navigation:q=$to&mode=d"
        }
        return maps(link, "Opening directions to $destination")
    }

    @Tool(description = "Find places near the user, such as petrol pumps or hospitals")
    fun findNearby(@ToolParam(description = "What to look for") query: String) =
        maps("geo:0,0?q=${Uri.encode("$query near me")}", "Searching Maps for $query nearby")

    @Tool(description = "Tell the user where they are now")
    fun whereAmI(): Map<String, String> {
        val here = location() ?: return result("Location not available. Allow location and turn on GPS")
        val address = runCatching {
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocation(here.latitude, here.longitude, 1)
                ?.firstOrNull()?.getAddressLine(0)
        }.getOrNull()
        return result("You are near ${address ?: "${here.latitude}, ${here.longitude}"}")
    }

    @Tool(description = "Suggest when to leave to reach a place by a given time")
    fun whenToLeave(
        @ToolParam(description = "Destination name or address") destination: String,
        @ToolParam(description = "Arrival time as yyyy-MM-dd HH:mm") arriveBy: String,
        @ToolParam(description = "Travel minutes if the user told you. Otherwise 0") travelMinutes: Int = 0
    ): Map<String, String> {
        val arrive = runCatching { LocalDateTime.parse(arriveBy, TIME_FORMAT) }.getOrNull()
            ?: return result("Invalid date or time: $arriveBy")
        var minutes = travelMinutes
        var basis = "your $travelMinutes minute travel time"
        if (minutes <= 0) {
            val here = location() ?: return result("Location not available. Ask how long the trip takes")
            val there = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context).getFromLocationName(resolve(destination), 1)?.firstOrNull()
            }.getOrNull() ?: return result("Could not locate $destination. Ask how long the trip takes")
            val distance = FloatArray(1)
            Location.distanceBetween(here.latitude, here.longitude, there.latitude, there.longitude, distance)
            // Rough guess: roads are about 1.4 times the straight line, at 25 km/h
            val km = distance[0] / 1000 * 1.4
            minutes = (km / 25 * 60).toInt() + 1
            basis = "a rough $minutes minutes for %.0f km, without traffic".format(km)
        }
        val leave = arrive.minusMinutes(minutes + 10L)
        val time = leave.format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.ENGLISH))
        return result("Leave by $time for $destination, based on $basis, plus 10 minutes spare")
    }

    private fun location(): Location? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) return null
        val manager = context.getSystemService(LocationManager::class.java)
        return manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    private fun maps(link: String, done: String): Map<String, String> = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))
            .setPackage("com.google.android.apps.maps")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        result(done)
    } catch (e: Exception) {
        result("Could not open Google Maps: ${e.message}")
    }

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to message)
    }
}