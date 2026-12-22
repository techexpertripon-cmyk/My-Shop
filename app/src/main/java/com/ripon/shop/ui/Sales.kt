package com.ripon.shop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.ripon.shop.core.*
import com.ripon.shop.data.AppPrefs
import com.ripon.shop.data.DocInput
import com.ripon.shop.data.newUid
import com.ripon.shop.util.printPdf
import com.ripon.shop.util.sharePdf
import kotlinx.coroutines.launch

@Composable
fun DocList(s: Snapshot, type: String, nav: NavHostController) {
    var query by remember { mutableStateOf("") }
    val names = s.parties.associate { it.id to it.name }
    val dues = s.docDues()
    val list = s.docs.filter { it.type == type && "${it.number} ${names[it.partyId].orEmpty()}".contains(query, true) }
    val sale = type == "SALE"
    Screen(if (sale) "বিক্রয় ও মেমো" else "মাল ক্রয়", addLabel = if (sale) "নতুন বিক্রয়" else "নতুন ক্রয়", onAdd = { nav.go("editor/$type/0") }) {
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("মেমো নম্বর বা নাম খুঁজুন") }) }
        empty(list.isEmpty())
        list.forEach { d ->
            item(d.id) {
                val due = dues[d.id] ?: 0
                Item(d.number, "${names[d.partyId] ?: "খুচরা"} • ${dateTimeText(d.time)}", money(d.total),
                    if (due > 0) "বাকি ${money(due)}" else "", d.voided) { nav.go("doc/${d.id}") }
            }
        }
    }
}

@Composable
fun DocEditor(vm: Vm, s: Snapshot, prefs: AppPrefs, type: String, id: Long, nav: NavHostController) {
    val sale = type == "SALE"
    val old = remember { s.docs.firstOrNull { it.id == id } }
    val oldPay = remember { s.payments.firstOrNull { it.docId == id && !it.voided } }
    val lines = remember { mutableStateListOf<Line>().apply { addAll(s.lines.filter { old != null && it.docId == id }) } }
    val uid = remember { old?.uid ?: newUid() }
    var partyId by remember { mutableStateOf(old?.partyId) }
    var time by remember { mutableStateOf(old?.time ?: System.currentTimeMillis()) }
    var discount by remember { mutableStateOf(if (old == null || old.discount == 0L) "" else plain(old.discount, 2)) }
    var full by remember { mutableStateOf(old == null || oldPay?.amount == old.total) }
    var paid by remember { mutableStateOf(oldPay?.let { plain(it.amount, 2) } ?: "") }
    var method by remember { mutableStateOf(oldPay?.method ?: prefs.method) }
    var note by remember { mutableStateOf(old?.note ?: "") }
    var payCost by remember { mutableStateOf(s.payments.any { it.expenseId == -id && id != 0L && !it.voided }) }
    var picker by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Pair<Int, Line>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val subtotal = lines.sumOf { times(it.qty, it.price) }
    val disc = parseMoney(discount.ifBlank { "0" })
    val total = subtotal - (disc ?: 0)
    val paidValue = if (full) total else parseMoney(paid.ifBlank { "0" })
    val partyType = if (sale) "C" else "S"
    val partyLabel = if (sale) "কাস্টমার" else "সাপ্লায়ার"

    androidx.activity.compose.BackHandler(lines.isNotEmpty()) { confirmExit = true }
    if (confirmExit) Confirm("সংরক্ষণ না করে বের হবেন?", { confirmExit = false }) { nav.popBackStack() }

    when (picker) {
        "product" -> Picker("পণ্য বাছাই", s.products.filter { it.active }, { it.name },
            { "স্টক ${qtyText(it.stock)} ${it.unit} • ${money(if (sale) it.sellPrice else it.buyPrice)} • ${it.code}" }, { picker = "" }) {
            editing = -1 to Line(productId = it.id, name = it.name, qty = 1000, price = if (sale) it.sellPrice else it.buyPrice, cost = it.buyPrice)
        }
        "service" -> Picker("সেবা বাছাই", Lists.services + "অন্য সেবা", { it }, { "" }, { picker = "" }) {
            editing = -1 to Line(name = if (it == "অন্য সেবা") "" else it, service = true, qty = 1000, price = 0)
        }
        "party" -> Picker("$partyLabel বাছাই", s.parties.filter { it.type == partyType && it.active }, { it.name },
            { "${it.phone} • বাকি ${money(s.due(it))}" }, { picker = "" }) { partyId = it.id }
        "newParty" -> PartyForm(vm, partyType, null) { picker = "" }
    }

    editing?.let { (index, line) ->
        val fields = listOfNotNull(
            if (line.service) Field("name", "সেবার নাম", line.name) else null,
            Field("qty", "পরিমাণ", plain(line.qty, 3), Input.NUMBER),
            Field("price", if (sale) "একক দর" else "একক ক্রয়মূল্য", if (line.price == 0L) "" else plain(line.price, 2), Input.NUMBER),
            if (line.service) Field("direct", "সরাসরি খরচ (মোট, ঐচ্ছিক)", if (line.directCost == 0L) "" else plain(line.directCost, 2), Input.NUMBER) else null,
        )
        FormDialog(line.name.ifBlank { "সেবা" }, fields, { editing = null }) { v ->
            val new = line.copy(name = if (line.service) v.getValue("name").trim() else line.name, qty = v.count("qty"),
                price = v.taka("price"), directCost = if (line.service) v.taka("direct") else 0)
            require(new.name.isNotBlank()) { "নাম দিন" }
            require(new.qty > 0) { "পরিমাণ দিন" }
            if (index < 0) { lines.add(new) } else { lines[index] = new }
        }
    }

    Screen(if (old != null) "${old.number} সম্পাদনা" else if (sale) "নতুন বিক্রয়" else "নতুন ক্রয়", back = { if (lines.isEmpty()) nav.popBackStack() else confirmExit = true }) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ picker = "party" }, Modifier.weight(1f)) { Text(s.parties.firstOrNull { it.id == partyId }?.name ?: "$partyLabel বাছাই") }
                TextButton({ picker = "newParty" }) { Text("+ নতুন") }
                if (partyId != null) TextButton({ partyId = null }) { Text("✕") }
            }
        }
        item { DateButton("তারিখ", day(time)) { time = withDate(time, it) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ picker = "product" }, Modifier.weight(1f)) { Text("+ পণ্য") }
                if (sale) Button({ picker = "service" }, Modifier.weight(1f)) { Text("+ সেবা") }
            }
        }
        empty(lines.isEmpty(), "পণ্য বা সেবা যোগ করুন")
        lines.forEachIndexed { i, l ->
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Item(l.name, "${qtyText(l.qty)} × ${money(l.price)}", money(times(l.qty, l.price))) { editing = i to l } }
                    TextButton({ lines.removeAt(i) }) { Text("✕") }
                }
            }
        }
        item { Text("উপমোট: ${money(subtotal)}") }
        item { NumberBox("ছাড় (টাকা)", discount) { discount = it } }
        item { Text("মোট: ${money(total)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(full, { full = it }); Text("  পুরো টাকা পরিশোধ")
            }
        }
        if (!full) {
            item { NumberBox("পরিশোধিত টাকা", paid) { paid = it } }
            item { Text("বাকি: ${money(total - (paidValue ?: 0))}", color = MaterialTheme.colorScheme.error) }
        }
        item { Choice("পেমেন্ট মাধ্যম", Lists.methods, method) { method = it } }
        if (sale && lines.any { it.directCost > 0 }) item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(payCost, { payCost = it }); Text("সরাসরি খরচ এখন পরিশোধ করেছি") }
                Text("এই খরচ আবার 'খরচ' তালিকায় লিখবেন না।", style = MaterialTheme.typography.bodySmall)
            }
        }
        item { OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("নোট") }) }
        item {
            Button(enabled = !busy && lines.isNotEmpty(), modifier = Modifier.fillMaxWidth(), onClick = {
                if (disc == null || paidValue == null) {
                    vm.message.value = "টাকার পরিমাণ সঠিক নয়"
                } else {
                busy = true
                scope.launch {
                    try {
                        val saved = vm.saveDoc(DocInput(id, uid, type, partyId, time, lines.toList(), disc, paidValue, method, note, payCost))
                        nav.popBackStack()
                        if (id == 0L && saved > 0) nav.go("doc/$saved")
                    } catch (e: Exception) { vm.message.value = e.message; busy = false }
                }
                }
            }) { Text("সংরক্ষণ করুন") }
        }
    }
}

@Composable
fun NumberBox(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

fun Snapshot.invoice(doc: Doc): Table {
    val party = parties.firstOrNull { it.id == doc.partyId }
    val due = docDues()[doc.id] ?: 0
    val method = payments.firstOrNull { it.docId == doc.id && !it.voided }?.method
    return Table(
        "${if (doc.type == "SALE") "ক্যাশ মেমো" else "ক্রয় ভাউচার"}: ${doc.number}\n${dateTimeText(doc.time)}\n" +
            (party?.let { "${it.name}  ${bn(it.phone)}\n${it.address}" } ?: "খুচরা কাস্টমার"),
        listOf("বিবরণ", "পরিমাণ", "দর", "টাকা"),
        lines.filter { it.docId == doc.id }.map { listOf(it.name, Qty(it.qty), Money(it.price), Money(it.amount)) },
        listOfNotNull("উপমোট" to Money(doc.subtotal), "ছাড়" to Money(doc.discount), "মোট" to Money(doc.total),
            "পরিশোধিত" to Money(doc.total - due), "বাকি" to Money(due), method?.let { "মাধ্যম" to methodName(it) }),
    )
}

@Composable
fun DocDetail(vm: Vm, s: Snapshot, prefs: AppPrefs, id: Long, nav: NavHostController) {
    val doc = s.docs.firstOrNull { it.id == id } ?: return
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val table = s.invoice(doc)
    if (confirm) Confirm("${doc.number} বাতিল করবেন? স্টক ফিরে যাবে এবং এই মেমোতে নেওয়া টাকা ক্যাশ থেকে বাদ যাবে। রেকর্ড ইতিহাসে থাকবে।", { confirm = false }) {
        vm.act("মেমো বাতিল হয়েছে") { vm.repo.voidDoc(id) }
    }
    Screen(doc.number, back = { nav.popBackStack() }) {
        item { Text(table.title) }
        if (doc.voided) item { Text("এই মেমো বাতিল করা হয়েছে", color = MaterialTheme.colorScheme.error) }
        table.rows.forEach { r -> item { Item("${r[0]}", "${r[1]} × ${r[2]}", "${r[3]}") } }
        table.summary.forEach { (k, v) -> item { Row { Text(k, Modifier.weight(1f)); Text("$v", fontWeight = FontWeight.Bold) } } }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val name = "${doc.number}.pdf"
                val footer = if (doc.type == "SALE") prefs.footer else ""
                Button({ vm.act { sharePdf(context, name, prefs, table, footer) } }) { Text("PDF শেয়ার") }
                Button({ vm.act { printPdf(context, name, prefs, table, footer) } }) { Text("প্রিন্ট") }
                if (!doc.voided) {
                    OutlinedButton({ nav.go("editor/${doc.type}/$id") }) { Text("সম্পাদনা") }
                    OutlinedButton({ confirm = true }) { Text("বাতিল/মুছুন") }
                }
            }
        }
    }
}
