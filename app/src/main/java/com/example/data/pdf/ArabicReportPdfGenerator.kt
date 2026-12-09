package com.example.data.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.domain.model.ReportRow
import com.example.domain.model.ReportSummary
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates searchable, selectable Arabic RTL printable PDF reports using Android PdfDocument + StaticLayout
 * with bundled Cairo/Tajawal TTF fonts, repeating table headers across pages, row clipping prevention,
 * and dynamic page numbering.
 */
object ArabicReportPdfGenerator {

    private const val PAGE_WIDTH = 595 // A4 @ 72dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN

    fun sanitizeFileName(rawName: String): String {
        val cleaned = rawName
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .replace(Regex("""\s+"""), "_")
            .trim('_')
        val base = cleaned.ifBlank { "تقرير_سام_نت" }
        return if (base.endsWith(".pdf", ignoreCase = true)) base else "$base.pdf"
    }

    fun suggestedArabicFileName(summary: ReportSummary): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(summary.generatedAtMillis))
        return sanitizeFileName("تقرير_سام_نت_${summary.period.arabicLabel}_$dateStr.pdf")
    }

    fun generatePdfBytes(
        context: Context,
        summary: ReportSummary,
        networkFilterLabel: String,
        isSandboxMode: Boolean,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writePdf(context, summary, networkFilterLabel, isSandboxMode, out)
        return out.toByteArray()
    }

    fun writePdf(
        context: Context,
        summary: ReportSummary,
        networkFilterLabel: String,
        isSandboxMode: Boolean,
        outputStream: OutputStream,
    ) {
        val titleTypeface = ResourcesCompat.getFont(context, R.font.cairo) ?: Typeface.DEFAULT_BOLD
        val bodyTypeface = ResourcesCompat.getFont(context, R.font.tajawal) ?: Typeface.DEFAULT

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = titleTypeface
            textSize = 16f
            color = Color.parseColor("#0B1324")
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 10.5f
            color = Color.parseColor("#3B4A66")
        }
        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = titleTypeface
            textSize = 9.5f
            color = Color.WHITE
        }
        val cellTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 9.5f
            color = Color.parseColor("#111A2C")
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = bodyTypeface
            textSize = 9f
            color = Color.parseColor("#546482")
        }

        val headerBgPaint = Paint().apply { color = Color.parseColor("#0B63F6") }
        val altRowPaint = Paint().apply { color = Color.parseColor("#F3F6FC") }
        val summaryBgPaint = Paint().apply { color = Color.parseColor("#EEF4FF") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#CBD6EA")
            strokeWidth = 0.8f
            style = Paint.Style.STROKE
        }

        // RTL column order (rightmost column first in visual X):
        // [0] رقم الطلب, [1] التاريخ, [2] الشبكة, [3] الفئة, [4] الكمية, [5] المبلغ, [6] الحالة
        val colWidths = floatArrayOf(82f, 70f, 92f, 100f, 44f, 68f, 67f) // total = 523f == CONTENT_WIDTH
        val colHeaders = listOf("رقم الطلب", "التاريخ", "الشبكة", "الفئة", "الكمية", "المبلغ", "الحالة")

        val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
        val periodRange = "${fmt.format(Date(summary.startDateMillis))} — ${fmt.format(Date(summary.endDateMillis))}"
        val generatedStr = fmt.format(Date(summary.generatedAtMillis))

        // First paginate rows cleanly so we know exact totalPages for "صفحة X من Y"
        val rowHeight = 26f
        val tableHeaderHeight = 26f
        val footerReserve = 34f
        val firstPageTopY = 186f
        val contPageTopY = 82f

        val pagesRows = mutableListOf<List<ReportRow>>()
        var index = 0
        var pageIdx = 0
        while (index < summary.rows.size || pageIdx == 0) {
            val startY = if (pageIdx == 0) firstPageTopY else contPageTopY
            val available = (PAGE_HEIGHT - MARGIN - footerReserve) - (startY + tableHeaderHeight)
            val maxRows = (available / rowHeight).toInt().coerceAtLeast(1)
            val slice = summary.rows.subList(index, (index + maxRows).coerceAtMost(summary.rows.size))
            pagesRows += slice
            index += slice.size
            pageIdx++
            if (index >= summary.rows.size) break
        }
        val totalPages = pagesRows.size

        val pdf = PdfDocument()
        try {
            pagesRows.forEachIndexed { pIndex, rowsSlice ->
                val pageNumber = pIndex + 1
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                val canvas = page.canvas

                var y = MARGIN
                // Top title block
                drawRtlText(
                    canvas,
                    "تقرير شبكة سام نت اللاسلكية — ${summary.period.arabicLabel}" +
                        if (isSandboxMode) " (بيانات تجريبية)" else "",
                    titlePaint,
                    MARGIN,
                    y,
                    CONTENT_WIDTH,
                )
                y += 24f
                drawRtlText(
                    canvas,
                    "الفترة: $periodRange  |  الشبكة: $networkFilterLabel  |  تاريخ الإنشاء: $generatedStr",
                    subtitlePaint,
                    MARGIN,
                    y,
                    CONTENT_WIDTH,
                )
                y += 20f

                if (pIndex == 0) {
                    canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 66f, summaryBgPaint)
                    canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 66f, borderPaint)
                    val line1 = "إجمالي الطلبات: ${summary.totalOrders}  |  المكتملة: ${summary.completedOrders}  |  الفاشلة/الملغاة: ${summary.failedOrCancelledOrders}"
                    val line2 = "إجمالي المبيعات المعتمدة: ${"%.2f".format(Locale.US, summary.grossRevenue)} ${summary.currency}"
                    val line3 = "المخزون: متاح (${summary.availableStock})  |  محجوز (${summary.reservedStock})  |  مباع (${summary.soldStock})"
                    drawRtlText(canvas, line1, cellTextPaint, MARGIN + 8f, y + 8f, CONTENT_WIDTH - 16f)
                    drawRtlText(canvas, line2, titlePaint.apply { textSize = 11.5f }, MARGIN + 8f, y + 26f, CONTENT_WIDTH - 16f)
                    drawRtlText(canvas, line3, cellTextPaint, MARGIN + 8f, y + 46f, CONTENT_WIDTH - 16f)
                    titlePaint.textSize = 16f
                    y += 80f
                } else {
                    y += 8f
                }

                // Repeating Table Header on every page
                drawTableRow(
                    canvas = canvas,
                    values = colHeaders,
                    colWidths = colWidths,
                    topY = y,
                    height = tableHeaderHeight,
                    bgPaint = headerBgPaint,
                    borderPaint = borderPaint,
                    textPaint = headerTextPaint,
                )
                y += tableHeaderHeight

                if (rowsSlice.isEmpty()) {
                    drawRtlText(
                        canvas,
                        "لا توجد طلبات مطابقة للمرشحات المختارة في هذه الفترة.",
                        subtitlePaint,
                        MARGIN,
                        y + 14f,
                        CONTENT_WIDTH,
                    )
                } else {
                    rowsSlice.forEachIndexed { rIdx, row ->
                        val bg = if (rIdx % 2 == 1) altRowPaint else null
                        val values = listOf(
                            row.orderNumber,
                            row.dateFormatted,
                            row.networkName,
                            row.packageName,
                            row.quantity.toString(),
                            "${"%.2f".format(Locale.US, row.totalAmount)} ${row.currency}",
                            row.status.arabicLabel,
                        )
                        drawTableRow(
                            canvas = canvas,
                            values = values,
                            colWidths = colWidths,
                            topY = y,
                            height = rowHeight,
                            bgPaint = bg,
                            borderPaint = borderPaint,
                            textPaint = cellTextPaint,
                        )
                        y += rowHeight
                    }
                }

                // Footer with page number
                drawRtlText(
                    canvas,
                    "صفحة $pageNumber من $totalPages  —  شبكة سام نت اللاسلكية",
                    footerPaint,
                    MARGIN,
                    PAGE_HEIGHT - MARGIN - 14f,
                    CONTENT_WIDTH,
                )
                pdf.finishPage(page)
            }

            pdf.writeTo(outputStream)
        } finally {
            pdf.close()
        }
    }

    private fun drawTableRow(
        canvas: Canvas,
        values: List<String>,
        colWidths: FloatArray,
        topY: Float,
        height: Float,
        bgPaint: Paint?,
        borderPaint: Paint,
        textPaint: TextPaint,
    ) {
        if (bgPaint != null) {
            canvas.drawRect(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + height, bgPaint)
        }
        // Lay out columns from right-to-left so index 0 (Order #) sits on the rightmost column
        var rightEdge = PAGE_WIDTH - MARGIN
        for (i in colWidths.indices) {
            val w = colWidths[i]
            val leftEdge = rightEdge - w
            canvas.drawRect(leftEdge, topY, rightEdge, topY + height, borderPaint)
            drawRtlText(
                canvas = canvas,
                text = values.getOrElse(i) { "" },
                paint = textPaint,
                left = leftEdge + 4f,
                top = topY + 6f,
                width = (w - 8f).coerceAtLeast(10f),
                maxLines = 1,
            )
            rightEdge = leftEdge
        }
    }

    private fun drawRtlText(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        left: Float,
        top: Float,
        width: Float,
        maxLines: Int = 2,
    ) {
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setMaxLines(maxLines)
            .build()
        canvas.save()
        canvas.translate(left, top)
        layout.draw(canvas)
        canvas.restore()
    }
}
