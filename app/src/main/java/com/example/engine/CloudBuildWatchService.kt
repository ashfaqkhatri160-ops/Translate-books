package com.example.engine

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Persistent background Cloud CI build watcher built on Android JobScheduler (zero extra dependencies).
 * Periodically polls GitHub Actions workflow runs and fires status-bar notifications when builds complete.
 */
class CloudBuildWatchService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        scope.launch {
            try {
                val ctx = applicationContext
                val settings = StudioPreferences.load(ctx)
                if (!settings.notifyCloudBuildDone) return@launch
                val auth = SecureTokenStore.load(ctx)
                if (auth.githubToken.isBlank() || auth.selectedOwner.isBlank() || auth.selectedRepo.isBlank()) {
                    return@launch
                }
                if (!CloudBuildEngine.isOnline(ctx)) return@launch

                val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val lastNotifiedId = prefs.getLong(KEY_LAST_NOTIFIED_RUN_ID, -1L)
                val runs = runCatching {
                    CloudBuildEngine.fetchRuns(auth.githubToken, auth.selectedOwner, auth.selectedRepo)
                }.getOrDefault(emptyList())

                val newestCompleted = runs.firstOrNull { it.status == "completed" }
                if (newestCompleted != null && newestCompleted.id != lastNotifiedId) {
                    if (lastNotifiedId != -1L) {
                        CloudNotificationHelper.notifyBuildFinished(
                            context = ctx,
                            runId = newestCompleted.id,
                            runNumber = newestCompleted.runNumber,
                            repoFullName = "${auth.selectedOwner}/${auth.selectedRepo}",
                            conclusion = newestCompleted.conclusion,
                        )
                    }
                    prefs.edit().putLong(KEY_LAST_NOTIFIED_RUN_ID, newestCompleted.id).apply()
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        scope.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 42089
        private const val PREFS_NAME = "apkforge_cloud_watcher"
        private const val KEY_LAST_NOTIFIED_RUN_ID = "last_notified_run_id"
        private const val PERIODIC_INTERVAL_MS = 15 * 60 * 1000L // Android minimum 15 min

        fun schedule(context: Context): Boolean {
            return runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return false
                val component = ComponentName(context, CloudBuildWatchService::class.java)
                val info = JobInfo.Builder(JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIODIC_INTERVAL_MS)
                    .build()
                scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
            }.getOrDefault(false)
        }

        fun cancel(context: Context) {
            runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                scheduler?.cancel(JOB_ID)
            }
        }

        fun isScheduled(context: Context): Boolean {
            return runCatching {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                    ?: return false
                scheduler.allPendingJobs.any { it.id == JOB_ID }
            }.getOrDefault(false)
        }
    }
}
