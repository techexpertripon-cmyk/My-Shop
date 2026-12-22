package com.ripon.shop.core

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun raw(v: Any) = when (v) {
    is Money -> plain(v.poisha, 2)
    is Qty -> plain(v.milli, 3)
    else -> v.toString()
}

/** ='..' দিয়ে শুরু হওয়া লেখা যেন Excel-এ ফর্মুলা না হয় */
private fun safe(s: String) = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s

fun csv(rows: List<List<Any>>): String = "\uFEFF" + rows.joinToString("\r\n") { row ->
    row.joinToString(",") { v ->
        val s = if (v is Money || v is Qty) raw(v) else safe(v.toString())
        if (s.any { it in ",\"\r\n" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
}

fun parseCsv(text: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var i = 0
    val t = text.removePrefix("\uFEFF")
    fun endCell() { row.add(cell.toString()); cell.clear() }
    fun endRow() { endCell(); if (row.any { it.isNotBlank() }) rows.add(row); row = mutableListOf() }
    while (i < t.length) {
        val c = t[i]
        if (quoted) {
            if (c == '"' && t.getOrNull(i + 1) == '"') { cell.append('"'); i++ }
            else if (c == '"') quoted = false
            else cell.append(c)
        } else when (c) {
            '"' -> quoted = true
            ',' -> endCell()
            '\n' -> endRow()
            '\r' -> {}
            else -> cell.append(c)
        }
        i++
    }
    if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
    return rows
}

fun Table.allRows(): List<List<Any>> =
    listOf<List<Any>>(headers) + rows + summary.map { listOf<Any>(it.first, it.second) }

private fun esc(s: String) = s.filter { it >= ' ' || it == '\n' || it == '\t' }
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun column(i: Int): String = if (i < 26) "${'A' + i}" else column(i / 26 - 1) + column(i % 26)

/** বাইরের লাইব্রেরি ছাড়া ন্যূনতম .xlsx */
fun writeXlsx(table: Table, out: OutputStream) {
    val sheet = StringBuilder("""<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols><col min="1" max="8" width="22" customWidth="1"/></cols><sheetData>""")
    (listOf<List<Any>>(listOf(table.title)) + table.allRows()).forEachIndexed { r, row ->
        sheet.append("<row r=\"${r + 1}\">")
        row.forEachIndexed { c, v ->
            val ref = column(c) + (r + 1)
            if (v is Money || v is Qty) sheet.append("<c r=\"$ref\"><v>${raw(v)}</v></c>")
            else sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v.toString())}</t></is></c>")
        }
        sheet.append("</row>")
    }
    sheet.append("</sheetData></worksheet>")
    val head = """<?xml version="1.0" encoding="UTF-8"?>"""
    val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    val pkg = "http://schemas.openxmlformats.org/package/2006"
    val files = mapOf(
        "[Content_Types].xml" to """$head<Types xmlns="$pkg/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""",
        "_rels/.rels" to """$head<Relationships xmlns="$pkg/relationships"><Relationship Id="rId1" Type="$rel/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
        "xl/workbook.xml" to """$head<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="$rel"><sheets><sheet name="Report" sheetId="1" r:id="rId1"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """$head<Relationships xmlns="$pkg/relationships"><Relationship Id="rId1" Type="$rel/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
        "xl/worksheets/sheet1.xml" to sheet.toString(),
    )
    ZipOutputStream(out).use { zip ->
        files.forEach { (name, body) -> zip.putNextEntry(ZipEntry(name)); zip.write(body.toByteArray()); zip.closeEntry() }
    }
}
