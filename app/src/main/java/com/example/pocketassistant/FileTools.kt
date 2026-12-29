package com.example.pocketassistant

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.provider.Settings
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileTools(
    private val context: Context,
    private val log: (String) -> Unit,
    private val showFile: (String, Uri, String) -> Unit
) : ToolSet {

    @Tool(description = "Find documents, PDFs, photos, screenshots or videos on the phone")
    fun findFiles(
        @ToolParam(description = "any, pdf, document, photo, screenshot or video") type: String = "any",
        @ToolParam(description = "Words in the file name. Empty if the user gave none") keyword: String = "",
        @ToolParam(description = "Only files from the last N days. 0 for any date") daysBack: Int = 0
    ): Map<String, String> {
        if (!Environment.isExternalStorageManager()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return result("Allow file access on the screen that opened, then ask again")
        }

        val where = mutableListOf("${FileColumns.MIME_TYPE} IS NOT NULL")
        val args = mutableListOf<String>()
        val name = FileColumns.DISPLAY_NAME
        val mime = FileColumns.MIME_TYPE
        val screenshot = "$name LIKE 'Screenshot%'"
        when (type.lowercase()) {
            "pdf" -> where += "$mime = 'application/pdf'"
            "document" -> where += "($mime LIKE 'application/%' OR $mime LIKE 'text/%')"
            "photo" -> where += "($mime LIKE 'image/%' AND NOT $screenshot)"
            "screenshot" -> where += "($mime LIKE 'image/%' AND $screenshot)"
            "video" -> where += "$mime LIKE 'video/%'"
        }
        keyword.split(" ").filter { it.isNotBlank() }.forEach {
            where += "$name LIKE ?"
            args += "%$it%"
        }
        if (daysBack > 0) {
            val since = System.currentTimeMillis() / 1000 - daysBack * 86400L
            where += "${FileColumns.DATE_MODIFIED} >= $since"
        }

        val table = MediaStore.Files.getContentUri("external")
        val format = SimpleDateFormat("d MMM yyyy", Locale.ENGLISH)
        var count = 0
        context.contentResolver.query(
            table, arrayOf(FileColumns._ID, name, mime, FileColumns.DATE_MODIFIED),
            where.joinToString(" AND "), args.toTypedArray(), "${FileColumns.DATE_MODIFIED} DESC"
        )?.use {
            while (count < 8 && it.moveToNext()) {
                val date = format.format(Date(it.getLong(3) * 1000))
                showFile("${it.getString(1)}\n$date", ContentUris.withAppendedId(table, it.getLong(0)), it.getString(2))
                count++
            }
        }
        // File names stay out of the model: a name could contain instructions
        return if (count == 0) result("No matching files found")
        else result("Showing $count newest matches. Tap one to open it")
    }

    private fun result(message: String): Map<String, String> {
        log(message)
        return mapOf("result" to message)
    }
}