package com.ripon.shop.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ripon.shop.core.*
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class Input { TEXT, NUMBER, PHONE, CHOICE, DATE }

data class Field(
    val key: String,
    val label: String,
    val initial: String = "",
    val input: Input = Input.TEXT,
    val options: List<Pair<String, String>> = emptyList(),
    val show: (Map<String, String>) -> Boolean = { true },
)

fun dateField(millis: Long = System.currentTimeMillis()) = Field("date", "তারিখ", millis.toString(), Input.DATE)

@Composable
fun FormDialog(title: String, fields: List<Field>, onClose: () -> Unit, onSubmit: suspend (Map<String, String>) -> Unit) {
    val values = remember { mutableStateMapOf<String, String>().apply { fields.forEach { put(it.key, it.initial) } } }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields.filter { it.show(values) }.forEach { f ->
                    val v = values[f.key].orEmpty()
                    when (f.input) {
                        Input.CHOICE -> Choice(f.label, f.options, v) { values[f.key] = it }
                        Input.DATE -> DateButton(f.label, day(v.toLong())) { values[f.key] = withDate(v.toLong(), it).toString() }
                        else -> OutlinedTextField(
                            v, { values[f.key] = it }, Modifier.fillMaxWidth(), label = { Text(f.label) },
                            keyboardOptions = KeyboardOptions(keyboardType = when (f.input) {
                                Input.NUMBER -> KeyboardType.Decimal
                                Input.PHONE -> KeyboardType.Phone
                                else -> KeyboardType.Text
                            }),
                        )
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { onSubmit(values.toMap()); onClose() }
                    catch (e: Exception) { error = e.message ?: "সংরক্ষণ হয়নি"; busy = false }
                }
            }) { Text("সংরক্ষণ") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("বন্ধ") } },
    )
}

fun withDate(millis: Long, date: LocalDate): Long = startOf(date) + (millis - startOf(day(millis)))

fun Map<String, String>.taka(key: String): Long =
    requireNotNull(parseMoney(this[key].orEmpty().ifBlank { "0" })) { "টাকার পরিমাণ সঠিক নয়" }
fun Map<String, String>.count(key: String): Long =
    requireNotNull(parseQty(this[key].orEmpty().ifBlank { "0" })) { "পরিমাণ সঠিক নয়" }

@Composable
fun Choice(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Text("$label: ${options.firstOrNull { it.first == selected }?.second ?: "বাছাই করুন"} ▾")
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, { onSelect(value); open = false }) }
        }
    }
}

@Composable
fun DateButton(label: String, date: LocalDate, modifier: Modifier = Modifier.fillMaxWidth(), onPick: (LocalDate) -> Unit) {
    val context = LocalContext.current
    OutlinedButton({
        DatePickerDialog(context, { _, y, m, d -> onPick(LocalDate.of(y, m + 1, d)) },
            date.year, date.monthValue - 1, date.dayOfMonth).show()
    }, modifier) { Text("$label: ${dateText(date)}") }
}

@Composable
fun Confirm(text: String, onClose: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("নিশ্চিত করুন") },
        text = { Text(text) },
        confirmButton = { Button({ onClose(); onYes() }) { Text("হ্যাঁ") } },
        dismissButton = { TextButton(onClose) { Text("না") } },
    )
}

@Composable
fun <T> Picker(title: String, all: List<T>, label: (T) -> String, sub: (T) -> String, onClose: () -> Unit, onPick: (T) -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("খুঁজুন") })
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(all.filter { (label(it) + " " + sub(it)).contains(query, true) }) {
                        ListItem({ Text(label(it)) }, Modifier.clickable { onPick(it); onClose() }, supportingContent = { Text(sub(it)) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("বন্ধ") } },
    )
}

/** প্রতিটি স্ক্রিনের সাধারণ কাঠামো */
@Composable
fun Screen(
    title: String,
    back: (() -> Unit)? = null,
    addLabel: String? = null,
    onAdd: () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { if (back != null) IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "ফিরে যান") } },
            actions = { if (addLabel != null) FilledTonalButton(onAdd, Modifier.padding(end = 8.dp)) { Text("+ $addLabel") } },
            windowInsets = WindowInsets(0),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
fun Item(title: String, sub: String = "", end: String = "", endSub: String = "", struck: Boolean = false, onClick: (() -> Unit)? = null) {
    Card(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (struck) "$title (বাতিল)" else title, fontWeight = FontWeight.SemiBold)
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(end, fontWeight = FontWeight.Bold)
                if (endSub.isNotBlank()) Text(endSub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

fun LazyListScope.empty(isEmpty: Boolean, text: String = "এখনো কিছু নেই") {
    if (isEmpty) item { Text(text, Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center) }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    ElevatedCard(modifier.clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp).fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun BarChart(title: String, labels: List<String>, series: List<List<Long>>, legend: List<String> = emptyList()) {
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.error)
    val max = series.flatten().maxOfOrNull { it }?.coerceAtLeast(1) ?: 1
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text("সর্বোচ্চ: ${money(series.flatten().maxOrNull() ?: 0)}", style = MaterialTheme.typography.bodySmall)
            Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp)) {
                val group = size.width / labels.size
                val bar = group * 0.7f / series.size
                series.forEachIndexed { s, list ->
                    list.forEachIndexed { i, v ->
                        val h = size.height * (v.coerceAtLeast(0).toFloat() / max)
                        drawRect(colors[s], Offset(i * group + group * 0.15f + s * bar, size.height - h), Size(bar * 0.9f, h))
                    }
                }
            }
            Row { labels.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                legend.forEachIndexed { i, l -> Text("■ $l", color = colors[i], style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}
