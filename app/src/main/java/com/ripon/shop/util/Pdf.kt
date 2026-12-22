package com.ripon.shop.util

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.ripon.shop.core.Table
import com.ripon.shop.core.bn
import com.ripon.shop.data.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/** A4; বাংলা যুক্তাক্ষর Android নিজেই সাজায়। */
fun drawPdf(prefs: AppPrefs, table: Table, footer: String, out: OutputStream) {
    val pdf = PdfDocument()
    val width = 595; val height = 842; val margin = 36f
    val content = width - 2 * margin
    fun paint(size: Float, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; color = Color.BLACK
    }
    var number = 1
    var page = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, number).create())
    var y = margin

    fun layout(text: String, p: TextPaint, w: Float) = StaticLayout.Builder.obtain(text, 0, text.length, p, w.toInt()).build()
    fun row(cells: List<String>, p: TextPaint) {
        // প্রথমটি ছাড়া সব কলাম সমান; বর্ণনার কলাম একটু চওড়া
        val weights = cells.indices.map { if (cells.size > 1 && it == if (cells.size >= 5) 1 else 0) 2f else 1f }
        val unit = content / weights.sum()
        val layouts = cells.mapIndexed { i, c -> layout(c, p, weights[i] * unit - 6) }
        val h = layouts.maxOf { it.height } + 6f
        if (y + h > height - margin) {
            pdf.finishPage(page); number++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, number).create()); y = margin
        }
        var x = margin
        layouts.forEachIndexed { i, l ->
            page.canvas.save(); page.canvas.translate(x, y); l.draw(page.canvas); page.canvas.restore()
            x += weights[i] * unit
        }
        y += h
    }
    fun rule() { page.canvas.drawLine(margin, y - 2, width - margin, y - 2, paint(1f)); y += 4 }

    if (prefs.logo.isNotEmpty()) BitmapFactory.decodeFile(prefs.logo)?.let {
        val scale = minOf(56f / it.width, 56f / it.height)
        page.canvas.drawBitmap(it, null, RectF(width - margin - it.width * scale, margin, width - margin, margin + it.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    row(listOf(prefs.shopName), paint(17f, true))
    row(listOf(listOf(prefs.address, bn(prefs.phone)).filter { it.isNotBlank() }.joinToString("\n")), paint(10f))
    rule()
    row(listOf(table.title), paint(11f, true))
    row(table.headers, paint(10f, true))
    rule()
    table.rows.forEach { r -> row(r.map { it.toString() }, paint(9.5f)) }
    rule()
    table.summary.forEach { row(listOf(it.first, it.second.toString()), paint(11f, true)) }
    if (footer.isNotBlank()) { y += 16; row(listOf(footer), paint(10f)) }
    pdf.finishPage(page)
    pdf.writeTo(out)
    pdf.close()
}

private suspend fun cachePdf(context: Context, name: String, prefs: AppPrefs, table: Table, footer: String): File = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
    File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_")).also { f -> f.outputStream().use { drawPdf(prefs, table, footer, it) } }
}

suspend fun sharePdf(context: Context, name: String, prefs: AppPrefs, table: Table, footer: String) {
    val file = cachePdf(context, name, prefs, table, footer)
    val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "শেয়ার করুন"))
}

suspend fun printPdf(context: Context, name: String, prefs: AppPrefs, table: Table, footer: String) {
    val file = cachePdf(context, name, prefs, table, footer)
    val adapter = object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) callback.onLayoutCancelled()
            else callback.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
        }
        override fun onWrite(pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
            try {
                file.inputStream().use { input -> java.io.FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) { callback.onWriteFailed(e.message) }
        }
    }
    (context.getSystemService(Context.PRINT_SERVICE) as PrintManager).print(name, adapter, null)
}
