package com.maty.gastos.data

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.SAXParserFactory

/** Resultado de leer un Excel: los gastos válidos y las filas que no se pudieron interpretar. */
class ImportResult(val expenses: List<Expense>, val problems: List<String>)

class XlsxException(message: String) : Exception(message)

private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)

private fun norm(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").trim().lowercase()

private fun local(qName: String) = qName.substringAfter(':')

private fun parseXml(bytes: ByteArray, handler: DefaultHandler) {
    val factory = SAXParserFactory.newInstance()
    factory.isNamespaceAware = false
    for (f in listOf(
        "http://apache.org/xml/features/disallow-doctype-decl" to true,
        "http://xml.org/sax/features/external-general-entities" to false,
        "http://xml.org/sax/features/external-parameter-entities" to false,
    )) runCatching { factory.setFeature(f.first, f.second) }
    factory.newSAXParser().parse(ByteArrayInputStream(bytes), handler)
}

private class Cell(val text: String, val numeric: Boolean, val isDate: Boolean)

private fun columnIndex(ref: String): Int {
    var n = 0
    for (c in ref) {
        if (c in 'A'..'Z') n = n * 26 + (c - 'A' + 1) else if (c in 'a'..'z') n = n * 26 + (c - 'a' + 1) else break
    }
    return n - 1
}

object XlsxReader {

    private const val MAX_TOTAL_BYTES = 200L * 1024 * 1024

    fun read(input: InputStream): ImportResult {
        val parts = HashMap<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(input).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (!e.isDirectory) {
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_TOTAL_BYTES) throw XlsxException("El archivo es demasiado grande.")
                            out.write(buf, 0, n)
                        }
                        parts[e.name.trimStart('/')] = out.toByteArray()
                    }
                    e = zip.nextEntry
                }
            }
        } catch (e: XlsxException) {
            throw e
        } catch (e: Exception) {
            throw XlsxException("No es un archivo de Excel (.xlsx) válido.")
        }
        if (!parts.containsKey("xl/workbook.xml")) throw XlsxException("No es un archivo de Excel (.xlsx) válido.")

        try {
            val sheetPath = findSheetPath(parts)
            val sst = parts["xl/sharedStrings.xml"]?.let { SstHandler().also { h -> parseXml(it, h) }.list } ?: emptyList()
            val dateStyles = parts["xl/styles.xml"]?.let { StylesHandler().also { h -> parseXml(it, h) }.dateStyles() } ?: emptySet()
            val sheetBytes = parts[sheetPath] ?: throw XlsxException("No se encontró la hoja de gastos.")
            val sheet = SheetHandler(sst, dateStyles).also { parseXml(sheetBytes, it) }
            return interpret(sheet.rows)
        } catch (e: XlsxException) {
            throw e
        } catch (e: Exception) {
            throw XlsxException("No pude leer el contenido del Excel.")
        }
    }

    private fun findSheetPath(parts: Map<String, ByteArray>): String {
        class Sh(val name: String, val rid: String)
        val sheets = ArrayList<Sh>()
        parseXml(parts.getValue("xl/workbook.xml"), object : DefaultHandler() {
            override fun startElement(uri: String?, ln: String?, qName: String, a: Attributes) {
                if (local(qName) == "sheet") {
                    val rid = (0 until a.length).firstOrNull { local(a.getQName(it)) == "id" }?.let { a.getValue(it) } ?: ""
                    sheets.add(Sh(a.getValue("name") ?: "", rid))
                }
            }
        })
        val targets = HashMap<String, String>()
        parts["xl/_rels/workbook.xml.rels"]?.let {
            parseXml(it, object : DefaultHandler() {
                override fun startElement(uri: String?, ln: String?, qName: String, a: Attributes) {
                    if (local(qName) == "Relationship") targets[a.getValue("Id") ?: ""] = a.getValue("Target") ?: ""
                }
            })
        }
        val chosen = sheets.firstOrNull { norm(it.name) == "gastos" } ?: sheets.firstOrNull()
            ?: throw XlsxException("El Excel no tiene hojas.")
        val target = targets[chosen.rid]
        return when {
            target == null -> "xl/worksheets/sheet1.xml"
            target.startsWith("/") -> target.trimStart('/')
            else -> "xl/$target"
        }
    }

    private class SstHandler : DefaultHandler() {
        val list = ArrayList<String>()
        private val sb = StringBuilder()
        private var inSi = false
        private var inT = false
        private var phonetic = 0
        override fun startElement(uri: String?, ln: String?, qName: String, a: Attributes) {
            when (local(qName)) {
                "si" -> { inSi = true; sb.setLength(0) }
                "rPh" -> phonetic++
                "t" -> inT = inSi && phonetic == 0
            }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) { if (inT) sb.append(ch, start, length) }
        override fun endElement(uri: String?, ln: String?, qName: String) {
            when (local(qName)) {
                "t" -> inT = false
                "rPh" -> phonetic--
                "si" -> { list.add(sb.toString()); inSi = false }
            }
        }
    }

    private class StylesHandler : DefaultHandler() {
        private val custom = HashMap<Int, String>()
        private val xfFormats = ArrayList<Int>()
        private var inCellXfs = false
        override fun startElement(uri: String?, ln: String?, qName: String, a: Attributes) {
            when (local(qName)) {
                "numFmt" -> {
                    val id = a.getValue("numFmtId")?.toIntOrNull()
                    if (id != null) custom[id] = a.getValue("formatCode") ?: ""
                }
                "cellXfs" -> inCellXfs = true
                "xf" -> if (inCellXfs) xfFormats.add(a.getValue("numFmtId")?.toIntOrNull() ?: 0)
            }
        }
        override fun endElement(uri: String?, ln: String?, qName: String) {
            if (local(qName) == "cellXfs") inCellXfs = false
        }
        fun dateStyles(): Set<Int> =
            xfFormats.indices.filter { isDateFormat(xfFormats[it], custom[xfFormats[it]]) }.toSet()

        private fun isDateFormat(id: Int, code: String?): Boolean {
            if (id in 14..22 || id in 45..47) return true
            if (code == null) return false
            val stripped = code.replace(Regex("\"[^\"]*\""), "").replace(Regex("\\[[^\\]]*\\]"), "").replace(Regex("\\\\."), "")
            return stripped.any { it.lowercaseChar() in "dmyhs" } && !stripped.contains("General", ignoreCase = true)
        }
    }

    private class SheetHandler(val sst: List<String>, val dateStyles: Set<Int>) : DefaultHandler() {
        val rows = ArrayList<Pair<Int, Map<Int, Cell>>>()
        private var cur: MutableMap<Int, Cell>? = null
        private var rowNum = 0
        private var lastCol = -1
        private var col = 0
        private var type = ""
        private var style = 0
        private val v = StringBuilder()
        private val inline = StringBuilder()
        private var inV = false
        private var inIs = false
        private var inT = false
        private var phonetic = 0

        override fun startElement(uri: String?, ln: String?, qName: String, a: Attributes) {
            when (local(qName)) {
                "row" -> {
                    cur = HashMap()
                    rowNum = a.getValue("r")?.toIntOrNull() ?: (rowNum + 1)
                    lastCol = -1
                }
                "c" -> {
                    val ref = a.getValue("r")
                    col = if (ref != null) columnIndex(ref) else lastCol + 1
                    lastCol = col
                    type = a.getValue("t") ?: ""
                    style = a.getValue("s")?.toIntOrNull() ?: 0
                    v.setLength(0)
                    inline.setLength(0)
                }
                "v" -> inV = true
                "is" -> inIs = true
                "rPh" -> phonetic++
                "t" -> inT = inIs && phonetic == 0
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inV) v.append(ch, start, length) else if (inT) inline.append(ch, start, length)
        }

        override fun endElement(uri: String?, ln: String?, qName: String) {
            when (local(qName)) {
                "v" -> inV = false
                "t" -> inT = false
                "is" -> inIs = false
                "rPh" -> phonetic--
                "c" -> cur?.let { row ->
                    val raw = v.toString().trim()
                    val cell: Cell? = when (type) {
                        "s" -> raw.toIntOrNull()?.let { sst.getOrNull(it) }?.let { Cell(it, false, false) }
                        "inlineStr" -> Cell(inline.toString(), false, false)
                        "str" -> if (raw.isNotEmpty()) Cell(v.toString(), false, false) else null
                        "b" -> Cell(raw, false, false)
                        "e" -> null
                        "d" -> Cell(raw, false, true)
                        else -> if (raw.isNotEmpty()) Cell(raw, true, style in dateStyles) else null
                    }
                    if (cell != null) row[col] = cell
                }
                "row" -> { cur?.let { rows.add(rowNum to it) }; cur = null }
            }
        }
    }

    private fun interpret(rows: List<Pair<Int, Map<Int, Cell>>>): ImportResult {
        val headerIdx = rows.take(10).indexOfFirst { (_, cells) ->
            val names = cells.values.map { norm(it.text) }
            "fecha" in names && "monto" in names
        }
        if (headerIdx < 0) throw XlsxException("No encontré la fila de encabezados (Fecha, Descripción, Categoría, Monto…).")
        val header = rows[headerIdx].second
        fun colOf(vararg names: String): Int? =
            header.entries.firstOrNull { norm(it.value.text) in names }?.key
        val cFecha = colOf("fecha")!!
        val cMonto = colOf("monto")!!
        val cDesc = colOf("descripcion")
        val cCat = colOf("categoria")
        val cMoneda = colOf("moneda")
        val cMedio = colOf("medio de pago", "medio")
        val cNotas = colOf("notas", "nota")

        val out = ArrayList<Expense>()
        val problems = ArrayList<String>()
        var nextId = 1L
        for ((rowNum, cells) in rows.drop(headerIdx + 1)) {
            if (cells.values.all { it.text.isBlank() }) continue
            val dateCell = cells[cFecha]
            val date = dateCell?.let { parseDate(it) }
            if (date == null) { problems.add("Fila $rowNum: fecha inválida o vacía"); continue }
            val amountCell = cells[cMonto]
            val amount = amountCell?.let {
                if (it.numeric) it.text.toBigDecimalOrNull()?.cents() else parseAmount(it.text)
            }
            if (amount == null) { problems.add("Fila $rowNum: monto inválido o vacío"); continue }
            val monedaText = cMoneda?.let { cells[it]?.text }.orEmpty()
            val currency = parseCurrency(monedaText)
            if (currency == null) { problems.add("Fila $rowNum: moneda \"$monedaText\" no reconocida (usá ARS o USD)"); continue }
            out.add(
                Expense(
                    id = nextId++,
                    date = date,
                    description = cDesc?.let { cells[it]?.text }.orEmpty().trim(),
                    category = cCat?.let { cells[it]?.text }.orEmpty().trim(),
                    amount = amount,
                    currency = currency,
                    paymentMethod = cMedio?.let { cells[it]?.text }.orEmpty().trim(),
                    notes = cNotas?.let { cells[it]?.text }.orEmpty().trim(),
                ),
            )
        }
        return ImportResult(out, problems)
    }

    private fun parseCurrency(raw: String): Currency? {
        val s = norm(raw).replace(".", "").replace(" ", "")
        return when (s) {
            "", "ars", "\$", "peso", "pesos", "arg" -> Currency.ARS
            "usd", "us\$", "u\$s", "u\$d", "dolar", "dolares", "us" -> Currency.USD
            else -> null
        }
    }

    private fun parseDate(c: Cell): LocalDate? {
        val t = c.text.trim()
        if (c.numeric) {
            if (!c.isDate) return null
            val serial = t.toBigDecimalOrNull() ?: return null
            return EXCEL_EPOCH.plusDays(serial.setScale(0, java.math.RoundingMode.FLOOR).toLong())
        }
        val datePart = t.substringBefore('T').substringBefore(' ')
        val p = datePart.split('/', '-', '.')
        if (p.size != 3) return null
        val n = p.map { it.toIntOrNull() ?: return null }
        return try {
            if (p[0].length == 4) LocalDate.of(n[0], n[1], n[2])
            else LocalDate.of(if (p[2].length <= 2) 2000 + n[2] else n[2], n[1], n[0])
        } catch (e: Exception) {
            null
        }
    }
}

object XlsxWriter {

    private const val HEADERS_COUNT = 7
    private val HEADERS = listOf("Fecha", "Descripción", "Categoría", "Monto", "Moneda", "Medio de pago", "Notas")
    private val WIDTHS = listOf(12, 32, 20, 14, 9, 16, 36)

    /** Escribe la hoja "Gastos" con las mismas columnas y formatos que la planilla (fecha dd/mm/yyyy, monto #,##0.00). */
    fun write(expenses: List<Expense>, output: OutputStream) {
        val sorted = expenses.sortedWith(compareBy<Expense> { it.date }.thenBy { it.id })
        ZipOutputStream(output).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", WORKBOOK)
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet(sorted))
        }
    }

    private fun sheet(list: List<Expense>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        WIDTHS.forEachIndexed { i, w -> sb.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        sb.append("</cols><sheetData>")
        sb.append("""<row r="1">""")
        HEADERS.forEachIndexed { i, h -> sb.append(text(ref(i, 1), h, 3)) }
        sb.append("</row>")
        list.forEachIndexed { idx, e ->
            val r = idx + 2
            sb.append("""<row r="$r">""")
            sb.append("""<c r="${ref(0, r)}" s="1"><v>${ChronoUnit.DAYS.between(EXCEL_EPOCH, e.date)}</v></c>""")
            sb.append(text(ref(1, r), e.description, 0))
            sb.append(text(ref(2, r), e.category, 0))
            sb.append("""<c r="${ref(3, r)}" s="2"><v>${e.amount.cents().toPlainString()}</v></c>""")
            sb.append(text(ref(4, r), e.currency.code, 0))
            sb.append(text(ref(5, r), e.paymentMethod, 0))
            sb.append(text(ref(6, r), e.notes, 0))
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        sb.append("""<autoFilter ref="A1:${ref(HEADERS_COUNT - 1, maxOf(1, list.size + 1))}"/>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun ref(col: Int, row: Int) = "${'A' + col}$row"

    private fun text(ref: String, value: String, style: Int): String {
        if (value.isEmpty()) return ""
        val s = if (style != 0) " s=\"$style\"" else ""
        return """<c r="$ref"$s t="inlineStr"><is><t xml:space="preserve">${escape(value)}</t></is></c>"""
    }

    private fun escape(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                ch.code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private const val HEAD = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""

    private const val CONTENT_TYPES = HEAD +
        """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
        """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
        """<Default Extension="xml" ContentType="application/xml"/>""" +
        """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
        """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
        """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
        """</Types>"""

    private const val ROOT_RELS = HEAD +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
        """</Relationships>"""

    private const val WORKBOOK = HEAD +
        """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
        """<sheets><sheet name="Gastos" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val WORKBOOK_RELS = HEAD +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
        """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""" +
        """</Relationships>"""

    // Estilos: 0 normal, 1 fecha dd/mm/yyyy, 2 monto #,##0.00, 3 encabezado en negrita.
    private const val STYLES = HEAD +
        """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
        """<numFmts count="1"><numFmt numFmtId="164" formatCode="dd/mm/yyyy"/></numFmts>""" +
        """<fonts count="2"><font><sz val="10"/><name val="Arial"/></font><font><b/><sz val="10"/><name val="Arial"/></font></fonts>""" +
        """<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>""" +
        """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
        """<cellXfs count="4">""" +
        """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
        """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
        """<xf numFmtId="4" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>""" +
        """<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>""" +
        """</cellXfs>""" +
        """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>""" +
        """</styleSheet>"""
}
