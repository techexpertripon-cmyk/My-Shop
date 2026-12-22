package com.ripon.shop

import com.ripon.shop.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate

class AccountingTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val t = startOf(today) + 3_600_000
    private val range = Range(today, today)
    private fun pay(id: Long, kind: String, amount: Long, incoming: Boolean, party: Long? = null, doc: Long? = null, method: String = "Cash", time: Long = t) =
        Payment(id, "u$id", kind, doc, party, null, amount, incoming, method, time)

    private val shop = Snapshot(
        parties = listOf(Party(1, "C", "করিম", opening = 1000), Party(2, "S", "রহিম ট্রেডার্স")),
        products = listOf(Product(1, "বাল্ব", "LED Bulbs & Lights", "পিস", 8000, 12000, stock = 8000, minStock = 10000)),
        docs = listOf(
            Doc(1, "a", "SALE", "INV-1", 1, t, 26000, 1000, 25000),
            Doc(2, "b", "PURCHASE", "PUR-2", 2, t, 80000, 0, 80000),
        ),
        lines = listOf(
            Line(1, 1, 1, "বাল্ব", false, 2000, 12000, cost = 8000, amount = 24000),
            Line(2, 1, null, "ফটোকপি", true, 10000, 200, directCost = 500, amount = 2000),
        ),
        payments = listOf(
            pay(1, Kind.SALE, 10000, true, 1, 1), pay(2, Kind.COLLECTION, 5000, true, 1),
            pay(3, Kind.PURCHASE, 30000, false, 2, 2), pay(4, Kind.EXPENSE, 3000, false),
            pay(5, Kind.OPENING, 100000, true, time = t - 86_400_000),
        ),
        expenses = listOf(Expense(1, "e", "চা", 3000, "খাবার", t, "Cash")),
    )

    @Test fun parsingAndFormatting() {
        assertEquals(1250L, parseMoney("১২.৫০"))
        assertEquals(1500L, parseQty("1.5"))
        assertEquals(null, parseMoney("-5"))
        assertEquals(null, parseMoney("1.234"))
        assertEquals("৳১,২৩,৪৫৬.০৭", money(12345607))
        assertEquals("-৳৫", money(-500))
        assertEquals(2L, times(1500, 1))
    }
    @Test fun invoiceTotals() {
        assertEquals(Totals(26000, 25000, 15000), totals(shop.lines, 1000, 10000))
        assertThrows(IllegalArgumentException::class.java) { totals(shop.lines, 0, 26001) }
        assertThrows(IllegalArgumentException::class.java) { totals(emptyList(), 0, 0) }
    }
    @Test fun duesStaySeparate() {
        assertEquals(1000L + 25000 - 15000, shop.totalDue("C"))
        assertEquals(50000L, shop.totalDue("S"))
        // ৫০০০ আদায়ের ১০০০ যায় পুরনো বাকিতে, ৪০০০ মেমোতে
        assertEquals(11000L, shop.docDues()[1L])
    }
    @Test fun profitIgnoresPurchaseAndUnpaidCash() {
        val p = shop.profit(range)
        assertEquals(8000L, p.productProfit)
        assertEquals(1500L, p.serviceProfit)
        assertEquals(8000L + 1500 - 1000 - 3000, p.net)
    }
    @Test fun cashbook() {
        val c = shop.cash(range)
        assertEquals(100000L, c.opening)
        assertEquals(15000L, c.cashIn)
        assertEquals(33000L, c.cashOut)
        assertEquals(82000L, c.closing)
    }
    @Test fun voidedIsIgnored() {
        val v = shop.copy(docs = shop.docs.map { it.copy(voided = true) }, payments = shop.payments.map { it.copy(voided = true) })
        assertEquals(1000L, v.totalDue("C"))
        assertEquals(0L, v.balance())
    }
    @Test fun averagePurchaseCost() {
        assertEquals(9000L, averageCost(10000, 8000, 10000, 10000))
        assertEquals(8000L, removeFromAverage(20000, 9000, 10000, 10000))
    }
    @Test fun allReportsAndCsv() {
        Report.entries.forEach { r -> shop.report(r, range).let { t -> t.rows.forEach { assertEquals(t.headers.size, it.size) } } }
        assertEquals(listOf(listOf("a,b", "x\"y"), listOf("'=1", "12.5")), parseCsv(csv(listOf(listOf("a,b", "x\"y"), listOf("=1", Money(1250))))))
    }
}
