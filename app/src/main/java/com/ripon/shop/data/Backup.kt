package com.ripon.shop.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** সব টেবিল, সেটিংস ও ছবি একটি JSON ফাইলে। পুনরুদ্ধার হয় একটি transaction-এ: সব অথবা কিছুই না। */
class Backup(private val context: Context, private val db: ShopDb) {
    // parent টেবিল আগে
    private val tables = listOf("parties", "products", "docs", "lines", "expenses", "payments", "stock_moves", "audit")
    private val images get() = File(context.filesDir, "images").apply { mkdirs() }

    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun export(prefs: AppPrefs): String {
        val data = JSONObject()
        val sql = db.openHelper.writableDatabase
        db.runInTransaction {
            for (t in tables) {
                val arr = JSONArray()
                sql.query("SELECT * FROM `$t`").use { c ->
                    while (c.moveToNext()) {
                        val o = JSONObject()
                        for (i in 0 until c.columnCount) o.put(c.getColumnName(i), when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            else -> c.getString(i)
                        })
                        arr.put(o)
                    }
                }
                data.put(t, arr)
            }
        }
        val files = JSONObject()
        images.listFiles()?.forEach { files.put(it.name, Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
        data.put("_images", files)
        data.put("_shop", JSONObject().put("shopName", prefs.shopName).put("address", prefs.address).put("phone", prefs.phone)
            .put("logo", File(prefs.logo).name).put("method", prefs.method).put("prefix", prefs.prefix).put("footer", prefs.footer))
        val body = data.toString()
        return JSONObject().put("app", "ripon-shop").put("schema", 1).put("created", System.currentTimeMillis())
            .put("sha256", sha(body)).put("data", body).toString()
    }

    /** ভুল বা নষ্ট ফাইল হলে কিছু বদলানোর আগেই থামে। */
    fun restore(text: String, current: AppPrefs): AppPrefs {
        val root = runCatching { JSONObject(text) }.getOrElse { error("এটি ব্যাকআপ ফাইল নয়") }
        require(root.optString("app") == "ripon-shop") { "এই অ্যাপের ব্যাকআপ নয়" }
        require(root.optInt("schema") == 1) { "ব্যাকআপের সংস্করণ সমর্থিত নয়" }
        val body = root.getString("data")
        require(sha(body) == root.getString("sha256")) { "ফাইলটি নষ্ট বা পরিবর্তিত" }
        val data = JSONObject(body)
        tables.forEach { require(data.has(it)) { "টেবিল অনুপস্থিত: $it" } }

        val files = data.getJSONObject("_images")
        for (name in files.keys()) {
            require(name == File(name).name && !name.startsWith(".")) { "ভুল ফাইলের নাম" }
            File(images, name).writeBytes(Base64.decode(files.getString(name), Base64.NO_WRAP))
        }

        val sql = db.openHelper.writableDatabase
        db.runInTransaction {
            tables.reversed().forEach { sql.execSQL("DELETE FROM `$it`") }
            for (t in tables) {
                val columns = sql.query("SELECT * FROM `$t` LIMIT 0").use { it.columnNames.toSet() }
                val arr = data.getJSONArray(t)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val v = ContentValues()
                    for (k in o.keys()) {
                        require(k in columns) { "অজানা কলাম: $k" }
                        when (val x = o.get(k)) {
                            JSONObject.NULL -> v.putNull(k)
                            is Number -> v.put(k, x.toLong())
                            else -> v.put(k, x.toString())
                        }
                    }
                    sql.insert(t, SQLiteDatabase.CONFLICT_ABORT, v)
                }
            }
            sql.query("PRAGMA foreign_key_check").use { require(it.count == 0) { "ডাটার সম্পর্ক সঠিক নয়" } }
        }
        val s = data.getJSONObject("_shop")
        val logo = s.optString("logo")
        return current.copy(shopName = s.getString("shopName"), address = s.getString("address"), phone = s.getString("phone"),
            logo = if (logo.isEmpty()) "" else File(images, logo).path, method = s.getString("method"),
            prefix = s.getString("prefix"), footer = s.getString("footer"))
    }

    /** পুনরুদ্ধার/রিসেটের আগে ফোনেই একটি নিরাপত্তা কপি */
    fun safetyCopy(prefs: AppPrefs) {
        val dir = File(context.filesDir, "safety").apply { mkdirs() }
        File(dir, "before-${System.currentTimeMillis()}.json").writeText(export(prefs))
        dir.listFiles()?.sortedByDescending { it.name }?.drop(5)?.forEach { it.delete() }
    }
    fun latestSafetyCopy(): String? =
        File(context.filesDir, "safety").listFiles()?.maxByOrNull { it.name }?.readText()

    fun reset() {
        val sql = db.openHelper.writableDatabase
        db.runInTransaction { tables.reversed().forEach { sql.execSQL("DELETE FROM `$it`") } }
        images.listFiles()?.forEach { it.delete() }
    }
}
