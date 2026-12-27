package ir.ckar.diabetesapp.platform

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Native report/backup export: PDF (PdfDocument), CSV, share sheet and
 * Storage Access Framework. Content rows come from the data layer;
 * nothing is generated from hard-coded medical data here.
 */
object ReportExporter {

    private fun exportDir(context: Context): File =
        File(context.cacheDir, "reports").apply {
            mkdirs()
            // Old reports carry medical data: keep only the newest.
            listFiles()?.sortedByDescending { it.lastModified() }
                ?.drop(1)?.forEach { runCatching { it.delete() } }
        }
    /** Safe file name: no path separators/traversal from any caller. */
    private fun safeName(fileName: String): String =
        fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.').ifEmpty { "report" }

    fun writeCsv(context: Context, fileName: String, rows: List<List<String>>): File {
        val file = File(exportDir(context), safeName(fileName))
        file.writeText(
            buildString {
                append('\uFEFF') // UTF-8 BOM so spreadsheet apps read Persian correctly
                rows.forEach { row ->
                    append(row.joinToString(",") { raw ->
                        // CSV formula injection: neutralize leading =+-@
                        val cell = if (raw.isNotEmpty() &&
                            raw[0] in "=+-@\t\r") "'$raw" else raw
                        val escaped = cell.replace("\"", "\"\"")
                        if (cell.any { it == ',' || it == '"' || it == '\n' }) "\"$escaped\"" else escaped
                    })
                    append('\n')
                }
            },
            Charsets.UTF_8,
        )
        return file
    }

    /**
     * Simple A4 PDF: title + right-aligned Persian lines, paginated.
     * Android text shaping handles RTL; lines are drawn from the right
     * margin. Long lines are wrapped by character count as a fallback.
     */
    fun writePdf(context: Context, fileName: String, titleFa: String, linesFa: List<String>): File {
        val document = PdfDocument()
        val pageWidth = 595; val pageHeight = 842; val margin = 48f
        val titlePaint = Paint().apply { textSize = 20f; isFakeBoldText = true }
        val bodyPaint = Paint().apply { textSize = 13f }
        val lineHeight = 22f
        // Word-aware wrap by measured width, never mid-word chunks.
        val maxWidth = pageWidth - margin * 2
        fun wrap(line: String): List<String> {
            if (bodyPaint.measureText(line) <= maxWidth) return listOf(line)
            val out = mutableListOf<String>(); var cur = ""
            for (word in line.split(" ")) {
                val next = if (cur.isEmpty()) word else "$cur $word"
                if (bodyPaint.measureText(next) <= maxWidth) cur = next
                else { if (cur.isNotEmpty()) out += cur; cur = word }
            }
            if (cur.isNotEmpty()) out += cur
            return out
        }
        val wrapped = linesFa.flatMap { wrap(it) }

        var pageNumber = 1
        var index = 0
        while (index < wrapped.size || pageNumber == 1) {
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            )
            val canvas = page.canvas
            var y = margin + 10f
            if (pageNumber == 1) {
                canvas.drawText(titleFa, pageWidth - margin - titlePaint.measureText(titleFa), y, titlePaint)
                y += lineHeight * 1.6f
            }
            while (index < wrapped.size && y < pageHeight - margin) {
                val line = wrapped[index]
                canvas.drawText(line, pageWidth - margin - bodyPaint.measureText(line), y, bodyPaint)
                y += lineHeight
                index++
            }
            document.finishPage(page)
            pageNumber++
            if (index >= wrapped.size) break
        }

        val file = File(exportDir(context), safeName(fileName))
        FileOutputStream(file).use { document.writeTo(it) }
        document.close()
        return file
    }

    fun writeTextFile(context: Context, fileName: String, content: String): File {
        val file = File(exportDir(context), safeName(fileName))
        file.writeText(content, Charsets.UTF_8)
        return file
    }
    fun shareIntent(context: Context, file: File, mimeType: String, chooserTitleFa: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, chooserTitleFa)
    }

    /** SAF: let the user pick where the report/backup is saved. */
    fun createDocumentIntent(mimeType: String, fileName: String): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, fileName)
        }

    /** SAF: let the user pick a backup file to restore. */
    fun openDocumentIntent(mimeTypes: Array<String>): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        }

    fun copyToUri(context: Context, source: File, target: Uri): Boolean = runCatching {
        context.contentResolver.openOutputStream(target)?.use { out ->
            source.inputStream().use { it.copyTo(out) }
        } ?: return false
        true
    }.getOrDefault(false)

    fun readFromUri(context: Context, source: Uri): ByteArray? = runCatching {
        context.contentResolver.openInputStream(source)?.use { s ->
            val buf = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream(); var total = 0
            while (true) {
                val n = s.read(buf); if (n < 0) break
                total += n
                if (total > 10_000_000) return@runCatching null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()
}
