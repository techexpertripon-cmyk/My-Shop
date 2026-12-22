package com.ripon.shop.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ripon.shop.core.*
import com.ripon.shop.data.AppPrefs
import com.ripon.shop.util.saveImage
import java.time.LocalDate

private fun Snapshot.partyRows(type: String): List<List<Any>> =
    listOf<List<Any>>(listOf("name", "phone", "address", "openingDue")) +
        // openingDue কলামে বর্তমান বাকি, যেন নতুন জায়গায় আমদানি করলে বাকি ঠিক থাকে
        parties.filter { it.type == type && it.active }.map { listOf(it.name, it.phone, it.address, Money(maxOf(due(it), 0))) }

@Composable
fun SettingsScreen(vm: Vm, s: Snapshot, prefs: AppPrefs) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var exporting by remember { mutableStateOf("products") }
    var importing by remember { mutableStateOf("products") }

    fun save(p: AppPrefs) = vm.act { vm.savePrefs(p) }

    val logo = rememberLauncherForActivityResult(GetContent()) { uri ->
        if (uri != null) vm.act("লোগো যুক্ত হয়েছে") { vm.savePrefs(prefs.copy(logo = saveImage(context, uri))) }
    }
    val backupOut = rememberLauncherForActivityResult(CreateDocument("application/json")) { if (it != null) vm.exportBackup(it) }
    val backupIn = rememberLauncherForActivityResult(OpenDocument()) { restoreUri = it }
    val csvOut = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.act("CSV সংরক্ষিত") {
            val rows: List<List<Any>> = if (exporting == "products")
                listOf<List<Any>>(listOf("name", "category", "unit", "buyPrice", "sellPrice", "stock", "minStock", "code")) +
                    s.products.filter { it.active }.map { listOf(it.name, it.category, it.unit, Money(it.buyPrice), Money(it.sellPrice), Qty(it.stock), Qty(it.minStock), it.code) }
            else s.partyRows(exporting)
            vm.write(uri) { it.write(csv(rows).toByteArray()) }
        }
    }
    val csvIn = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) vm.act {
            val rows = parseCsv(vm.read(uri))
            val n = if (importing == "products") vm.repo.importProducts(rows, s.products) else vm.repo.importParties(rows, importing, s.parties)
            vm.message.value = "${bn(n.toString())}টি যোগ হয়েছে"
        }
    }

    when (dialog) {
        "shop" -> FormDialog("দোকান ও মেমো", listOf(
            Field("name", "দোকানের নাম", prefs.shopName), Field("address", "ঠিকানা", prefs.address),
            Field("phone", "মোবাইল", prefs.phone, Input.PHONE), Field("prefix", "মেমো নম্বরের শুরু", prefs.prefix),
            Field("footer", "মেমোর নিচের লেখা", prefs.footer),
        ), { dialog = "" }) { v ->
            vm.savePrefs(prefs.copy(shopName = v.getValue("name"), address = v.getValue("address"), phone = v.getValue("phone"),
                prefix = v.getValue("prefix").ifBlank { "INV" }, footer = v.getValue("footer")))
        }
        "undo" -> Confirm("সর্বশেষ পুনরুদ্ধার/রিসেটের আগের ডাটা ফিরিয়ে আনবেন?", { dialog = "" }) { vm.undoRestore() }
        "reset" -> FormDialog("সব ডাটা মুছুন", listOf(Field("word", "নিশ্চিত করতে লিখুন: মুছুন")), { dialog = "" }) { v ->
            require(v["word"]?.trim() == "মুছুন") { "'মুছুন' লিখুন" }
            vm.reset()
        }
    }
    restoreUri?.let { uri ->
        Confirm("বর্তমান সব ডাটা ব্যাকআপ ফাইলের ডাটা দিয়ে বদলে যাবে। চালিয়ে যাবেন?", { restoreUri = null }) { vm.restore(uri) }
    }

    Screen("সেটিংস") {
        item { Item(prefs.shopName, "${prefs.address}\n${bn(prefs.phone)}", "সম্পাদনা") { dialog = "shop" } }
        item { OutlinedButton({ logo.launch("image/*") }, Modifier.fillMaxWidth()) { Text(if (prefs.logo.isEmpty()) "দোকানের লোগো যোগ করুন" else "লোগো বদলান") } }
        item { Text("মুদ্রা: বাংলাদেশি টাকা (৳) • ভাষা: বাংলা") }
        item { Choice("থিম", listOf("system" to "ফোনের মতো", "light" to "লাইট", "dark" to "ডার্ক"), prefs.theme) { save(prefs.copy(theme = it)) } }
        item { Choice("ডিফল্ট পেমেন্ট", Lists.methods, prefs.method) { save(prefs.copy(method = it)) } }
        item { Text("ব্যাকআপ") }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ব্যাকআপ রিমাইন্ডার", Modifier.weight(1f)); Switch(prefs.reminder, { save(prefs.copy(reminder = it)) })
            }
        }
        item { Choice("কত দিন পর", listOf(1, 3, 7, 30).map { it.toString() to "${bn(it.toString())} দিন" }, prefs.reminderDays.toString()) { save(prefs.copy(reminderDays = it.toInt())) } }
        item { Text("শেষ ব্যাকআপ: " + if (prefs.lastBackup == 0L) "কখনো নয়" else dateTimeText(prefs.lastBackup)) }
        item { Button({ backupOut.launch("ripon-shop-${LocalDate.now()}.json") }, Modifier.fillMaxWidth()) { Text("ব্যাকআপ নিন (JSON)") } }
        item { OutlinedButton({ backupIn.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text("ব্যাকআপ থেকে পুনরুদ্ধার") } }
        item { OutlinedButton({ dialog = "undo" }, Modifier.fillMaxWidth()) { Text("আগের অবস্থায় ফিরুন") } }
        item { Text("CSV আমদানি / রপ্তানি") }
        listOf("products" to "পণ্য", "C" to "কাস্টমার", "S" to "সাপ্লায়ার").forEach { (key, label) ->
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ exporting = key; csvOut.launch("$key.csv") }, Modifier.weight(1f)) { Text("$label রপ্তানি") }
                    OutlinedButton({ importing = key; csvIn.launch(arrayOf("*/*")) }, Modifier.weight(1f)) { Text("$label আমদানি") }
                }
            }
        }
        item { Button({ dialog = "reset" }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("সব ডাটা মুছুন") } }
    }
}
