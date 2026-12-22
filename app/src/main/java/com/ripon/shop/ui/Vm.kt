package com.ripon.shop.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ripon.shop.core.*
import com.ripon.shop.data.*
import com.ripon.shop.util.notifyLowStock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Vm(app: Application) : AndroidViewModel(app) {
    private val db = ShopDb.get(app)
    val repo = Repo(db)
    val backup = Backup(app, db)
    private val settings = SettingsStore(app)

    val data = repo.snapshot.stateIn(viewModelScope, SharingStarted.Eagerly, Snapshot())
    val prefs = settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppPrefs())
    val message = MutableStateFlow<String?>(null)

    fun act(success: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block(); success?.let { message.value = it } }
            catch (e: Exception) { message.value = e.message ?: "কাজটি সম্পন্ন হয়নি" }
        }
    }

    suspend fun savePrefs(p: AppPrefs) = settings.save(p)

    suspend fun saveDoc(input: DocInput): Long {
        val id = repo.saveDoc(input)
        if (input.type == "SALE") {
            val ids = input.lines.mapNotNull { it.productId }.toSet()
            val low = repo.snapshot.first().lowStock().filter { it.id in ids }
            if (low.isNotEmpty()) notifyLowStock(getApplication(), low.joinToString { it.name })
        }
        return id
    }

    suspend fun write(uri: Uri, block: (java.io.OutputStream) -> Unit) = withContext(Dispatchers.IO) {
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use(block) ?: error("ফাইল লেখা যায়নি")
    }
    suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("ফাইল পড়া যায়নি")
    }

    fun exportBackup(uri: Uri) = act("ব্যাকআপ সংরক্ষিত হয়েছে") {
        val text = withContext(Dispatchers.IO) { backup.export(prefs.value) }
        write(uri) { it.write(text.toByteArray()) }
        savePrefs(prefs.value.copy(lastBackup = System.currentTimeMillis()))
    }

    private suspend fun restoreText(text: String) {
        val restored = withContext(Dispatchers.IO) { backup.safetyCopy(prefs.value); backup.restore(text, prefs.value) }
        savePrefs(restored)
    }
    fun restore(uri: Uri) = act("ডাটা পুনরুদ্ধার হয়েছে") { restoreText(read(uri)) }
    fun undoRestore() = act("আগের ডাটা ফিরিয়ে আনা হয়েছে") {
        restoreText(withContext(Dispatchers.IO) { backup.latestSafetyCopy() } ?: error("কোনো নিরাপত্তা কপি নেই"))
    }
    fun reset() = act("সব হিসাব মুছে ফেলা হয়েছে") {
        withContext(Dispatchers.IO) { backup.safetyCopy(prefs.value); backup.reset() }
    }
}
