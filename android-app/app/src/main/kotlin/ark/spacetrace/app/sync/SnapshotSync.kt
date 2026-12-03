package ark.spacetrace.app.sync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ark.spacetrace.app.BuildConfig
import ark.spacetrace.app.container
import ark.spacetrace.app.data.UpdatePolicy
import ark.spacetrace.catalog.SnapshotUpdater
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Device refresh of the catalogue snapshot: at most once a day, non-exact (WorkManager), only on
 * the network type the parent allowed. Separate from the server's provider polling.
 */
class SnapshotSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return when (applicationContext.container.catalog.refresh()) {
            is SnapshotUpdater.Outcome.Installed, is SnapshotUpdater.Outcome.AlreadyCurrent, SnapshotUpdater.Outcome.NotConfigured -> Result.success()
            // Keep the last good snapshot; WorkManager retries later with backoff.
            is SnapshotUpdater.Outcome.Failed -> Result.retry()
        }
    }
}

object SnapshotSync {
    private const val NAME = "catalog-refresh"

    /**
     * Scheduling is best effort: if WorkManager cannot be reached (it is not initialised, for
     * example under a JVM test runner), the failure is logged and the app carries on with the data
     * it has. Starting the app must never depend on background refresh (brief §2).
     */
    fun applyPolicyAsync(context: Context) {
        val logOnly = CoroutineExceptionHandler { _, e -> Log.w("ArkSync", "could not apply the refresh policy", e) }
        CoroutineScope(SupervisorJob() + Dispatchers.Default + logOnly).launch {
            val policy = context.container.settings.settings.first().updatePolicy
            apply(context, policy)
        }
    }

    fun apply(context: Context, policy: UpdatePolicy) {
        val wm = WorkManager.getInstance(context)
        if (BuildConfig.SNAPSHOT_BASE_URL.isBlank() || policy == UpdatePolicy.OFF) {
            wm.cancelUniqueWork(NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (policy == UpdatePolicy.UNMETERED_ONLY) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<SnapshotSyncWorker>(24, TimeUnit.HOURS, 6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
