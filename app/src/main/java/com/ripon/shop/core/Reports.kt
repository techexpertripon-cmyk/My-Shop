package com.ripon.shop.core

import java.time.YearMonth

data class Money(val poisha: Long) { override fun toString() = money(poisha) }
data class Qty(val milli: Long) { override fun toString() = qtyText(milli) }

/** রিপোর্ট ও মেমো—সব একই টেবিল আকারে, তাই PDF/XLSX/CSV একই কোড ব্যবহার করে। */
data class Table(
    val title: String,
    val headers: List<String>,
    val rows: List<List<Any>>,
    val summary: List<Pair<String, Any>> = emptyList(),
)

enum class Report(val label: String) {
    SALES("বিক্রয়"), EXPENSE("খরচ"), PRODUCT("পণ্যভিত্তিক বিক্রয়"), SERVICE("সেবাভিত্তিক বিক্রয়"),
    PROFIT("লাভ-ক্ষতি"), CUSTOMER_DUE("কাস্টমার পাওনা"), SUPPLIER_DUE("সাপ্লায়ার দেনা"),
    INVENTORY("স্টক"), CASHBOOK("ক্যাশবুক"), AUDIT("পরিবর্তনের ইতিহাস"),
}

fun methodName(m: String) = Lists.methods.firstOrNull { it.first == m }?.second ?: m

fun Snapshot.report(type: Report, r: Range): Table {
    val period = "${dateText(r.from)} – ${dateText(r.to)}"
    val title = "${type.label} রিপোর্ট ($period)"
    val names = parties.associate { it.id to it.name }
    val sales = docs.filter { it.type == "SALE" && !it.voided && it.time in r }.sortedBy { it.time }
    return when (type) {
        Report.SALES -> {
            val dues = docDues()
            val collected = payments.filter { !it.voided && it.time in r && (it.kind == Kind.SALE || it.kind == Kind.COLLECTION) }.sumOf { it.amount }
            val byMonth = r.from.plusDays(62) < r.to
            val rows: List<List<Any>> = if (byMonth)
                sales.groupBy { YearMonth.from(day(it.time)) }.map { (m, l) -> listOf(bn("${m.monthValue}/${m.year}"), bn(l.size.toString()), Money(l.sumOf { it.total }), Money(l.sumOf { dues[it.id] ?: 0 })) }
            else sales.map { listOf(dateText(it.time), "${it.number} ${names[it.partyId] ?: "খুচরা"}", Money(it.total), Money(dues[it.id] ?: 0)) }
            Table(title, if (byMonth) listOf("মাস", "মেমো সংখ্যা", "বিক্রয়", "বাকি") else listOf("তারিখ", "মেমো", "বিক্রয়", "বাকি"), rows,
                listOf("মোট বিক্রয়" to Money(sales.sumOf { it.total }), "প্রকৃত টাকা আদায় (এই সময়ে)" to Money(collected)))
        }
        Report.EXPENSE -> {
            val list = expenses.filter { !it.voided && it.time in r }.sortedBy { it.time }
            Table(title, listOf("তারিখ", "বিবরণ", "ধরন", "টাকা"),
                list.map { listOf(dateText(it.time), it.title, it.category, Money(it.amount)) },
                list.groupBy { it.category }.map { (c, l) -> c to Money(l.sumOf { it.amount }) } + ("মোট খরচ" to Money(list.sumOf { it.amount })))
        }
        Report.PRODUCT, Report.SERVICE -> {
            val service = type == Report.SERVICE
            val ids = sales.mapTo(HashSet()) { it.id }
            val groups = lines.filter { it.docId in ids && it.service == service }.groupBy { it.productId?.toString() ?: it.name }.values
                .sortedByDescending { l -> l.sumOf { it.amount } }
            fun profitOf(l: List<Line>) = l.sumOf { it.amount - if (service) it.directCost else times(it.qty, it.cost) }
            Table(title, listOf("নাম", "পরিমাণ", "বিক্রয়", "লাভ"),
                groups.map { l -> listOf(l.first().name, Qty(l.sumOf { it.qty }), Money(l.sumOf { it.amount }), Money(profitOf(l))) },
                listOf("মোট বিক্রয় (ছাড়ের আগে)" to Money(groups.sumOf { l -> l.sumOf { it.amount } }), "মোট লাভ (ছাড়ের আগে)" to Money(groups.sumOf { profitOf(it) })))
        }
        Report.PROFIT -> {
            val p = profit(r)
            Table(title, listOf("খাত", "টাকা"), listOf(
                listOf("মোট বিক্রয়", Money(p.sales)), listOf("পণ্য থেকে লাভ", Money(p.productProfit)),
                listOf("সেবা থেকে লাভ", Money(p.serviceProfit)), listOf("বাদ: ছাড়", Money(p.discount)),
                listOf("বাদ: স্টক ক্ষতি/সমন্বয়", Money(p.stockLoss)), listOf("মোট (গ্রস) লাভ", Money(p.gross)),
                listOf("যোগ: অন্যান্য আয়", Money(p.otherIncome)), listOf("বাদ: পরিচালন খরচ", Money(p.expense)),
                listOf("বাদ: অন্যান্য ব্যয়", Money(p.otherExpense)),
            ), listOf("নিট লাভ" to Money(p.net)))
        }
        Report.CUSTOMER_DUE, Report.SUPPLIER_DUE -> {
            val t = if (type == Report.CUSTOMER_DUE) "C" else "S"
            val list = parties.filter { it.type == t }.map { it to due(it) }.filter { it.second != 0L }.sortedByDescending { it.second }
            Table("${type.label} (আজ পর্যন্ত)", listOf("নাম", "মোবাইল", "বাকি"), list.map { listOf(it.first.name, bn(it.first.phone), Money(it.second)) },
                listOf("মোট" to Money(totalDue(t))))
        }
        Report.INVENTORY -> Table("স্টক রিপোর্ট (বর্তমান)", listOf("পণ্য", "স্টক", "ক্রয়মূল্য", "মোট মূল্য"),
            products.filter { it.active }.sortedBy { it.name }.map { listOf(it.name, "${qtyText(it.stock)} ${it.unit}", Money(it.buyPrice), Money(times(it.stock, it.buyPrice))) },
            listOf("স্টকের মোট মূল্য" to Money(stockValue())))
        Report.CASHBOOK -> {
            val c = cash(r)
            var bal = c.opening
            val rows = payments.filter { !it.voided && it.time in r }.sortedWith(compareBy({ it.time }, { it.id })).map {
                bal += if (it.incoming) it.amount else -it.amount
                listOf<Any>(dateText(it.time), "${Kind.label[it.kind]} (${methodName(it.method)}) ${names[it.partyId] ?: it.note}",
                    if (it.incoming) Money(it.amount) else "", if (it.incoming) "" else Money(it.amount), Money(bal))
            }
            Table(title, listOf("তারিখ", "বিবরণ", "জমা", "খরচ", "ব্যালেন্স"), rows,
                listOf<Pair<String, Any>>("প্রারম্ভিক ব্যালেন্স" to Money(c.opening), "মোট ক্যাশ ইন" to Money(c.cashIn), "মোট ক্যাশ আউট" to Money(c.cashOut), "সমাপনী ব্যালেন্স" to Money(c.closing)) +
                    Lists.methods.map { "সমাপনী: ${it.second}" to Money(cash(r, it.first).closing) })
        }
        Report.AUDIT -> Table(title, listOf("সময়", "কাজ", "বিবরণ"),
            audit.filter { it.time in r }.sortedByDescending { it.time }.map { listOf(dateTimeText(it.time), "${it.action} ${it.entity} #${bn(it.entityId.toString())}", it.detail) })
    }
}
