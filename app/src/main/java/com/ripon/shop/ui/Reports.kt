package com.ripon.shop.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ripon.shop.core.*
import com.ripon.shop.data.AppPrefs
import com.ripon.shop.util.drawPdf
import com.ripon.shop.util.sharePdf
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
fun Reports(vm: Vm, s: Snapshot, prefs: AppPrefs, back: () -> Unit) {
    var type by remember { mutableStateOf(Report.SALES) }
    var from by remember { mutableStateOf(LocalDate.now()) }
    var to by remember { mutableStateOf(LocalDate.now()) }
    val context = LocalContext.current
    val table = remember(s, type, from, to) { s.report(type, Range(from, to)) }

    val pdf = rememberLauncherForActivityResult(CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.act("PDF সংরক্ষিত") { vm.write(uri) { drawPdf(prefs, table, "", it) } }
    }
    val xlsx = rememberLauncherForActivityResult(CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        if (uri != null) vm.act("Excel সংরক্ষিত") { vm.write(uri) { writeXlsx(table, it) } }
    }
    val csvFile = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.act("CSV সংরক্ষিত") { vm.write(uri) { it.write(csv(table.allRows()).toByteArray()) } }
    }
    val name = "${type.name.lowercase()}-$from-$to"

    Screen("রিপোর্ট", back = back) {
        item { Choice("রিপোর্ট", Report.entries.map { it.name to it.label }, type.name) { type = Report.valueOf(it) } }
        item {
            val now = LocalDate.now()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("আজ" to now, "সপ্তাহ" to now.with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY)),
                    "মাস" to now.withDayOfMonth(1), "বছর" to now.withDayOfYear(1))
                    .forEach { (label, start) -> FilterChip(from == start && to == now, { from = start; to = now }, { Text(label) }) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateButton("হতে", from, Modifier.weight(1f)) { from = it; if (to < it) to = it }
                DateButton("পর্যন্ত", to, Modifier.weight(1f)) { to = it; if (from > it) from = it }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ pdf.launch("$name.pdf") }) { Text("PDF") }
                Button({ xlsx.launch("$name.xlsx") }) { Text("Excel") }
                Button({ csvFile.launch("$name.csv") }) { Text("CSV") }
                OutlinedButton({ vm.act { sharePdf(context, "$name.pdf", prefs, table, "") } }) { Text("শেয়ার") }
            }
        }
        item { Text(table.title) }
        table.summary.forEach { (k, v) -> item { Item(k, end = "$v") } }
        empty(table.rows.isEmpty(), "এই সময়ে কোনো তথ্য নেই")
        table.rows.forEach { row ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        row.forEachIndexed { i, v -> if (v.toString().isNotEmpty()) Text("${table.headers[i]}: $v") }
                    }
                }
            }
        }
    }
}
