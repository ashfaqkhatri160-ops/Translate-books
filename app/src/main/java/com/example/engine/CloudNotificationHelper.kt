package com.example.engine

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Posts real Android status-bar notifications when a polled GitHub Actions Cloud build finishes.
 * Checks POST_NOTIFICATIONS runtime permission safely on Android 13+ (API 33+).
 */
object CloudNotificationHelper {

    private const val CHANNEL_ID = "apkforge_cloud_builds"
    private const val CHANNEL_NAME = "Cloud Build Alerts"

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Alerts when GitHub Actions cloud APK builds succeed or fail."
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun notifyBuildFinished(
        context: Context,
        runId: Long,
        runNumber: Int,
        repoFullName: String,
        conclusion: String,
    ) {
        if (!hasPermission(context)) return
        runCatching {
            ensureChannel(context)
            val ok = conclusion.equals("success", ignoreCase = true)
            val title = if (ok) {
                "Cloud Build #$runNumber Succeeded"
            } else {
                "Cloud Build #$runNumber ${conclusion.ifBlank { "Finished" }}"
            }
            val body = if (ok) {
                "$repoFullName finished compiling. Open Cloud tab to download your APK."
            } else {
                "$repoFullName ended with status '$conclusion'. Open Cloud tab to inspect logs."
            }
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(runId.toInt(), notif)
        }
    }
}
