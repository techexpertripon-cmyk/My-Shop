package com.ripon.shop.data

import androidx.room.withTransaction
import com.ripon.shop.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.util.UUID

fun newUid(): String = UUID.randomUUID().toString()

data class DocInput(
    val id: Long, val uid: String, val type: String, val partyId: Long?, val time: Long,
    val lines: List<Line>, val discount: Long, val paid: Long, val method: String, val note: String,
    /** সেবার সরাসরি খরচ এখনই নগদে দেওয়া হলে true */
    val payServiceCost: Boolean,
)

@Suppress("UNCHECKED_CAST")
class Repo(private val db: ShopDb) {
    private val dao = db.dao()

    val snapshot: Flow<Snapshot> = combine(
        dao.parties(), dao.products(), dao.docs(), dao.lines(), dao.payments(), dao.expenses(), dao.moves(), dao.audit()
    ) { a ->
        Snapshot(a[0] as List<Party>, a[1] as List<Product>, a[2] as List<Doc>, a[3] as List<Line>,
            a[4] as List<Payment>, a[5] as List<Expense>, a[6] as List<StockMove>, a[7] as List<Audit>, true)
    }

    private fun now() = System.currentTimeMillis()
    private suspend fun log(entity: String, id: Long, action: String, detail: String) {
        dao.insert(Audit(time = now(), entity = entity, entityId = id, action = action, detail = detail))
    }

    suspend fun saveParty(p: Party): Unit = db.withTransaction {
        require(p.name.isNotBlank()) { "নাম দিন" }
        val old = if (p.id == 0L) null else dao.party(p.id)
        val id = if (old == null) dao.insert(p.copy(createdAt = now())) else p.id.also { dao.update(p) }
        if (old != null && old.opening != p.opening) log("পক্ষ", id, "সম্পাদনা", "${p.name}: আগের বাকি ${money(old.opening)} → ${money(p.opening)}")
    }

    /** তালিকা থেকে সরানো; আর্থিক ইতিহাস থেকে যায়। */
    suspend fun hideParty(id: Long, due: Long): Unit = db.withTransaction {
        require(due == 0L) { "বাকি থাকা অবস্থায় মুছা যাবে না" }
        val p = dao.party(id) ?: return@withTransaction
        dao.update(p.copy(active = false))
        log("পক্ষ", id, "মুছে ফেলা", p.name)
    }

    suspend fun saveProduct(p: Product): Unit = db.withTransaction {
        require(p.name.isNotBlank()) { "পণ্যের নাম দিন" }
        if (p.id == 0L) {
            val id = dao.insert(p)
            if (p.stock > 0) dao.insert(StockMove(productId = id, qty = p.stock, unitCost = p.buyPrice, reason = "OPENING", time = now()))
        } else {
            val old = dao.product(p.id) ?: error("পণ্য পাওয়া যায়নি")
            // স্টক শুধু স্টক ইন/আউট/সমন্বয় দিয়ে বদলায়
            dao.update(p.copy(stock = old.stock))
            if (old.buyPrice != p.buyPrice || old.sellPrice != p.sellPrice)
                log("পণ্য", p.id, "দাম পরিবর্তন", "${p.name}: ক্রয় ${money(old.buyPrice)}→${money(p.buyPrice)}, বিক্রয় ${money(old.sellPrice)}→${money(p.sellPrice)}")
        }
    }

    suspend fun hideProduct(id: Long): Unit = db.withTransaction {
        val p = dao.product(id) ?: return@withTransaction
        require(p.stock == 0L) { "আগে স্টক শূন্য করুন (স্টক সমন্বয়)" }
        dao.update(p.copy(active = false))
        log("পণ্য", id, "মুছে ফেলা", p.name)
    }

    /** reason: IN, OUT, ADJUST। change ধনাত্মক/ঋণাত্মক। */
    suspend fun moveStock(productId: Long, change: Long, reason: String, note: String): Unit = db.withTransaction {
        val p = dao.product(productId) ?: error("পণ্য পাওয়া যায়নি")
        require(change != 0L) { "পরিবর্তন শূন্য" }
        require(p.stock + change >= 0) { "স্টকে এত পণ্য নেই" }
        dao.update(p.copy(stock = p.stock + change))
        dao.insert(StockMove(productId = productId, qty = change, unitCost = p.buyPrice, reason = reason, time = now(), note = note))
        log("স্টক", productId, "সমন্বয়", "${p.name}: ${qtyText(p.stock)} → ${qtyText(p.stock + change)} $note")
    }

    private suspend fun reverseStock(doc: Doc, lines: List<Line>) {
        for (l in lines) {
            val p = dao.product(l.productId ?: continue) ?: continue
            val sale = doc.type == "SALE"
            val change = if (sale) l.qty else -l.qty
            require(p.stock + change >= 0) { "${p.name}: এই ক্রয়ের মাল বিক্রি হয়ে গেছে, পরিবর্তন করা যাবে না" }
            val cost = if (sale) p.buyPrice else removeFromAverage(p.stock, p.buyPrice, l.qty, l.cost)
            dao.update(p.copy(stock = p.stock + change, buyPrice = cost))
            dao.insert(StockMove(productId = p.id, qty = change, unitCost = l.cost, reason = "REVERSAL", docId = doc.id, time = now()))
        }
    }

    private suspend fun voidPayments(list: List<Payment>) = list.forEach { dao.update(it.copy(voided = true)) }

    suspend fun saveDoc(input: DocInput): Long = db.withTransaction {
        val old = if (input.id == 0L) null else dao.doc(input.id) ?: error("মেমো পাওয়া যায়নি")
        if (old == null && dao.docExists(input.uid) > 0) return@withTransaction 0L // দুবার চাপলেও একবারই
        require(old?.voided != true) { "বাতিল মেমো সম্পাদনা করা যায় না" }
        val sale = input.type == "SALE"
        val t = totals(input.lines, input.discount, input.paid)
        require(t.due == 0L || input.partyId != null) { "বাকি রাখতে হলে ${if (sale) "কাস্টমার" else "সাপ্লায়ার"} বাছাই করুন" }
        if (!sale) require(input.lines.all { it.productId != null }) { "ক্রয়ে শুধু পণ্য থাকবে" }

        val oldLines = if (old == null) emptyList() else dao.linesOf(old.id)
        if (old != null) {
            reverseStock(old, oldLines)
            voidPayments(dao.docPayments(old.id))
            log(if (sale) "বিক্রয়" else "ক্রয়", old.id, "সম্পাদনা",
                "আগে: মোট ${money(old.total)}; " + oldLines.joinToString { "${it.name} ${qtyText(it.qty)}×${money(it.price)}" })
            dao.clearLines(old.id)
        }
        var doc = Doc(old?.id ?: 0, old?.uid ?: input.uid, input.type,
            old?.number ?: "", input.partyId, input.time, t.subtotal, input.discount, t.total, input.note)
        val docId = if (old == null) {
            val prefix = if (sale) AppPrefs.invoicePrefix else "PUR"
            val number = "$prefix-${LocalDate.now().year}-${(dao.maxDocId() + 1).toString().padStart(5, '0')}"
            doc = doc.copy(number = number)
            dao.insert(doc)
        } else { dao.update(doc); old.id }

        // ছাড় ক্রয়মূল্যে আনুপাতিক হারে বসে
        val ratio = if (t.subtotal == 0L) 1.0.toBigDecimal() else t.total.toBigDecimal().divide(t.subtotal.toBigDecimal(), 10, java.math.RoundingMode.HALF_UP)
        for (l in input.lines) {
            var line = l.copy(id = 0, docId = docId, amount = times(l.qty, l.price))
            val pid = l.productId
            if (pid != null) {
                val p = dao.product(pid) ?: error("পণ্য পাওয়া যায়নি")
                val change = if (sale) -l.qty else l.qty
                require(p.stock + change >= 0) { "${p.name}: স্টকে আছে মাত্র ${qtyText(p.stock)} ${p.unit}" }
                val netPrice = l.price.toBigDecimal().multiply(ratio).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
                val cost = if (sale) oldLines.firstOrNull { it.productId == pid }?.cost ?: p.buyPrice else netPrice
                line = line.copy(cost = cost, price = l.price)
                dao.update(p.copy(
                    stock = p.stock + change,
                    buyPrice = if (sale) p.buyPrice else averageCost(p.stock, p.buyPrice, l.qty, netPrice),
                    supplierId = if (sale) p.supplierId else input.partyId ?: p.supplierId,
                    purchaseDate = if (sale) p.purchaseDate else input.time,
                ))
                dao.insert(StockMove(productId = pid, qty = change, unitCost = cost, reason = input.type, docId = docId, time = input.time))
            }
            dao.insert(line)
        }

        if (input.paid > 0) dao.insert(Payment(uid = newUid(), kind = if (sale) Kind.SALE else Kind.PURCHASE, docId = docId,
            partyId = input.partyId, amount = input.paid, incoming = sale, method = input.method, time = input.time, note = doc.number))
        val serviceCost = input.lines.sumOf { it.directCost }
        if (sale && input.payServiceCost && serviceCost > 0) dao.insert(Payment(uid = newUid(), kind = Kind.SERVICE_COST, docId = null,
            expenseId = -docId, amount = serviceCost, incoming = false, method = input.method, time = input.time, note = doc.number))
        if (old != null) voidServiceCost(old.id, keepNewerThan = if (sale && input.payServiceCost) serviceCost else 0)
        docId
    }

    /** সেবার খরচের payment মেমো থেকে আলাদা রাখা হয় (expenseId = -docId), যেন বাকির হিসাবে না ঢোকে। */
    private suspend fun voidServiceCost(docId: Long, keepNewerThan: Long) {
        val list = dao.expensePayments(-docId).sortedBy { it.id }
        voidPayments(if (keepNewerThan > 0) list.dropLast(1) else list)
    }

    suspend fun voidDoc(id: Long): Unit = db.withTransaction {
        val doc = dao.doc(id) ?: return@withTransaction
        if (doc.voided) return@withTransaction
        reverseStock(doc, dao.linesOf(id))
        voidPayments(dao.docPayments(id))
        voidServiceCost(id, 0)
        dao.update(doc.copy(voided = true))
        log(if (doc.type == "SALE") "বিক্রয়" else "ক্রয়", id, "বাতিল", "${doc.number}, ${money(doc.total)}")
    }

    /** মেমোর বাইরের লেনদেন: বাকি আদায়/পরিশোধ, অন্যান্য আয়-ব্যয়, মালিকের জমা-উত্তোলন */
    suspend fun addPayment(uid: String, kind: String, partyId: Long?, amount: Long, method: String, time: Long, note: String, maxAmount: Long?): Unit = db.withTransaction {
        require(amount > 0) { "টাকার পরিমাণ দিন" }
        if (dao.paymentExists(uid) > 0) return@withTransaction
        if (maxAmount != null) require(amount <= maxAmount) { "বাকির (${money(maxOf(maxAmount, 0))}) চেয়ে বেশি দেওয়া যাবে না" }
        val incoming = kind in listOf(Kind.COLLECTION, Kind.OTHER_INCOME, Kind.OWNER_IN, Kind.OPENING)
        dao.insert(Payment(uid = uid, kind = kind, partyId = partyId, amount = amount, incoming = incoming, method = method, time = time, note = note))
    }

    suspend fun transfer(uid: String, from: String, to: String, amount: Long, time: Long): Unit = db.withTransaction {
        require(amount > 0) { "টাকার পরিমাণ দিন" }
        require(from != to) { "দুটি আলাদা মাধ্যম বাছাই করুন" }
        if (dao.paymentExists("$uid-out") > 0) return@withTransaction
        dao.insert(Payment(uid = "$uid-out", kind = Kind.TRANSFER, amount = amount, incoming = false, method = from, time = time, note = "→ ${methodName(to)}"))
        dao.insert(Payment(uid = "$uid-in", kind = Kind.TRANSFER, amount = amount, incoming = true, method = to, time = time, note = "← ${methodName(from)}"))
    }

    suspend fun voidPayment(id: Long): Unit = db.withTransaction {
        val p = dao.payment(id) ?: return@withTransaction
        require(p.docId == null && p.expenseId == null) { "এটি মেমো বা খরচ থেকে বাতিল করুন" }
        val pair = if (p.kind == Kind.TRANSFER) dao.payment(if (p.incoming) p.id - 1 else p.id + 1) else null
        voidPayments(listOfNotNull(p, pair))
        log("লেনদেন", id, "বাতিল", "${Kind.label[p.kind]} ${money(p.amount)}")
    }

    suspend fun saveExpense(e: Expense): Unit = db.withTransaction {
        require(e.title.isNotBlank()) { "খরচের বিবরণ দিন" }
        require(e.amount > 0) { "টাকার পরিমাণ দিন" }
        val id = if (e.id == 0L) {
            if (dao.expenseExists(e.uid) > 0) return@withTransaction
            dao.insert(e)
        } else {
            val old = dao.expense(e.id) ?: error("খরচ পাওয়া যায়নি")
            dao.update(e)
            voidPayments(dao.expensePayments(e.id))
            log("খরচ", e.id, "সম্পাদনা", "${old.title} ${money(old.amount)} → ${e.title} ${money(e.amount)}")
            e.id
        }
        dao.insert(Payment(uid = newUid(), kind = Kind.EXPENSE, expenseId = id, amount = e.amount, incoming = false, method = e.method, time = e.time, note = e.title))
    }

    suspend fun voidExpense(id: Long): Unit = db.withTransaction {
        val e = dao.expense(id) ?: return@withTransaction
        dao.update(e.copy(voided = true))
        voidPayments(dao.expensePayments(id))
        log("খরচ", id, "বাতিল", "${e.title} ${money(e.amount)}")
    }

    /** কলাম: name,category,unit,buy,sell,stock,minStock,code — একই নামের পণ্য বাদ যায়। */
    suspend fun importProducts(rows: List<List<String>>, existing: List<Product>): Int = db.withTransaction {
        val seen = existing.filter { it.active }.mapTo(HashSet()) { it.name.lowercase() }
        var count = 0
        rows.drop(1).forEachIndexed { i, r ->
            require(r.size >= 8) { "সারি ${bn("${i + 2}")}: ৮টি কলাম প্রয়োজন" }
            fun num(v: Long?, what: String) = requireNotNull(v) { "সারি ${bn("${i + 2}")}: $what ভুল" }
            val name = r[0].trim().removePrefix("'")
            if (name.isEmpty() || !seen.add(name.lowercase())) return@forEachIndexed
            saveProduct(Product(name = name, category = r[1], unit = r[2], buyPrice = num(parseMoney(r[3]), "ক্রয়মূল্য"),
                sellPrice = num(parseMoney(r[4]), "বিক্রয়মূল্য"), stock = num(parseQty(r[5]), "স্টক"),
                minStock = num(parseQty(r[6]), "সর্বনিম্ন স্টক"), code = r[7]))
            count++
        }
        count
    }

    /** কলাম: name,phone,address,openingDue */
    suspend fun importParties(rows: List<List<String>>, type: String, existing: List<Party>): Int = db.withTransaction {
        val seen = existing.filter { it.type == type && it.active }.mapTo(HashSet()) { it.name.lowercase() + "|" + it.phone }
        var count = 0
        rows.drop(1).forEachIndexed { i, r ->
            require(r.size >= 4) { "সারি ${bn("${i + 2}")}: ৪টি কলাম প্রয়োজন" }
            val name = r[0].trim()
            if (name.isEmpty() || !seen.add(name.lowercase() + "|" + r[1])) return@forEachIndexed
            val opening = requireNotNull(parseMoney(r[3].ifBlank { "0" })) { "সারি ${bn("${i + 2}")}: বাকি ভুল" }
            saveParty(Party(type = type, name = name, phone = r[1], address = r[2], opening = opening))
            count++
        }
        count
    }
}
