package com.ripon.shop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.ripon.shop.core.*
import com.ripon.shop.data.AppPrefs
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun Home(vm: Vm, s: Snapshot, prefs: AppPrefs, nav: NavHostController) {
    val today = LocalDate.now()
    val r = Range(today, today)
    val profit = s.profit(r)
    val moved = s.payments.filter { !it.voided && it.time in r && it.kind != Kind.TRANSFER && it.kind != Kind.OPENING }
    var moneyMode by remember { mutableStateOf<Boolean?>(null) }
    var addProduct by remember { mutableStateOf(false) }
    if (addProduct) ProductForm(vm, s, null) { addProduct = false }

    moneyMode?.let { incoming -> MoneyDialog(vm, s, prefs, incoming) { moneyMode = null } }

    val stats = listOf(
        Triple("আজকের মোট বিক্রয়", money(profit.sales), "docs/SALE"),
        Triple("আজকের মোট খরচ", money(profit.expense + profit.otherExpense), "expenses"),
        Triple("আজকের লাভ", money(profit.net), "reports"),
        Triple("আজকের ক্যাশ ইন", money(moved.filter { it.incoming }.sumOf { it.amount }), "cashbook"),
        Triple("আজকের ক্যাশ আউট", money(moved.filter { !it.incoming }.sumOf { it.amount }), "cashbook"),
        Triple("হাতে থাকা নগদ", money(s.balance("Cash")), "cashbook"),
        Triple("মোট বাকি পাওনা", money(s.totalDue("C")), "due/C"),
        Triple("মোট বাকি দেনা", money(s.totalDue("S")), "due/S"),
        Triple("মোট পণ্য", bn(s.products.count { it.active }.toString()), "stock"),
        Triple("কম স্টক পণ্য", bn(s.lowStock().size.toString()), "stock"),
    )
    val actions = listOf<Pair<String, () -> Unit>>(
        "নতুন বিক্রয়" to { nav.go("editor/SALE/0") },
        "নতুন খরচ" to { nav.go("expenses/new") },
        "পণ্য যোগ করুন" to { addProduct = true },
        "টাকা গ্রহণ" to { moneyMode = true },
        "টাকা প্রদান" to { moneyMode = false },
        "বাকি হিসাব" to { nav.go("due/C") },
        "রিপোর্ট" to { nav.go("reports") },
    )
    val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val months = (5 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
    val monthly = months.map { s.profit(Range(it.atDay(1), it.atEndOfMonth())) }
    val low = s.lowStock()
    val recent = s.payments.filter { !it.voided }.take(8)
    val names = s.parties.associate { it.id to it.name }

    Screen(prefs.shopName) {
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { (label, act) -> FilledTonalButton(act) { Text(label) } }
            }
        }
        stats.chunked(2).forEach { pair ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { (label, value, route) -> Stat(label, value, Modifier.weight(1f)) { nav.go(route) } }
                }
            }
        }
        item { BarChart("দৈনিক বিক্রয় (৭ দিন)", days.map { bn(it.dayOfMonth.toString()) }, listOf(days.map { s.profit(Range(it, it)).sales })) }
        item {
            BarChart("মাসিক আয় বনাম খরচ", months.map { bn("${it.monthValue}/${it.year % 100}") },
                listOf(monthly.map { it.sales + it.otherIncome }, monthly.map { it.expense + it.otherExpense }),
                listOf("আয় (বিক্রয় + অন্যান্য)", "খরচ"))
        }
        if (low.isNotEmpty()) {
            item { Text("কম স্টক", fontWeight = FontWeight.Bold) }
            low.take(5).forEach { p -> item { Item(p.name, p.category, "${qtyText(p.stock)} ${p.unit}") { nav.go("product/${p.id}") } } }
        }
        item { Text("সাম্প্রতিক লেনদেন", fontWeight = FontWeight.Bold) }
        empty(recent.isEmpty(), "কোনো লেনদেন নেই। হাতে থাকা টাকা যোগ করতে হিসাব → ক্যাশবুক → প্রারম্ভিক জমা।")
        recent.forEach { p ->
            item {
                Item(Kind.label[p.kind] ?: p.kind, "${dateTimeText(p.time)} • ${names[p.partyId] ?: p.note}",
                    (if (p.incoming) "+ " else "− ") + money(p.amount), "")
            }
        }
    }
}

/** টাকা গ্রহণ / প্রদান */
@Composable
fun MoneyDialog(vm: Vm, s: Snapshot, prefs: AppPrefs, incoming: Boolean, partyId: Long? = null, onClose: () -> Unit) {
    val uid = remember { com.ripon.shop.data.newUid() }
    val dueKind = if (incoming) Kind.COLLECTION else Kind.SUPPLIER_PAY
    val kinds = if (incoming) listOf(Kind.COLLECTION, Kind.OTHER_INCOME, Kind.OWNER_IN, Kind.OPENING)
    else listOf(Kind.SUPPLIER_PAY, Kind.OTHER_EXPENSE, Kind.OWNER_OUT)
    val parties = s.parties.filter { it.type == (if (incoming) "C" else "S") && (s.due(it) > 0 || it.id == partyId) }
    val fields = listOfNotNull(
        if (partyId == null) Field("kind", "ধরন", dueKind, Input.CHOICE, kinds.map { it to Kind.label.getValue(it) }) else null,
        if (partyId == null) Field("party", if (incoming) "কাস্টমার" else "সাপ্লায়ার", input = Input.CHOICE,
            options = parties.map { it.id.toString() to "${it.name} — ${money(s.due(it))}" }, show = { it["kind"] == dueKind }) else null,
        Field("amount", "টাকা", input = Input.NUMBER),
        Field("method", "মাধ্যম", prefs.method, Input.CHOICE, Lists.methods),
        dateField(),
        Field("note", "নোট"),
    )
    FormDialog(if (incoming) "টাকা গ্রহণ" else "টাকা প্রদান", fields, onClose) { v ->
        val kind = if (partyId != null) dueKind else v.getValue("kind")
        val party = if (kind == dueKind) partyId ?: v["party"]?.toLongOrNull() ?: error("নাম বাছাই করুন") else null
        val max = party?.let { id -> s.parties.firstOrNull { it.id == id }?.let { s.due(it) } }
        vm.repo.addPayment(uid, kind, party, v.taka("amount"), v.getValue("method"), v.getValue("date").toLong(), v["note"].orEmpty(), max)
    }
}
