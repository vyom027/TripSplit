package com.ljku.tripsplit.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.ljku.tripsplit.data.TripBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Turns a trip into a file people can share: a spreadsheet (CSV), a printable report (PDF) or a
 * summary card (PNG). Files are written to cacheDir/exports (see res/xml/file_paths.xml) and
 * shared through the app's FileProvider. Every amount is a whole number of rupees.
 */
object TripExporter {
    const val MIME_CSV = "text/csv"
    const val MIME_PDF = "application/pdf"
    const val MIME_PNG = "image/png"

    private const val EXPORT_DIR = "exports"
    private const val MAX_AGE_MS = 60L * 60 * 1000

    suspend fun exportCsv(context: Context, bundle: TripBundle): Uri = withContext(Dispatchers.IO) {
        val file = newFile(context, bundle, "expenses", "csv")
        val csv = CsvExport.build(ExportModel(bundle))
        file.outputStream().use { out ->
            // UTF-8 byte order mark so spreadsheet apps show ₹ and non-Latin names correctly.
            out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            out.write(csv.toByteArray(Charsets.UTF_8))
        }
        uriFor(context, file)
    }

    suspend fun exportPdf(context: Context, bundle: TripBundle): Uri = withContext(Dispatchers.IO) {
        val file = newFile(context, bundle, "summary", "pdf")
        file.outputStream().use { out -> PdfExport(ExportModel(bundle)).writeTo(out) }
        uriFor(context, file)
    }

    suspend fun exportImage(context: Context, bundle: TripBundle, darkTheme: Boolean): Uri = withContext(Dispatchers.IO) {
        val file = newFile(context, bundle, "card", "png")
        val bitmap = ImageExport.render(ExportModel(bundle), darkTheme)
        try {
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } finally {
            bitmap.recycle()
        }
        uriFor(context, file)
    }

    /** Opens the system share sheet for [uri] with read access granted to the chosen app. */
    fun share(context: Context, uri: Uri, mimeType: String, title: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }

    private fun newFile(context: Context, bundle: TripBundle, suffix: String, extension: String): File {
        val dir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        // Old exports are only needed while a share is in progress; tidy them up.
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        return File(dir, "${slug(bundle.trip.name)}-$suffix.$extension")
    }

    private fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    /** "Goa trip 2025!" → "goa-trip-2025". Keeps letters from any script. */
    private fun slug(name: String): String =
        name.trim()
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
            .trim('-')
            .take(40)
            .ifBlank { "trip" }
}
