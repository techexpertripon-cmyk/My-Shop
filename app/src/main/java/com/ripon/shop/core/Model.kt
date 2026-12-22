package com.ripon.shop.core

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// টাকা সবসময় পয়সায় (Long), পরিমাণ হাজার ভাগে (Long)। কোথাও floating point নেই।

/** type: "C" = কাস্টমার, "S" = সাপ্লায়ার */
@Entity(tableName = "parties")
data class Party(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val opening: Long = 0,
    val active: Boolean = true,
    val createdAt: Long = 0,
)

@Entity(tableName = "products")
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String,
    val unit: String,
    val buyPrice: Long,
    val sellPrice: Long,
    val stock: Long = 0,
    val minStock: Long = 0,
    val supplierId: Long? = null,
    val code: String = "",
    val purchaseDate: Long? = null,
    val active: Boolean = true,
)

/** type: "SALE" বা "PURCHASE" */
@Entity(
    tableName = "docs",
    foreignKeys = [ForeignKey(entity = Party::class, parentColumns = ["id"], childColumns = ["partyId"])],
    indices = [Index("partyId"), Index("uid", unique = true), Index("number", unique = true)],
)
data class Doc(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val type: String,
    val number: String,
    val partyId: Long? = null,
    val time: Long,
    val subtotal: Long,
    val discount: Long,
    val total: Long,
    val note: String = "",
    val voided: Boolean = false,
)

@Entity(
    tableName = "lines",
    foreignKeys = [ForeignKey(entity = Doc::class, parentColumns = ["id"], childColumns = ["docId"])],
    indices = [Index("docId")],
)
data class Line(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val docId: Long = 0,
    val productId: Long? = null,
    val name: String,
    val service: Boolean = false,
    val qty: Long,
    val price: Long,
    val cost: Long = 0,
    val directCost: Long = 0,
    val amount: Long = 0,
)

@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(entity = Doc::class, parentColumns = ["id"], childColumns = ["docId"]),
        ForeignKey(entity = Party::class, parentColumns = ["id"], childColumns = ["partyId"]),
    ],
    indices = [Index("docId"), Index("partyId"), Index("uid", unique = true)],
)
data class Payment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val kind: String,
    val docId: Long? = null,
    val partyId: Long? = null,
    val expenseId: Long? = null,
    val amount: Long,
    val incoming: Boolean,
    val method: String,
    val time: Long,
    val note: String = "",
    val voided: Boolean = false,
)

@Entity(tableName = "expenses", indices = [Index("uid", unique = true)])
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val title: String,
    val amount: Long,
    val category: String,
    val time: Long,
    val method: String,
    val description: String = "",
    val receipt: String = "",
    val voided: Boolean = false,
)

@Entity(
    tableName = "stock_moves",
    foreignKeys = [ForeignKey(entity = Product::class, parentColumns = ["id"], childColumns = ["productId"])],
    indices = [Index("productId")],
)
data class StockMove(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val qty: Long,
    val unitCost: Long,
    val reason: String,
    val docId: Long? = null,
    val time: Long,
    val note: String = "",
)

@Entity(tableName = "audit")
data class Audit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long,
    val entity: String,
    val entityId: Long,
    val action: String,
    val detail: String,
)

data class Snapshot(
    val parties: List<Party> = emptyList(),
    val products: List<Product> = emptyList(),
    val docs: List<Doc> = emptyList(),
    val lines: List<Line> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val moves: List<StockMove> = emptyList(),
    val audit: List<Audit> = emptyList(),
    val loaded: Boolean = false,
)

object Kind {
    const val SALE = "SALE"
    const val COLLECTION = "COLLECTION"
    const val PURCHASE = "PURCHASE"
    const val SUPPLIER_PAY = "SUPPLIER_PAY"
    const val EXPENSE = "EXPENSE"
    const val SERVICE_COST = "SERVICE_COST"
    const val OTHER_INCOME = "OTHER_INCOME"
    const val OTHER_EXPENSE = "OTHER_EXPENSE"
    const val OWNER_IN = "OWNER_IN"
    const val OWNER_OUT = "OWNER_OUT"
    const val TRANSFER = "TRANSFER"
    const val OPENING = "OPENING"

    val label = mapOf(
        SALE to "বিক্রয় আদায়", COLLECTION to "বাকি আদায়", PURCHASE to "মাল ক্রয়",
        SUPPLIER_PAY to "সাপ্লায়ার পরিশোধ", EXPENSE to "খরচ", SERVICE_COST to "সেবার সরাসরি খরচ",
        OTHER_INCOME to "অন্যান্য আয়", OTHER_EXPENSE to "অন্যান্য ব্যয়", OWNER_IN to "মালিকের জমা",
        OWNER_OUT to "মালিকের উত্তোলন", TRANSFER to "স্থানান্তর", OPENING to "প্রারম্ভিক জমা",
    )
}

object Lists {
    val methods = listOf("Cash" to "নগদ", "bKash" to "বিকাশ", "Nagad" to "নগদ (Nagad)", "Bank" to "ব্যাংক", "Other" to "অন্যান্য")
    val productCategories = listOf("Computer Accessories", "Mobile Accessories", "Electrical Products", "LED Bulbs & Lights", "Switch, Socket & Plug", "Wires & Multiplugs", "Other Products")
    val expenseCategories = listOf("দোকান ভাড়া", "বিদ্যুৎ বিল", "ইন্টারনেট বিল", "কর্মচারীর বেতন", "যাতায়াত", "খাবার", "মালামাল পরিবহন", "মেরামত", "অন্যান্য খরচ")
    val units = listOf("পিস", "ডজন", "বক্স", "প্যাকেট", "মিটার", "সেট", "রিম")
    val services = listOf("ফটোকপি", "সাদা-কালো প্রিন্ট", "রঙিন প্রিন্ট", "স্ক্যানিং", "লেমিনেশন", "পাসপোর্ট সাইজ ছবি", "ছবি প্রিন্ট", "ফটো এডিটিং", "ব্যাকগ্রাউন্ড পরিবর্তন", "মোবাইল সার্ভিসিং", "কম্পিউটার সার্ভিসিং", "অনলাইন আবেদন", "ফরম পূরণ")
}
