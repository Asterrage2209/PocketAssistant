package com.example.pocketassistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony.Sms
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.time.LocalDate
import java.time.ZoneId

class ExpenseTools(private val context: Context, private val log: (String) -> Unit) : ToolSet {

    // Parts of the sender ID each bank uses, such as VM-HDFCBK
    private val banks = mapOf(
        "SBI" to listOf("SBIINB", "SBIUPI", "SBIPSG", "ATMSBI", "SBICRD", "CBSSBI"),
        "HDFC" to listOf("HDFCBK"), "ICICI" to listOf("ICICIB", "ICICIT"),
        "Axis" to listOf("AXISBK"), "Kotak" to listOf("KOTAKB"),
        "PNB" to listOf("PNBSMS"), "Bank of Baroda" to listOf("BOBTXN", "BOBSMS"),
        "Canara" to listOf("CANBNK"), "Union" to listOf("UNIONB"),
        "IDFC First" to listOf("IDFCFB"), "IndusInd" to listOf("INDUSB"), "Yes Bank" to listOf("YESBNK")
    )

    private val spent = Regex("""\b(debited|spent|withdrawn|paid|sent|purchase)\b""", RegexOption.IGNORE_CASE)
    private val notSpent = Regex("""\b(otp|will be|failed|declined|reversed|refund|requested)\b""", RegexOption.IGNORE_CASE)
    private val amounts = listOf(
        Regex("""debited (?:by|for|with)\s*(?:rs\.?|inr|₹)?\s*([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""(?:rs\.?|inr|₹)\s*([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    )

    @Tool(description = "Total the money spent, using bank SMS alerts")
    fun totalSpending(
        @ToolParam(description = "today, week, month or lastmonth") period: String = "week"
    ): Map<String, String> {
        if (context.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED)
            return result("SMS permission is not allowed")

        val today = LocalDate.now()
        val (from, to) = when (period.lowercase().replace(" ", "")) {
            "today" -> today to today.plusDays(1)
            "month" -> today.withDayOfMonth(1) to today.plusDays(1)
            "lastmonth" -> today.withDayOfMonth(1).minusMonths(1) to today.withDayOfMonth(1)
            else -> today.minusDays(today.dayOfWeek.value - 1L) to today.plusDays(1) // since Monday
        }
        fun millis(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val totals = mutableMapOf<String, Double>()
        var count = 0
        context.contentResolver.query(
            Sms.Inbox.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.BODY),
            "${Sms.DATE} >= ? AND ${Sms.DATE} < ?", arrayOf("${millis(from)}", "${millis(to)}"), null
        )?.use {
            while (it.moveToNext()) {
                val sender = it.getString(0)?.uppercase() ?: continue
                // Personal numbers are ignored, so a friend's text is never counted
                val bank = banks.entries.find { b -> b.value.any { id -> id in sender } }?.key ?: continue
                val body = it.getString(1) ?: continue
                if (!spent.containsMatchIn(body) || notSpent.containsMatchIn(body)) continue
                val amount = amounts.firstNotNullOfOrNull { r -> r.find(body) }
                    ?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: continue
                totals[bank] = (totals[bank] ?: 0.0) + amount
                count++
            }
        }
        if (count == 0) return result("No bank spending alerts found from $from")
        val split = totals.entries.joinToString("\n") { "${it.key}: ₹%,.2f".format(it.value) }
        return result("Spent ₹%,.2f in $count transactions since $from\n$split".format(totals.values.sum()))
    }

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to "Already shown to the user: $message")
    }
}