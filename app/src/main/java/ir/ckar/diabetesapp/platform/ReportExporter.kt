package ir.ckar.diabetesapp.platform

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import ir.ckar.diabetesapp.R
import ir.ckar.diabetesapp.domain.DoctorCellValue
import ir.ckar.diabetesapp.domain.DoctorTableRow
import ir.ckar.diabetesapp.domain.FoodReportRow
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
            /* test48: every export is a NEW immutable file (unique
               name below), so a previously shared URI can never
               start serving a newer report. Cleanup keeps the
               newest few and anything under a week old. */
            val cutoff = System.currentTimeMillis() - 7 * 86400000L
            listFiles()?.sortedByDescending { it.lastModified() }
                ?.drop(10)
                ?.filter { it.lastModified() < cutoff }
                ?.forEach { runCatching { it.delete() } }
        }

    /** Unique immutable export name: report-<ts>-<rand>.pdf */
    private fun uniqueFile(context: Context, fileName: String): File {
        val safe = safeName(fileName)
        val dot = safe.lastIndexOf('.')
        val base = if (dot > 0) safe.substring(0, dot) else safe
        val ext = if (dot > 0) safe.substring(dot) else ""
        val stamp = System.currentTimeMillis().toString(36) + "-" +
            (0..5).map { "0123456789abcdef".random() }
                .joinToString("")
        return File(exportDir(context), "$base-$stamp$ext")
    }
    /** Safe file name: no path separators/traversal from any caller. */
    private fun safeName(fileName: String): String =
        fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.').ifEmpty { "report" }

    fun writeCsv(context: Context, fileName: String, rows: List<List<String>>): File {
        val file = uniqueFile(context, fileName)
        file.writeText(
            buildString {
                append('\uFEFF') // UTF-8 BOM so spreadsheet apps read Persian correctly
                rows.forEach { row ->
                    append(row.joinToString(",") { raw ->
                        // CSV formula injection: neutralize leading =+-@
                        val cell = if (raw.isNotEmpty() &&
                            raw[0] in "=+-@\t\r") "'$raw" else raw
                        val escaped = cell.replace("\"", "\"\"")
                        if (cell.any {
                                it == ',' || it == '"' ||
                                    it == '\n' || it == '\r'
                            }) "\"$escaped\"" else escaped
                    })
                    append('\n')
                }
            },
            Charsets.UTF_8,
        )
        return file
    }

    /* ---------- doctor report PDF: real RTL tables (test33) ----------
     * Landscape A4. The doctor table is drawn as a grid, rightmost
     * column first (date), one value per cell, group header over
     * before/after sub-columns, header repeated on every page.
     * Numeric cells use Latin digits drawn alone in their cell so
     * they can never be reordered by RTL text shaping. The food
     * report is a separate table after it; statistics come once,
     * at the end. Nothing is pipe-joined text any more. */

    private data class PdfColumn(
        val width: Float, val groupFa: String, val subFa: String,
    )

    private fun latinDigits(text: String): String =
        text.map { c ->
            val i = "۰۱۲۳۴۵۶۷۸۹".indexOf(c)
            if (i >= 0) '0' + i else c
        }.joinToString("")

    private fun numCell(value: Double?, decimals: Int = 0): String {
        if (value == null) return "—"
        val rounded = if (decimals <= 0) {
            kotlin.math.round(value).toLong().toString()
        } else {
            val scale = Math.pow(10.0, decimals.toDouble())
            val v = kotlin.math.round(value * scale) / scale
            if (v % 1.0 == 0.0) v.toLong().toString()
            else v.toString().trimEnd('0').trimEnd('.')
        }
        return rounded
    }

    /**
     * Numbered cell lines: every glucose/dose with its time.
     * Two values in one section become «1) 240» / «11:22» /
     * «2) 239» / «12:55» so nothing is merged or lost.
     */
    private fun cellLines(
        values: List<DoctorCellValue>, decimals: Int = 0,
    ): List<String> {
        if (values.isEmpty()) return listOf("—")
        val latin = values.map {
            DoctorCellValue(it.value, latinDigits(it.timeFa))
        }
        return if (latin.size == 1) {
            listOf(numCell(latin[0].value, decimals), latin[0].timeFa)
        } else {
            latin.flatMapIndexed { i, v ->
                listOf("${i + 1}) ${numCell(v.value, decimals)}", v.timeFa)
            }
        }
    }

    /** «۷ دی ۱۴۰۵» -> two unambiguous lines: «7 دی» / «1405». */
    private fun dateCellLines(dateFa: String): List<String> {
        val parts = latinDigits(dateFa).trim().split(" ")
        return if (parts.size >= 3) {
            listOf(parts.dropLast(1).joinToString(" "), parts.last())
        } else listOf(latinDigits(dateFa))
    }

    fun writeDoctorPdf(
        context: Context, fileName: String, titleFa: String,
        doctorRows: List<DoctorTableRow>,
        foodRows: List<FoodReportRow>,
        statsLinesFa: List<String>,
    ): File {
        val pageWidth = 842; val pageHeight = 595; val margin = 28f
        val usable = pageWidth - margin * 2
        val regular = runCatching {
            ResourcesCompat.getFont(context, R.font.vazirmatn_regular)
        }.getOrNull() ?: Typeface.DEFAULT
        val bold = runCatching {
            ResourcesCompat.getFont(context, R.font.vazirmatn_bold)
        }.getOrNull() ?: Typeface.DEFAULT_BOLD
        fun paint(size: Float, tf: Typeface, color: Int = Color.BLACK) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; typeface = tf; this.color = color
            }
        val titlePaint = paint(19f, bold)
        val sectionPaint = paint(15f, bold)
        val groupPaint = paint(11f, bold, Color.WHITE)
        val subPaint = paint(10.5f, bold)
        val cellPaint = paint(10.5f, regular)
        val notePaint = paint(9f, regular)
        val statsPaint = paint(11.5f, regular)
        val gridPaint = Paint().apply {
            color = Color.rgb(170, 180, 175); strokeWidth = 0.7f
            style = Paint.Style.STROKE
        }
        val groupBg = Paint().apply { color = Color.rgb(0, 105, 92) }
        val subBg = Paint().apply { color = Color.rgb(204, 232, 225) }
        val zebraBg = Paint().apply { color = Color.rgb(242, 247, 245) }

        fun wrap(text: String, p: Paint, maxWidth: Float): List<String> {
            if (text.isBlank()) return listOf("")
            val out = mutableListOf<String>(); var cur = ""
            fun pushWord(word: String) {
                var w = word
                while (p.measureText(w) > maxWidth && w.length > 1) {
                    var cut = w.length - 1
                    while (cut > 1 &&
                        p.measureText(w.substring(0, cut)) > maxWidth) cut--
                    out += w.substring(0, cut); w = w.substring(cut)
                }
                cur = w
            }
            for (word in text.split(" ")) {
                if (word.isEmpty()) continue
                val next = if (cur.isEmpty()) word else "$cur $word"
                if (p.measureText(next) <= maxWidth) cur = next
                else { if (cur.isNotEmpty()) out += cur; pushWord(word) }
            }
            if (cur.isNotEmpty() || out.isEmpty()) out += cur
            return out
        }

        val document = PdfDocument()
        var pageNumber = 0
        var currentPage: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f
        fun newPage() {
            canvas?.let { document.finishPage(currentPage!!) }
            pageNumber++
            currentPage = document.startPage(
                PdfDocument.PageInfo.Builder(
                    pageWidth, pageHeight, pageNumber).create())
            canvas = currentPage!!.canvas
            y = margin
            val footer = pageNumber.toString()
            canvas!!.drawText(footer,
                pageWidth / 2f - statsPaint.measureText(footer) / 2f,
                pageHeight - 14f, statsPaint)
        }
        fun rightText(text: String, p: Paint, top: Float) {
            canvas!!.drawText(text,
                pageWidth - margin - p.measureText(text), top, p)
        }
        fun centeredIn(text: String, p: Paint, left: Float,
                       width: Float, baseline: Float) {
            canvas!!.drawText(text,
                left + (width - p.measureText(text)) / 2f, baseline, p)
        }
        /* Header labels shrink to fit their cell and are clipped to
         * it, so a long label can never overlap the next column. */
        fun headerIn(text: String, p: Paint, left: Float,
                     width: Float, top: Float, height: Float) {
            val fitted = Paint(p)
            while (fitted.textSize > 7.5f &&
                fitted.measureText(text) > width - 6f) {
                fitted.textSize -= 0.5f
            }
            val c = canvas!!
            c.save(); c.clipRect(left + 1f, top, left + width - 1f, top + height)
            centeredIn(text, fitted, left, width, top + height / 2f + 4f)
            c.restore()
        }

        /* Draw one RTL table; columns are listed rightmost first. */
        fun drawTable(
            columns: List<PdfColumn>,
            rows: List<List<List<String>>>,
            cellPaints: List<Paint>,
            emptyFa: String,
        ) {
            val lefts = FloatArray(columns.size)
            var right = pageWidth - margin
            for (i in columns.indices) {
                lefts[i] = right - columns[i].width
                right = lefts[i]
            }
            val groupH = 24f; val subH = 21f
            fun drawHeader() {
                val c = canvas!!
                // Group row: merge consecutive columns of one group.
                var i = 0
                while (i < columns.size) {
                    var j = i
                    while (j + 1 < columns.size &&
                        columns[j + 1].groupFa == columns[i].groupFa) j++
                    val left = lefts[j]
                    val width = (lefts[i] + columns[i].width) - left
                    val single = i == j && columns[i].subFa.isEmpty()
                    val h = if (single) groupH + subH else groupH
                    c.drawRect(left, y, left + width, y + h, groupBg)
                    c.drawRect(left, y, left + width, y + h, gridPaint)
                    headerIn(columns[i].groupFa, groupPaint, left,
                        width, y, h)
                    i = j + 1
                }
                // Sub row (before/after, Lantus/NovoRapid).
                for (k in columns.indices) {
                    if (columns[k].subFa.isEmpty()) continue
                    val top = y + groupH
                    c.drawRect(lefts[k], top,
                        lefts[k] + columns[k].width, top + subH, subBg)
                    c.drawRect(lefts[k], top,
                        lefts[k] + columns[k].width, top + subH, gridPaint)
                    headerIn(columns[k].subFa, subPaint, lefts[k],
                        columns[k].width, top, subH)
                }
                y += groupH + subH
            }
            if (y + groupH + subH + 30f > pageHeight - margin) newPage()
            drawHeader()
            if (rows.isEmpty()) {
                rightText(emptyFa, statsPaint, y + 22f); y += 34f; return
            }
            rows.forEachIndexed { rowIndex, cells ->
                val wrapped = cells.mapIndexed { k, lines ->
                    lines.flatMap { line ->
                        wrap(line, cellPaints[k], columns[k].width - 8f)
                    }
                }
                // A very long note/items cell splits across pages
                // (header repeated) instead of clipping off-page.
                var offset = 0
                val totalLines = wrapped.maxOf { it.size }
                /* Short rows never split across pages: a food row
                   stranded at a page foot produced a clipped,
                   near-empty continuation row. Only a row taller
                   than a whole page may split. */
                val fullRowH = maxOf(26f, totalLines * 14f + 8f)
                val pageAvail = pageHeight - margin - 6f -
                    (margin + groupH + subH)
                if (fullRowH <= pageAvail &&
                    y + fullRowH > pageHeight - margin - 6f) {
                    newPage(); drawHeader()
                }
                while (offset < totalLines) {
                    val remaining = totalLines - offset
                    var fit = remaining
                    var rowH = maxOf(26f, fit * 14f + 8f)
                    if (y + rowH > pageHeight - margin - 6f) {
                        val avail = pageHeight - margin - 6f - y
                        fit = ((avail - 8f) / 14f).toInt()
                        if (fit < 2) {
                            newPage(); drawHeader()
                            continue
                        }
                        fit = minOf(fit, remaining)
                        /* test48: value+time pairs are unbreakable
                           2-line blocks; never strand a value at a
                           page foot with its time on the next page. */
                        if (fit < remaining && fit % 2 == 1) {
                            fit -= 1
                            if (fit < 2) {
                                newPage(); drawHeader()
                                continue
                            }
                        }
                        rowH = maxOf(26f, fit * 14f + 8f)
                    }
                    val c = canvas!!
                    if (rowIndex % 2 == 1) {
                        c.drawRect(margin, y, pageWidth - margin,
                            y + rowH, zebraBg)
                    }
                    for (k in columns.indices) {
                        val left = lefts[k]; val w = columns[k].width
                        c.drawRect(left, y, left + w, y + rowH, gridPaint)
                        /* Continuation segments repeat the date
                           cell so a split row is never anonymous. */
                        val lines = if (k == 0 && offset > 0) {
                            wrapped[k]
                        } else {
                            wrapped[k].drop(offset).take(fit)
                        }
                        val startY = y + (rowH - lines.size * 14f) / 2f + 11f
                        c.save()
                        c.clipRect(left + 2f, y, left + w - 2f, y + rowH)
                        lines.forEachIndexed { li, line ->
                            if (cellPaints[k] === notePaint) {
                                c.drawText(line,
                                    left + w - 5f -
                                        cellPaints[k].measureText(line),
                                    startY + li * 14f, cellPaints[k])
                            } else {
                                centeredIn(line, cellPaints[k], left, w,
                                    startY + li * 14f)
                            }
                        }
                        c.restore()
                    }
                    y += rowH
                    offset += fit
                    if (offset < totalLines) { newPage(); drawHeader() }
                }
            }
        }

        newPage()
        rightText(titleFa, titlePaint, y + 20f); y += 34f
        rightText("جدول قند و انسولین", sectionPaint, y + 16f); y += 26f

        val beforeAfter = listOf("قبل", "بعد")
        val doctorColumns = buildList {
            add(PdfColumn(56f, "تاریخ", ""))
            add(PdfColumn(38f, "انسولین صبح", "لانتوس"))
            add(PdfColumn(38f, "انسولین صبح", "نوورپید"))
            for (g in listOf("انسولین ظهر", "انسولین شب",
                    "قند صبح", "قند ظهر", "قند شب")) {
                val w = if (g.startsWith("قند")) 42f else 38f
                for (sub in beforeAfter) add(PdfColumn(w, g, sub))
            }
            add(PdfColumn(52f, "ساعت ۳", ""))
            add(PdfColumn(usable - 56f - 76f - 152f - 252f - 52f,
                "یادداشت", ""))
        }
        drawTable(
            doctorColumns,
            doctorRows.map { r ->
                listOf(
                    dateCellLines(r.dateFa),
                    cellLines(r.basalValues, 1),
                    cellLines(r.rapidMorningValues, 1),
                    cellLines(r.insulinNoonBeforeValues, 1),
                    cellLines(r.insulinNoonAfterValues, 1),
                    cellLines(r.insulinNightBeforeValues, 1),
                    cellLines(r.insulinNightAfterValues, 1),
                    cellLines(r.glucoseMorningBeforeValues),
                    cellLines(r.glucoseMorningAfterValues),
                    cellLines(r.glucoseNoonBeforeValues),
                    cellLines(r.glucoseNoonAfterValues),
                    cellLines(r.glucoseNightBeforeValues),
                    cellLines(r.glucoseNightAfterValues),
                    cellLines(r.night3Values),
                    listOf(r.noteFa.ifBlank { "—" }),
                )
            },
            doctorColumns.indices.map {
                if (it == doctorColumns.lastIndex) notePaint else cellPaint
            },
            "در این بازه ثبتی نیست.",
        )

        y += 18f
        if (y + 26f + 45f + 34f > pageHeight - margin) newPage()
        rightText("گزارش غذا (جدا از جدول پزشک)", sectionPaint, y + 16f)
        y += 26f
        val foodColumns = listOf(
            PdfColumn(96f, "تاریخ و ساعت", ""),
            PdfColumn(56f, "وعده", ""),
            PdfColumn(usable - 96f - 56f - 62f - 80f - 52f - 62f - 52f,
                "خوراکی‌ها", ""),
            PdfColumn(62f, "واحد غذا", ""),
            PdfColumn(80f, "کربوهیدرات (گرم)", ""),
            PdfColumn(52f, "قند", ""),
            PdfColumn(62f, "انسولین", ""),
            PdfColumn(52f, "ضریب", ""),
        )
        drawTable(
            foodColumns,
            foodRows.map { r ->
                val dt = latinDigits(r.dateTimeFa)
                val time = dt.substringAfterLast(" ", "")
                val date = dt.substringBeforeLast(" ", dt)
                listOf(
                    dateCellLines(date) + listOf(time),
                    listOf(r.mealFa.ifBlank { "—" }),
                    listOf(r.itemsFa.ifBlank { "—" }),
                    listOf(numCell(r.foodUnits, 1)),
                    listOf(numCell(r.carbsG, 1)),
                    listOf(numCell(r.glucose, 1)),
                    listOf(numCell(r.insulinUnits, 1)),
                    listOf(numCell(r.coefficient, 2)),
                )
            },
            foodColumns.indices.map {
                if (it == 2) notePaint else cellPaint
            },
            "در این بازه غذایی ثبت نشده است.",
        )

        if (statsLinesFa.isNotEmpty()) {
            y += 18f
            if (y + 60f > pageHeight - margin) newPage()
            rightText("خلاصه", sectionPaint, y + 16f); y += 28f
            for (line in statsLinesFa) {
                for (wrappedLine in wrap(latinDigits(line), statsPaint,
                        usable)) {
                    if (y + 20f > pageHeight - margin) newPage()
                    rightText(wrappedLine, statsPaint, y + 14f); y += 20f
                }
            }
        }
        canvas?.let { document.finishPage(currentPage!!) }
        val file = uniqueFile(context, fileName)
        FileOutputStream(file).use { document.writeTo(it) }
        document.close()
        return file
    }

    fun writeTextFile(context: Context, fileName: String, content: String): File {
        val file = uniqueFile(context, fileName)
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
