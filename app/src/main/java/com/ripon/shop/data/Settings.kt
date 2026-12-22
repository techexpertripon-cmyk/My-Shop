package com.ripon.shop.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

data class AppPrefs(
    val shopName: String = "Ripon Computer And Electronics",
    val address: String = "",
    val phone: String = "",
    val logo: String = "",
    val theme: String = "system",
    val method: String = "Cash",
    val prefix: String = "INV",
    val footer: String = "ধন্যবাদ, আবার আসবেন।",
    val reminder: Boolean = true,
    val reminderDays: Int = 3,
    val lastBackup: Long = 0,
) {
    companion object { @Volatile var invoicePrefix = "INV" }
}

class SettingsStore(private val context: Context) {
    private val shopName = stringPreferencesKey("shopName")
    private val address = stringPreferencesKey("address")
    private val phone = stringPreferencesKey("phone")
    private val logo = stringPreferencesKey("logo")
    private val theme = stringPreferencesKey("theme")
    private val method = stringPreferencesKey("method")
    private val prefix = stringPreferencesKey("prefix")
    private val footer = stringPreferencesKey("footer")
    private val reminder = booleanPreferencesKey("reminder")
    private val reminderDays = intPreferencesKey("reminderDays")
    private val lastBackup = longPreferencesKey("lastBackup")

    val flow: Flow<AppPrefs> = context.store.data.map { p ->
        val d = AppPrefs()
        AppPrefs(p[shopName] ?: d.shopName, p[address] ?: d.address, p[phone] ?: d.phone, p[logo] ?: d.logo,
            p[theme] ?: d.theme, p[method] ?: d.method, p[prefix] ?: d.prefix, p[footer] ?: d.footer,
            p[reminder] ?: d.reminder, p[reminderDays] ?: d.reminderDays, p[lastBackup] ?: 0L)
            .also { AppPrefs.invoicePrefix = it.prefix }
    }

    suspend fun save(x: AppPrefs) {
        context.store.edit {
            it[shopName] = x.shopName; it[address] = x.address; it[phone] = x.phone; it[logo] = x.logo
            it[theme] = x.theme; it[method] = x.method; it[prefix] = x.prefix; it[footer] = x.footer
            it[reminder] = x.reminder; it[reminderDays] = x.reminderDays; it[lastBackup] = x.lastBackup
        }
    }
}
