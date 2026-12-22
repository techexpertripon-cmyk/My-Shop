package com.ripon.shop.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val BN = "০১২৩৪৫৬৭৮৯"

fun bn(s: String): String = s.map { if (it in '0'..'9') BN[it - '0'] else it }.joinToString("")
fun en(s: String): String = s.map { val i = BN.indexOf(it); if (i >= 0) '0' + i else it }.joinToString("")

/** "১২.৫০" → 1250 (scale=2)। ভুল বা ঋণাত্মক ইনপুটে null। */
fun parseFixed(text: String, scale: Int): Long? {
    val t = en(text).replace(",", "").replace("৳", "").trim()
    if (!Regex("""\d{1,12}(\.\d{0,$scale})?|\.\d{1,$scale}""").matches(t)) return null
    return BigDecimal(t).movePointRight(scale).toLong()
}
fun parseMoney(text: String) = parseFixed(text, 2)
fun parseQty(text: String) = parseFixed(text, 3)

fun plain(value: Long, scale: Int): String =
    BigDecimal.valueOf(value, scale).stripTrailingZeros().toPlainString()

/** ভারতীয়/বাংলাদেশি লাখ-কোটি বিন্যাস */
fun money(p: Long): String {
    val abs = kotlin.math.abs(p)
    val taka = (abs / 100).toString()
    val head = taka.dropLast(3)
    val grouped = if (head.isEmpty()) taka else
        head.reversed().chunked(2).joinToString(",").reversed() + "," + taka.takeLast(3)
    val paisa = if (abs % 100 == 0L) "" else "." + (abs % 100).toString().padStart(2, '0')
    return (if (p < 0) "-" else "") + "৳" + bn(grouped + paisa)
}
fun qtyText(q: Long) = bn(plain(q, 3))

/** qty (হাজার ভাগ) × দর (পয়সা), অর্ধেক হলে উপরে */
fun times(qty: Long, price: Long): Long =
    BigDecimal.valueOf(qty).multiply(BigDecimal.valueOf(price))
        .divide(BigDecimal.valueOf(1000), 0, RoundingMode.HALF_UP).longValueExact()

/** ক্রয়ের পর গড় ক্রয়মূল্য */
fun averageCost(oldStock: Long, oldCost: Long, qty: Long, price: Long): Long {
    val base = maxOf(oldStock, 0)
    if (base + qty <= 0) return price
    return (BigDecimal.valueOf(base) * BigDecimal.valueOf(oldCost) + BigDecimal.valueOf(qty) * BigDecimal.valueOf(price))
        .divide(BigDecimal.valueOf(base + qty), 0, RoundingMode.HALF_UP).toLong()
}

/** ক্রয় বাতিল করলে গড় ক্রয়মূল্য ফিরিয়ে আনা */
fun removeFromAverage(stock: Long, cost: Long, qty: Long, price: Long): Long {
    val left = stock - qty
    if (left <= 0) return cost
    val value = BigDecimal.valueOf(stock) * BigDecimal.valueOf(cost) - BigDecimal.valueOf(qty) * BigDecimal.valueOf(price)
    if (value.signum() <= 0) return cost
    return value.divide(BigDecimal.valueOf(left), 0, RoundingMode.HALF_UP).toLong()
}

data class Totals(val subtotal: Long, val total: Long, val due: Long)

fun totals(lines: List<Line>, discount: Long, paid: Long): Totals {
    require(lines.isNotEmpty()) { "কমপক্ষে একটি পণ্য বা সেবা যোগ করুন" }
    require(lines.all { it.qty > 0 && it.price >= 0 && it.directCost >= 0 }) { "পরিমাণ ও দর সঠিকভাবে দিন" }
    val sub = lines.sumOf { times(it.qty, it.price) }
    require(discount in 0..sub) { "ছাড় মোট মূল্যের বেশি হতে পারবে না" }
    require(paid in 0..(sub - discount)) { "পরিশোধ মোট টাকার বেশি হতে পারবে না" }
    return Totals(sub, sub - discount, sub - discount - paid)
}

private val zone: ZoneId get() = ZoneId.systemDefault()
fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
fun startOf(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()
fun dateText(d: LocalDate): String = bn(d.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")))
fun dateText(millis: Long): String = dateText(day(millis))
fun dateTimeText(millis: Long): String =
    bn(Instant.ofEpochMilli(millis).atZone(zone).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))

data class Range(val from: LocalDate, val to: LocalDate) {
    operator fun contains(millis: Long): Boolean = day(millis).let { it >= from && it <= to }
}

/** সাধারণ পক্ষের বাকি। কাস্টমার: পাওনা। সাপ্লায়ার: দেনা। দুটো কখনো মেশে না। */
fun Snapshot.due(party: Party): Long {
    val type = if (party.type == "C") "SALE" else "PURCHASE"
    val billed = docs.filter { it.partyId == party.id && it.type == type && !it.voided }.sumOf { it.total }
    val paid = payments.filter { it.partyId == party.id && !it.voided && it.incoming == (party.type == "C") }.sumOf { it.amount }
    return party.opening + billed - paid
}
fun Snapshot.totalDue(type: String): Long = parties.filter { it.type == type }.sumOf { maxOf(due(it), 0) }

/** প্রতিটি মেমোর বাকি: পরে আদায় হওয়া টাকা প্রথমে পুরনো বাকি, তারপর পুরনো মেমোতে বসে। */
fun Snapshot.docDues(): Map<Long, Long> {
    val live = docs.filter { !it.voided }
    val onDoc = payments.filter { !it.voided && it.docId != null }.groupBy { it.docId!! }.mapValues { e -> e.value.sumOf { it.amount } }
    val out = live.associate { it.id to (it.total - (onDoc[it.id] ?: 0)) }.toMutableMap()
    parties.forEach { p ->
        val kind = if (p.type == "C") Kind.COLLECTION else Kind.SUPPLIER_PAY
        var pool = payments.filter { it.partyId == p.id && it.kind == kind && !it.voided }.sumOf { it.amount }
        pool = maxOf(pool - p.opening, 0)
        live.filter { it.partyId == p.id }.sortedWith(compareBy({ it.time }, { it.id })).forEach {
            val use = minOf(pool, out.getValue(it.id))
            out[it.id] = out.getValue(it.id) - use
            pool -= use
        }
    }
    return out
}

fun Snapshot.balance(method: String? = null, before: LocalDate? = null): Long =
    payments.filter { !it.voided && (method == null || it.method == method) && (before == null || day(it.time) < before) }
        .sumOf { if (it.incoming) it.amount else -it.amount }

data class Profit(
    val sales: Long, val productProfit: Long, val serviceProfit: Long, val discount: Long,
    val stockLoss: Long, val otherIncome: Long, val expense: Long, val otherExpense: Long,
) {
    val gross get() = productProfit + serviceProfit - discount - stockLoss
    val net get() = gross + otherIncome - expense - otherExpense
}

fun Snapshot.profit(r: Range): Profit {
    val sales = docs.filter { it.type == "SALE" && !it.voided && it.time in r }
    val ids = sales.mapTo(HashSet()) { it.id }
    val sold = lines.filter { it.docId in ids }
    fun cash(kind: String) = payments.filter { it.kind == kind && !it.voided && it.time in r }.sumOf { it.amount }
    return Profit(
        sales = sales.sumOf { it.total },
        productProfit = sold.filter { !it.service }.sumOf { it.amount - times(it.qty, it.cost) },
        serviceProfit = sold.filter { it.service }.sumOf { it.amount - it.directCost },
        discount = sales.sumOf { it.discount },
        stockLoss = moves.filter { (it.reason == "OUT" || it.reason == "ADJUST") && it.time in r }
            .sumOf { if (it.qty < 0) times(-it.qty, it.unitCost) else -times(it.qty, it.unitCost) },
        otherIncome = cash(Kind.OTHER_INCOME),
        // মাল ক্রয় এখানে নেই: বিক্রির সময়েই তার দাম লাভ থেকে বাদ যায়।
        expense = expenses.filter { !it.voided && it.time in r }.sumOf { it.amount },
        otherExpense = cash(Kind.OTHER_EXPENSE),
    )
}

data class CashSummary(val opening: Long, val cashIn: Long, val cashOut: Long) {
    val closing get() = opening + cashIn - cashOut
}
fun Snapshot.cash(r: Range, method: String? = null): CashSummary {
    val inRange = payments.filter { !it.voided && it.time in r && (method == null || it.method == method) }
    return CashSummary(balance(method, r.from), inRange.filter { it.incoming }.sumOf { it.amount }, inRange.filter { !it.incoming }.sumOf { it.amount })
}
fun Snapshot.lowStock() = products.filter { it.active && it.stock <= it.minStock }
fun Snapshot.stockValue() = products.filter { it.active }.sumOf { times(it.stock, it.buyPrice) }
