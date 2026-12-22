package com.ripon.shop.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.navigation.NavHostController
import com.ripon.shop.core.*
import com.ripon.shop.data.AppPrefs
import com.ripon.shop.data.newUid
import com.ripon.shop.util.saveImage
import com.ripon.shop.util.sharePdf
import java.time.LocalDate

@Composable
fun Accounts(s: Snapshot, nav: NavHostController) {
    Screen("হিসাব") {
        listOf(
            Triple("নগদ হিসাব (ক্যাশবুক)", money(s.balance("Cash")), "cashbook"),
            Triple("খরচের হিসাব", "", "expenses"),
            Triple("কাস্টমার পাওনা", money(s.totalDue("C")), "due/C"),
            Triple("সাপ্লায়ার দেনা", money(s.totalDue("S")), "due/S"),
            Triple("সকল কাস্টমার", "", "parties/C"),
            Triple("সকল সাপ্লায়ার", "", "parties/S"),
            Triple("মাল ক্রয়", "", "docs/PURCHASE"),
            Triple("রিপোর্ট ও বিশ্লেষণ", "", "reports"),
        ).forEach { (title, value, route) -> item { Item(title, end = value.ifEmpty { "›" }) { nav.go(route) } } }
    }
}

@Composable
fun Cashbook(vm: Vm, s: Snapshot, prefs: AppPrefs, back: () -> Unit) {
    var from by remember { mutableStateOf(LocalDate.now()) }
    var to by remember { mutableStateOf(LocalDate.now()) }
    var method by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    var voiding by remember { mutableStateOf<Payment?>(null) }
    when (dialog) {
        "in" -> MoneyDialog(vm, s, prefs, true) { dialog = "" }
        "out" -> MoneyDialog(vm, s, prefs, false) { dialog = "" }
        "move" -> {
            val uid = remember { newUid() }
            FormDialog("টাকা স্থানান্তর", listOf(
                Field("from", "কোথা থেকে", "bKash", Input.CHOICE, Lists.methods),
                Field("to", "কোথায়", "Cash", Input.CHOICE, Lists.methods),
                Field("amount", "টাকা", input = Input.NUMBER), dateField(),
            ), { dialog = "" }) { v -> vm.repo.transfer(uid, v.getValue("from"), v.getValue("to"), v.taka("amount"), v.getValue("date").toLong()) }
        }
    }
    voiding?.let { p ->
        Confirm("${Kind.label[p.kind]} ${money(p.amount)} বাতিল করবেন?", { voiding = null }) { vm.act("বাতিল হয়েছে") { vm.repo.voidPayment(p.id) } }
    }
    val r = Range(from, to)
    val m = method.ifEmpty { null }
    val c = s.cash(r, m)
    val list = s.payments.filter { it.time in r && (m == null || it.method == m) }
    val names = s.parties.associate { it.id to it.name }
    Screen("ক্যাশবুক", back = back) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ dialog = "in" }) { Text("টাকা গ্রহণ / প্রারম্ভিক জমা") }
                Button({ dialog = "out" }) { Text("টাকা প্রদান") }
                OutlinedButton({ dialog = "move" }) { Text("স্থানান্তর") }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateButton("হতে", from, Modifier.weight(1f)) { from = it; if (to < it) to = it }
                DateButton("পর্যন্ত", to, Modifier.weight(1f)) { to = it; if (from > it) from = it }
            }
        }
        item { Choice("মাধ্যম", listOf("" to "সব মাধ্যম") + Lists.methods, method) { method = it } }
        item { Item("প্রারম্ভিক ব্যালেন্স", end = money(c.opening)) }
        item { Item("মোট ক্যাশ ইন", end = money(c.cashIn)) }
        item { Item("মোট ক্যাশ আউট", end = money(c.cashOut)) }
        item { Item("সমাপনী ব্যালেন্স", end = money(c.closing)) }
        empty(list.isEmpty())
        list.forEach { p ->
            item(p.id) {
                val manual = !p.voided && p.docId == null && p.expenseId == null
                Item(Kind.label[p.kind] ?: p.kind, "${dateTimeText(p.time)} • ${methodName(p.method)} • ${names[p.partyId] ?: p.note}",
                    (if (p.incoming) "+ " else "− ") + money(p.amount), struck = p.voided,
                    onClick = if (manual) ({ voiding = p }) else null)
            }
        }
    }
}

@Composable
fun Expenses(vm: Vm, s: Snapshot, prefs: AppPrefs, startAdd: Boolean, back: () -> Unit) {
    var editing by remember { mutableStateOf<Expense?>(null) }
    var add by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(startAdd) }
    var viewing by remember { mutableStateOf<Expense?>(null) }
    val context = LocalContext.current

    if (add || editing != null) {
        val e = editing
        val uid = remember { e?.uid ?: newUid() }
        var receipt by remember { mutableStateOf(e?.receipt ?: "") }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) vm.act("রসিদ যুক্ত হয়েছে") { receipt = saveImage(context, uri) }
        }
        var askReceipt by remember { mutableStateOf(true) }
        if (askReceipt) AlertDialog(
            onDismissRequest = { add = false; editing = null },
            title = { Text("রসিদের ছবি (ঐচ্ছিক)") },
            text = { Text(if (receipt.isEmpty()) "কোনো ছবি যুক্ত নেই" else "ছবি যুক্ত আছে") },
            confirmButton = { Button({ askReceipt = false }) { Text("পরবর্তী") } },
            dismissButton = { TextButton({ pick.launch("image/*") }) { Text("ছবি বাছুন") } },
        ) else FormDialog(if (e == null) "নতুন খরচ" else "খরচ সম্পাদনা", listOf(
            Field("title", "খরচের বিবরণ", e?.title ?: ""),
            Field("amount", "টাকা", e?.let { plain(it.amount, 2) } ?: "", Input.NUMBER),
            Field("category", "ধরন", e?.category ?: Lists.expenseCategories.last(), Input.CHOICE, Lists.expenseCategories.map { it to it }),
            dateField(e?.time ?: System.currentTimeMillis()),
            Field("method", "পেমেন্ট মাধ্যম", e?.method ?: prefs.method, Input.CHOICE, Lists.methods),
            Field("description", "বিস্তারিত", e?.description ?: ""),
        ), { add = false; editing = null }) { v ->
            vm.repo.saveExpense(Expense(e?.id ?: 0, uid, v.getValue("title"), v.taka("amount"), v.getValue("category"),
                v.getValue("date").toLong(), v.getValue("method"), v["description"].orEmpty(), receipt))
        }
    }

    viewing?.let { e ->
        var confirm by remember { mutableStateOf(false) }
        if (confirm) Confirm("এই খরচ বাতিল করবেন?", { confirm = false }) { viewing = null; vm.act("খরচ বাতিল হয়েছে") { vm.repo.voidExpense(e.id) } }
        Dialog({ viewing = null }) {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${e.title}\n${money(e.amount)} • ${e.category}\n${dateTimeText(e.time)} • ${methodName(e.method)}\n${e.description}")
                    val image = remember(e.receipt) { if (e.receipt.isEmpty()) null else BitmapFactory.decodeFile(e.receipt)?.asImageBitmap() }
                    if (image != null) Image(image, "রসিদ", Modifier.fillMaxWidth().heightIn(max = 360.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ editing = e; viewing = null }) { Text("সম্পাদনা") }
                        OutlinedButton({ confirm = true }) { Text("বাতিল") }
                        TextButton({ viewing = null }) { Text("বন্ধ") }
                    }
                }
            }
        }
    }

    Screen("খরচ", back = back, addLabel = "নতুন খরচ", onAdd = { add = true }) {
        empty(s.expenses.isEmpty())
        s.expenses.forEach { e ->
            item(e.id) {
                Item(e.title, "${e.category} • ${dateText(e.time)}", money(e.amount), struck = e.voided,
                    onClick = if (e.voided) null else ({ viewing = e }))
            }
        }
    }
}

@Composable
fun PartyForm(vm: Vm, type: String, p: Party?, onClose: () -> Unit) {
    FormDialog(if (type == "C") "কাস্টমার" else "সাপ্লায়ার", listOf(
        Field("name", "নাম", p?.name ?: ""),
        Field("phone", "মোবাইল নম্বর", p?.phone ?: "", Input.PHONE),
        Field("address", "ঠিকানা", p?.address ?: ""),
        Field("opening", "আগের বাকি (অ্যাপ চালুর আগের)", p?.let { plain(it.opening, 2) } ?: "", Input.NUMBER),
    ), onClose) { v ->
        vm.repo.saveParty(Party(p?.id ?: 0, type, v.getValue("name").trim(), en(v["phone"].orEmpty()), v["address"].orEmpty(),
            v.taka("opening"), true, p?.createdAt ?: 0))
    }
}

@Composable
fun Parties(vm: Vm, s: Snapshot, type: String, dueOnly: Boolean, nav: NavHostController) {
    var add by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    if (add) PartyForm(vm, type, null) { add = false }
    val list = s.parties.filter { it.type == type && it.active && "${it.name} ${it.phone}".contains(query, true) }
        .map { it to s.due(it) }.filter { !dueOnly || it.second > 0 }
    val who = if (type == "C") "কাস্টমার" else "সাপ্লায়ার"
    Screen(if (!dueOnly) who else if (type == "C") "কাস্টমার পাওনা" else "সাপ্লায়ার দেনা", back = { nav.popBackStack() }, addLabel = who, onAdd = { add = true }) {
        if (dueOnly) item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(type == "C", { nav.popBackStack(); nav.go("due/C") }, { Text("পাওনা (কাস্টমার)") })
                FilterChip(type == "S", { nav.popBackStack(); nav.go("due/S") }, { Text("দেনা (সাপ্লায়ার)") })
            }
        }
        if (dueOnly) item { Stat(if (type == "C") "মোট পাওনা" else "মোট দেনা", money(s.totalDue(type))) }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("নাম বা মোবাইল") }) }
        empty(list.isEmpty())
        list.forEach { (p, due) ->
            item(p.id) { Item(p.name, bn(p.phone), money(kotlin.math.abs(due)), if (due < 0) "অগ্রিম" else if (due > 0) "বাকি" else "") { nav.go("party/${p.id}") } }
        }
    }
}

fun Snapshot.ledger(p: Party): Table {
    val type = if (p.type == "C") "SALE" else "PURCHASE"
    // (সময়, বিবরণ, বিল, পরিশোধ)
    val entries = docs.filter { it.partyId == p.id && it.type == type && !it.voided }.map { Entry(it.time, it.number, it.total, 0) } +
        payments.filter { it.partyId == p.id && !it.voided && it.incoming == (p.type == "C") }
            .map { Entry(it.time, "${Kind.label[it.kind]} (${methodName(it.method)})", 0, it.amount) }
    var balance = p.opening
    val rows = entries.sortedWith(compareBy({ it.time }, { it.paid })).map {
        balance += it.bill - it.paid
        listOf<Any>(dateText(it.time), it.text, Money(it.bill), Money(it.paid), Money(balance))
    }
    return Table("খতিয়ান: ${p.name} ${bn(p.phone)}", listOf("তারিখ", "বিবরণ", "বিল", "পরিশোধ", "বাকি"), rows, listOf(
        "আগের বাকি" to Money(p.opening), (if (p.type == "C") "মোট কেনাকাটা" else "মোট ক্রয়") to Money(entries.sumOf { it.bill }),
        "মোট পরিশোধ" to Money(entries.sumOf { it.paid }), "বর্তমান বাকি" to Money(balance)))
}
private data class Entry(val time: Long, val text: String, val bill: Long, val paid: Long)

@Composable
fun PartyLedger(vm: Vm, s: Snapshot, prefs: AppPrefs, id: Long, nav: NavHostController) {
    val p = s.parties.firstOrNull { it.id == id } ?: return
    val context = LocalContext.current
    var dialog by remember { mutableStateOf("") }
    val due = s.due(p)
    when (dialog) {
        "pay" -> MoneyDialog(vm, s, prefs, p.type == "C", p.id) { dialog = "" }
        "edit" -> PartyForm(vm, p.type, p) { dialog = "" }
        "delete" -> Confirm("${p.name}-কে তালিকা থেকে মুছবেন?", { dialog = "" }) { vm.act("মুছে ফেলা হয়েছে") { vm.repo.hideParty(id, due); nav.popBackStack() } }
    }
    val table = s.ledger(p)
    val docs = s.docs.filter { it.partyId == id }
    Screen(p.name, back = { nav.popBackStack() }) {
        item { Text("${bn(p.phone)}\n${p.address}") }
        item { Stat(if (p.type == "C") "পাওনা" else "দেনা", money(due)) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (due > 0) Button({ dialog = "pay" }) { Text(if (p.type == "C") "টাকা গ্রহণ" else "টাকা প্রদান") }
                OutlinedButton({ vm.act { sharePdf(context, "ledger-$id.pdf", prefs, table, "") } }) { Text("খতিয়ান PDF") }
                OutlinedButton({ dialog = "edit" }) { Text("সম্পাদনা") }
                OutlinedButton({ dialog = "delete" }) { Text("মুছুন") }
            }
        }
        table.summary.forEach { (k, v) -> item { Item(k, end = "$v") } }
        item { Text("লেনদেন") }
        table.rows.asReversed().forEach { r -> item { Item("${r[1]}", "${r[0]} • বিল ${r[2]} • পরিশোধ ${r[3]}", "${r[4]}") } }
        item { Text(if (p.type == "C") "আগের মেমো" else "ক্রয় ভাউচার") }
        docs.forEach { d -> item { Item(d.number, dateText(d.time), money(d.total), struck = d.voided) { nav.go("doc/${d.id}") } } }
        if (p.type == "S") {
            val ids = docs.filter { !it.voided }.mapTo(HashSet()) { it.id }
            item { Text("ক্রয়কৃত পণ্য") }
            s.lines.filter { it.docId in ids }.groupBy { it.name }.forEach { (name, l) ->
                item { Item(name, "পরিমাণ ${qtyText(l.sumOf { it.qty })}", money(l.sumOf { it.amount })) }
            }
        }
    }
}
