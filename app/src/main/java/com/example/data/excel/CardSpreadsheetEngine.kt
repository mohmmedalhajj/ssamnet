package com.example.data.excel

import android.util.Xml
import com.example.domain.model.ImportPreviewResult
import com.example.domain.model.ImportRowPreview
import com.example.domain.model.InventoryCard
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Literal-string-preserving Excel (.xlsx) and CSV parser & generator for Sam Net card inventory.
 * - Preserves leading zeros and long card numbers (never converts to scientific notation or rounds).
 * - Rejects scientific notation (e.g. 1.23E+15) and decimal numbers.
 * - Detects duplicates within file and against existing network inventory.
 * - Detects sequence gaps and displays them clearly without dropping valid cards unless strict policy is enabled.
 */
object CardSpreadsheetEngine {

    private val SCIENTIFIC_OR_DECIMAL_REGEX = Regex("""^[+-]?\d+\.\d+([eE][+-]?\d+)?$|^[+-]?\d+[eE][+-]?\d+$""")
    private val DIGITS_ONLY_REGEX = Regex("""^\d+$""")

    fun parseAndValidate(
        fileName: String,
        inputStream: InputStream,
        existingNetworkCardNumbers: Set<String>,
        requireContinuousSequence: Boolean = false,
    ): Result<ImportPreviewResult> = runCatching {
        val lower = fileName.lowercase()
        val rawRows: List<Triple<String, String, String>> = when {
            lower.endsWith(".xlsx") -> readXlsxRows(inputStream)
            lower.endsWith(".csv") || lower.endsWith(".txt") -> readCsvRows(inputStream)
            else -> throw IllegalArgumentException("نوع الملف غير مدعوم. يُسمح فقط بملفات .xlsx أو .csv")
        }

        require(rawRows.isNotEmpty()) { "الملف فارغ ولا يحتوي على بيانات." }

        val dataRows = if (isHeaderRow(rawRows.first())) rawRows.drop(1) else rawRows
        val seenInFile = HashSet<String>()
        val previews = mutableListOf<ImportRowPreview>()
        var dupFile = 0
        var dupDb = 0
        var invalid = 0
        var valid = 0

        dataRows.forEachIndexed { idx, (numRaw, pinRaw, serialRaw) ->
            val rowNum = idx + 2
            val cardNum = numRaw.trim()
            val pin = pinRaw.trim()
            val serial = serialRaw.trim()

            when {
                cardNum.isEmpty() && pin.isEmpty() && serial.isEmpty() -> {
                    invalid++
                    previews += ImportRowPreview(rowNum, "", "", "", false, "صف فارغ")
                }
                cardNum.isEmpty() -> {
                    invalid++
                    previews += ImportRowPreview(rowNum, "", pin, serial, false, "رقم الكرت مفقود")
                }
                SCIENTIFIC_OR_DECIMAL_REGEX.matches(cardNum) -> {
                    invalid++
                    previews += ImportRowPreview(
                        rowNum,
                        cardNum,
                        pin,
                        serial,
                        false,
                        "صيغة علمية أو عشرية مرفوضة؛ احفظ العمود كنص حرفي",
                    )
                }
                cardNum.length < 4 || cardNum.length > 64 -> {
                    invalid++
                    previews += ImportRowPreview(rowNum, cardNum, pin, serial, false, "طول رقم الكرت غير صالح (4 إلى 64 خانة)")
                }
                !seenInFile.add(cardNum) -> {
                    dupFile++
                    previews += ImportRowPreview(rowNum, cardNum, pin, serial, false, "مكرر داخل الملف")
                }
                existingNetworkCardNumbers.contains(cardNum) -> {
                    dupDb++
                    previews += ImportRowPreview(rowNum, cardNum, pin, serial, false, "موجود مسبقاً في مخزون الشبكة")
                }
                else -> {
                    valid++
                    previews += ImportRowPreview(rowNum, cardNum, pin, serial, true, "")
                }
            }
        }

        // Detect sequence gaps using serial numbers (if numeric) or numeric card numbers
        val sequenceGaps = detectSequenceGaps(
            previews.filter { it.isValid }.mapNotNull {
                val candidate = it.serialNumber.ifBlank { it.cardNumber }
                if (DIGITS_ONLY_REGEX.matches(candidate)) candidate.toBigIntegerOrNull() else null
            },
        )

        val finalPreviews = if (requireContinuousSequence && sequenceGaps.isNotEmpty()) {
            invalid += valid
            valid = 0
            previews.map { row ->
                if (row.isValid) {
                    row.copy(isValid = false, rejectionReason = "توجد فجوة في التسلسل والسياسة تشترط تسلسلاً متصلاً")
                } else {
                    row
                }
            }
        } else {
            previews
        }

        ImportPreviewResult(
            fileName = fileName,
            rows = finalPreviews,
            validCount = valid,
            duplicateInFileCount = dupFile,
            duplicateInInventoryCount = dupDb,
            invalidCount = invalid,
            sequenceGaps = sequenceGaps,
        )
    }

    fun detectSequenceGaps(sortedOrUnsorted: List<BigInteger>): List<String> {
        if (sortedOrUnsorted.size < 2) return emptyList()
        val sorted = sortedOrUnsorted.distinct().sorted()
        val gaps = mutableListOf<String>()
        for (i in 0 until sorted.lastIndex) {
            val current = sorted[i]
            val next = sorted[i + 1]
            val diff = next.subtract(current)
            if (diff > BigInteger.ONE && diff <= BigInteger.valueOf(100_000L)) {
                val missing = diff.subtract(BigInteger.ONE)
                gaps += "فجوة بين $current و $next (ناقص $missing)"
            }
        }
        return gaps
    }

    private fun isHeaderRow(row: Triple<String, String, String>): Boolean {
        val first = row.first.trim().lowercase()
        return first.contains("card") || first.contains("رقم") || first.contains("number") || first.contains("كرت")
    }

    private fun readCsvRows(input: InputStream): List<Triple<String, String, String>> {
        val text = input.bufferedReader(Charsets.UTF_8).readText().removePrefix("\uFEFF")
        return text.lines()
            .filter { it.isNotBlank() }
            .map { line ->
                val delimiter = if (line.count { it == ';' } > line.count { it == ',' }) ';' else ','
                val parts = line.split(delimiter).map { it.trim().trim('"') }
                Triple(
                    parts.getOrElse(0) { "" },
                    parts.getOrElse(1) { "" },
                    parts.getOrElse(2) { "" },
                )
            }
    }

    private fun readXlsxRows(input: InputStream): List<Triple<String, String, String>> {
        var sharedStringsXml: ByteArray? = null
        var sheet1Xml: ByteArray? = null

        ZipInputStream(input).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                when (entry.name) {
                    "xl/sharedStrings.xml" -> sharedStringsXml = zip.readBytes()
                    "xl/worksheets/sheet1.xml" -> sheet1Xml = zip.readBytes()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val sheetBytes = sheet1Xml ?: throw IllegalArgumentException("ملف Excel لا يحتوي على ورقة عمل sheet1.xml")
        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()
        return parseSheetXml(sheetBytes, sharedStrings)
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")
        var current = StringBuilder()
        var insideSi = false
        var insideT = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> {
                        insideSi = true
                        current = StringBuilder()
                    }
                    "t" -> if (insideSi) insideT = true
                }
                XmlPullParser.TEXT -> if (insideSi && insideT) current.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> insideT = false
                    "si" -> {
                        insideSi = false
                        list += current.toString()
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun parseSheetXml(bytes: ByteArray, sharedStrings: List<String>): List<Triple<String, String, String>> {
        val rows = mutableListOf<Triple<String, String, String>>()
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")

        var currentRow = mutableMapOf<Int, String>()
        var currentColIdx = 0
        var cellType = ""
        var cellValue = StringBuilder()
        var inValueTag = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> currentRow = mutableMapOf()
                    "c" -> {
                        val ref = parser.getAttributeValue(null, "r") ?: ""
                        currentColIdx = columnIndexFromRef(ref, currentRow.size)
                        cellType = parser.getAttributeValue(null, "t") ?: ""
                        cellValue = StringBuilder()
                    }
                    "v", "t" -> inValueTag = true
                }
                XmlPullParser.TEXT -> if (inValueTag) cellValue.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v", "t" -> inValueTag = false
                    "c" -> {
                        val raw = cellValue.toString()
                        val resolved = when (cellType) {
                            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                            else -> raw
                        }
                        currentRow[currentColIdx] = resolved
                    }
                    "row" -> {
                        rows += Triple(
                            currentRow[0].orEmpty(),
                            currentRow[1].orEmpty(),
                            currentRow[2].orEmpty(),
                        )
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun columnIndexFromRef(ref: String, fallback: Int): Int {
        val letters = ref.takeWhile { it.isLetter() }.uppercase()
        if (letters.isEmpty()) return fallback
        var col = 0
        for (ch in letters) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return (col - 1).coerceAtLeast(0)
    }

    /**
     * Generates a valid OOXML .xlsx template or inventory export preserving literal text (`t="inlineStr"`).
     */
    fun buildXlsxBytes(
        rows: List<List<String>>,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write(CONTENT_TYPES_XML.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write(ROOT_RELS_XML.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
            zip.write(WORKBOOK_RELS_XML.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("xl/workbook.xml"))
            zip.write(WORKBOOK_XML.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("xl/styles.xml"))
            zip.write(STYLES_XML.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write(buildSheetXml(rows).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return baos.toByteArray()
    }

    fun buildTemplateXlsx(): ByteArray = buildXlsxBytes(
        listOf(
            listOf("رقم_الكرت", "الرمز_السري", "الرقم_التسلسلي", "ملاحظة_القالب"),
            listOf("00192837465501", "8842", "SN-10001", "احفظ العمود بصيغة نص للحفاظ على الأصفار البادئة"),
            listOf("00192837465502", "9104", "SN-10002", "سطر تجريبي للمراجعة"),
        ),
    )

    fun buildInventoryExportXlsx(cards: List<InventoryCard>, includeFullNumbers: Boolean): ByteArray {
        val header = listOf("رقم_الكرت", "الرمز_السري", "الرقم_التسلسلي", "الحالة")
        val body = cards.map { card ->
            listOf(
                if (includeFullNumbers) card.cardNumber else card.maskedNumber(),
                if (includeFullNumbers) card.cardPin else if (card.cardPin.isNotBlank()) "••••" else "",
                card.serialNumber,
                card.status.arabicLabel,
            )
        }
        return buildXlsxBytes(listOf(header) + body)
    }

    private fun buildSheetXml(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rIdx, cols ->
            val rNum = rIdx + 1
            sb.append("""<row r="$rNum">""")
            cols.forEachIndexed { cIdx, value ->
                val colRef = "${colName(cIdx)}$rNum"
                val escaped = value
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                // Style s="1" applies @ text format; t="inlineStr" prevents Excel numeric coercion
                sb.append("""<c r="$colRef" s="1" t="inlineStr"><is><t xml:space="preserve">$escaped</t></is></c>""")
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun colName(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private const val CONTENT_TYPES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""

    private const val ROOT_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private const val WORKBOOK_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""

    private const val WORKBOOK_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="SamNetCards" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val STYLES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts><fills count="1"><fill><patternFill patternType="none"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs></styleSheet>"""
}
