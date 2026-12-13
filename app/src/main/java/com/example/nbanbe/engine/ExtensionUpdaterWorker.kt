package com.example.nbanbe.engine

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.nbanbe.NbanbeApplication
import java.util.concurrent.TimeUnit

class ExtensionUpdaterWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NbanbeApplication ?: return Result.failure()
        return try {
            val success = app.geckoEngineManager.ensureAdBlockerInstalled(forceCheck = true)
            if (success) Result.success() else Result.retry()
        } catch (e: Exception) {
            Log.e(TAG, "Extension update worker failed", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "ExtensionUpdaterWorker"
        private const val PERIODIC_WORK_NAME = "nbanbe_adblocker_periodic_update"

        fun schedulePeriodicUpdate(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<ExtensionUpdaterWorker>(
                repeatInterval = 24,
                repeatIntervalTimeUnit = TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
