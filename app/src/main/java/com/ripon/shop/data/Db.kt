package com.ripon.shop.data

import android.content.Context
import androidx.room.*
import com.ripon.shop.core.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ShopDao {
    @Query("SELECT * FROM parties ORDER BY name") fun parties(): Flow<List<Party>>
    @Query("SELECT * FROM products ORDER BY name") fun products(): Flow<List<Product>>
    @Query("SELECT * FROM docs ORDER BY time DESC, id DESC") fun docs(): Flow<List<Doc>>
    @Query("SELECT * FROM lines ORDER BY id") fun lines(): Flow<List<Line>>
    @Query("SELECT * FROM payments ORDER BY time DESC, id DESC") fun payments(): Flow<List<Payment>>
    @Query("SELECT * FROM expenses ORDER BY time DESC, id DESC") fun expenses(): Flow<List<Expense>>
    @Query("SELECT * FROM stock_moves ORDER BY time DESC, id DESC") fun moves(): Flow<List<StockMove>>
    @Query("SELECT * FROM audit ORDER BY id DESC") fun audit(): Flow<List<Audit>>

    @Query("SELECT * FROM parties WHERE id = :id") suspend fun party(id: Long): Party?
    @Query("SELECT * FROM products WHERE id = :id") suspend fun product(id: Long): Product?
    @Query("SELECT * FROM docs WHERE id = :id") suspend fun doc(id: Long): Doc?
    @Query("SELECT * FROM lines WHERE docId = :id") suspend fun linesOf(id: Long): List<Line>
    @Query("SELECT * FROM payments WHERE docId = :id AND voided = 0") suspend fun docPayments(id: Long): List<Payment>
    @Query("SELECT * FROM payments WHERE expenseId = :id AND voided = 0") suspend fun expensePayments(id: Long): List<Payment>
    @Query("SELECT * FROM payments WHERE id = :id") suspend fun payment(id: Long): Payment?
    @Query("SELECT COUNT(*) FROM payments WHERE uid = :uid") suspend fun paymentExists(uid: String): Int
    @Query("SELECT COUNT(*) FROM docs WHERE uid = :uid") suspend fun docExists(uid: String): Int
    @Query("SELECT * FROM expenses WHERE id = :id") suspend fun expense(id: Long): Expense?
    @Query("SELECT COUNT(*) FROM expenses WHERE uid = :uid") suspend fun expenseExists(uid: String): Int
    @Query("SELECT IFNULL(MAX(id), 0) FROM docs") suspend fun maxDocId(): Long

    @Insert suspend fun insert(x: Party): Long
    @Insert suspend fun insert(x: Product): Long
    @Insert suspend fun insert(x: Doc): Long
    @Insert suspend fun insert(x: Line): Long
    @Insert suspend fun insert(x: Payment): Long
    @Insert suspend fun insert(x: Expense): Long
    @Insert suspend fun insert(x: StockMove): Long
    @Insert suspend fun insert(x: Audit): Long
    @Update suspend fun update(x: Party)
    @Update suspend fun update(x: Product)
    @Update suspend fun update(x: Doc)
    @Update suspend fun update(x: Payment)
    @Update suspend fun update(x: Expense)
    // শুধু মেমো সম্পাদনার সময়; পুরনো লাইনগুলো আগে audit-এ লেখা হয়।
    @Query("DELETE FROM lines WHERE docId = :id") suspend fun clearLines(id: Long)
}

/** সংস্করণ বাড়ালে অবশ্যই Migration যোগ করুন। destructive migration ইচ্ছা করেই নেই। */
@Database(
    entities = [Party::class, Product::class, Doc::class, Line::class, Payment::class, Expense::class, StockMove::class, Audit::class],
    version = 1,
)
abstract class ShopDb : RoomDatabase() {
    abstract fun dao(): ShopDao

    companion object {
        @Volatile private var instance: ShopDb? = null
        fun get(context: Context): ShopDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ShopDb::class.java, "shop.db").build().also { instance = it }
        }
    }
}
