package com.ripon.shop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.ripon.shop.core.*

private val reasons = mapOf("OPENING" to "প্রারম্ভিক স্টক", "SALE" to "বিক্রয়", "PURCHASE" to "ক্রয়", "IN" to "স্টক ইন",
    "OUT" to "স্টক আউট", "ADJUST" to "সমন্বয়", "REVERSAL" to "মেমো সংশোধন")

@Composable
fun ProductForm(vm: Vm, s: Snapshot, p: Product?, onClose: () -> Unit) {
    fun m(v: Long?) = if (v == null) "" else plain(v, 2)
    val suppliers = listOf("" to "নেই") + s.parties.filter { it.type == "S" && it.active }.map { it.id.toString() to it.name }
    val fields = listOfNotNull(
        Field("name", "পণ্যের নাম", p?.name ?: ""),
        Field("category", "ক্যাটাগরি", p?.category ?: Lists.productCategories.first(), Input.CHOICE, Lists.productCategories.map { it to it }),
        Field("unit", "একক", p?.unit ?: Lists.units.first(), Input.CHOICE, Lists.units.map { it to it }),
        Field("buy", "ক্রয়মূল্য", m(p?.buyPrice), Input.NUMBER),
        Field("sell", "বিক্রয়মূল্য", m(p?.sellPrice), Input.NUMBER),
        if (p == null) Field("stock", "বর্তমান স্টক", input = Input.NUMBER) else null,
        Field("min", "সর্বনিম্ন স্টক সতর্কতা", p?.let { plain(it.minStock, 3) } ?: "", Input.NUMBER),
        Field("supplier", "সাপ্লায়ার", p?.supplierId?.toString() ?: "", Input.CHOICE, suppliers),
        Field("code", "পণ্য কোড / বারকোড", p?.code ?: ""),
        dateField(p?.purchaseDate ?: System.currentTimeMillis()).copy(label = "ক্রয়ের তারিখ"),
    )
    FormDialog(if (p == null) "নতুন পণ্য" else "পণ্য সম্পাদনা", fields, onClose) { v ->
        vm.repo.saveProduct(Product(p?.id ?: 0, v.getValue("name").trim(), v.getValue("category"), v.getValue("unit"),
            v.taka("buy"), v.taka("sell"), if (p == null) v.count("stock") else p.stock, v.count("min"),
            v["supplier"]?.toLongOrNull(), v["code"].orEmpty().trim(), v.getValue("date").toLong()))
    }
}

@Composable
fun Stock(vm: Vm, s: Snapshot, nav: NavHostController) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var add by remember { mutableStateOf(false) }
    if (add) ProductForm(vm, s, null) { add = false }
    val list = s.products.filter { it.active && (category == "" || it.category == category) && "${it.name} ${it.code}".contains(query, true) }
    Screen("স্টক", addLabel = "পণ্য", onAdd = { add = true }) {
        item { Stat("স্টকের মোট মূল্য (ক্রয়দরে)", money(s.stockValue())) }
        item { OutlinedButton({ nav.go("docs/PURCHASE") }, Modifier.fillMaxWidth()) { Text("মাল ক্রয় ও ক্রয়ের ইতিহাস") } }
        item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("নাম বা বারকোড") }) }
        item { Choice("ক্যাটাগরি", listOf("" to "সব") + Lists.productCategories.map { it to it }, category) { category = it } }
        empty(list.isEmpty())
        list.forEach { p ->
            item(p.id) {
                Item(p.name, "${p.category} • ${money(p.sellPrice)}", "${qtyText(p.stock)} ${p.unit}",
                    if (p.stock <= p.minStock) "কম স্টক" else "") { nav.go("product/${p.id}") }
            }
        }
    }
}

@Composable
fun ProductDetail(vm: Vm, s: Snapshot, id: Long, back: () -> Unit) {
    val p = s.products.firstOrNull { it.id == id } ?: return
    var dialog by remember { mutableStateOf("") }
    when (dialog) {
        "edit" -> ProductForm(vm, s, p) { dialog = "" }
        "IN", "OUT" -> FormDialog(reasons.getValue(dialog), listOf(Field("qty", "পরিমাণ", input = Input.NUMBER), Field("note", "কারণ")), { dialog = "" }) { v ->
            val q = v.count("qty")
            vm.repo.moveStock(id, if (dialog == "IN") q else -q, dialog, v["note"].orEmpty())
        }
        "ADJUST" -> FormDialog("স্টক সমন্বয়", listOf(Field("qty", "গুনে পাওয়া প্রকৃত স্টক", input = Input.NUMBER), Field("note", "কারণ")), { dialog = "" }) { v ->
            require(!v["qty"].isNullOrBlank()) { "স্টক লিখুন" }
            vm.repo.moveStock(id, v.count("qty") - p.stock, "ADJUST", v["note"].orEmpty())
        }
        "delete" -> Confirm("${p.name} তালিকা থেকে মুছবেন?", { dialog = "" }) { vm.act("মুছে ফেলা হয়েছে") { vm.repo.hideProduct(id); back() } }
    }
    val soldIds = s.docs.filter { it.type == "SALE" && !it.voided }.mapTo(HashSet()) { it.id }
    val sold = s.lines.filter { it.productId == id && it.docId in soldIds }
    Screen(p.name, back = back) {
        item { Stat("বর্তমান স্টক", "${qtyText(p.stock)} ${p.unit}") }
        item { Text("ক্রয়মূল্য (গড়): ${money(p.buyPrice)}\nবিক্রয়মূল্য: ${money(p.sellPrice)}\nকোড: ${p.code}\nমোট বিক্রি: ${qtyText(sold.sumOf { it.qty })} ${p.unit}\nএই পণ্যে লাভ (ছাড়ের আগে): ${money(sold.sumOf { it.amount - times(it.qty, it.cost) })}") }
        if (p.active) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("edit" to "সম্পাদনা", "IN" to "স্টক ইন", "OUT" to "স্টক আউট", "ADJUST" to "সমন্বয়", "delete" to "মুছুন")
                    .forEach { (k, label) -> OutlinedButton({ dialog = k }) { Text(label) } }
            }
        }
        item { Text("স্টকের ইতিহাস") }
        s.moves.filter { it.productId == id }.forEach { m ->
            item { Item(reasons[m.reason] ?: m.reason, "${dateTimeText(m.time)} ${m.note}", (if (m.qty > 0) "+" else "") + qtyText(m.qty)) }
        }
    }
}
