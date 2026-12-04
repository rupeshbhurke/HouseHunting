package com.rupeshbhurke.househunter.core.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs a backup through WorkManager, so it carries on when the screen is closed and the daily
 * one runs with the app shut. Dependencies come through a Hilt entry point, which keeps the
 * default WorkManager setup (no custom worker factory needed).
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun backupManager(): BackupManager
    }

    override suspend fun doWork(): Result {
        val manager = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).backupManager()
        return try {
            manager.backup { setProgress(workDataOf(DONE to it.done, TOTAL to it.total)) }
            Result.success()
        } catch (e: BackupFailure) {
            // Only a dropped connection is worth trying again; the rest need the user.
            if (e.error == BackupError.NETWORK && runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val DONE = "done"
        const val TOTAL = "total"
    }
}

/** A "Back up now" run as the screen sees it. */
sealed interface BackupRun {
    data object Idle : BackupRun
    data class Running(val progress: BackupProgress?) : BackupRun
}

@Singleton
class BackupScheduler @Inject constructor(
    @param:ApplicationContext context: Context,
    private val prefs: BackupPrefs,
) {
    private val work = WorkManager.getInstance(context)

    fun backupNow() {
        val request = OneTimeWorkRequestBuilder<BackupWorker>()
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .build()
        work.enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
    }

    /** Daily, on Wi-Fi (an unmetered network) and not on a low battery, since videos can be large. */
    fun setAutoBackup(on: Boolean) {
        prefs.setAutoBackup(on)
        if (on) {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints(requiredNetworkType = NetworkType.UNMETERED, requiresBatteryNotLow = true))
                .build()
            work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.UPDATE, request)
        } else {
            work.cancelUniqueWork(DAILY)
        }
    }

    fun observeNow(): Flow<BackupRun> = work.getWorkInfosForUniqueWorkFlow(NOW).map { infos ->
        val info = infos.firstOrNull { !it.state.isFinished } ?: return@map BackupRun.Idle
        val total = info.progress.getInt(BackupWorker.TOTAL, 0)
        BackupRun.Running(
            if (info.state == WorkInfo.State.RUNNING && total > 0) {
                BackupProgress(info.progress.getInt(BackupWorker.DONE, 0), total)
            } else {
                null
            },
        )
    }

    private companion object {
        const val NOW = "backup-now"
        const val DAILY = "backup-daily"
    }
}
