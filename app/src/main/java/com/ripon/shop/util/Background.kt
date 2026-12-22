package com.ripon.shop.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.ripon.shop.MainActivity
import com.ripon.shop.R
import com.ripon.shop.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

private const val CHANNEL = "shop"

private fun notify(context: Context, id: Int, title: String, text: String) {
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_app).setContentTitle(title)
        .setContentText(text).setContentIntent(open).setAutoCancel(true).build()
    try { NotificationManagerCompat.from(context).notify(id, n) } catch (_: SecurityException) {}
}

fun notifyLowStock(context: Context, names: String) = notify(context, 1, "স্টক কমে গেছে", names)

class BackupReminder(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val p = SettingsStore(applicationContext).flow.first()
        if (p.reminder && System.currentTimeMillis() - p.lastBackup > TimeUnit.DAYS.toMillis(p.reminderDays.toLong()))
            notify(applicationContext, 2, "ব্যাকআপ নিন", "দোকানের হিসাবের ব্যাকআপ নেওয়ার সময় হয়েছে")
        return Result.success()
    }
}

fun setupBackground(context: Context) {
    context.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, "দোকানের বিজ্ঞপ্তি", NotificationManager.IMPORTANCE_DEFAULT))
    WorkManager.getInstance(context).enqueueUniquePeriodicWork("backup-reminder", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<BackupReminder>(1, TimeUnit.DAYS).setInitialDelay(1, TimeUnit.DAYS).build())
}

/** ছবি ছোট করে অ্যাপের ভেতরে রাখা, যেন ব্যাকআপ হালকা থাকে */
suspend fun saveImage(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    fun decode(o: BitmapFactory.Options) = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    decode(bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
    val bitmap = decode(BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("ছবি পড়া যায়নি")
    val file = File(File(context.filesDir, "images").apply { mkdirs() }, "img-${System.currentTimeMillis()}.jpg")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    file.path
}
