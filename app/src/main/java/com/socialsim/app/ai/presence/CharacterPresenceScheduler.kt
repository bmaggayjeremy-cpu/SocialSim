
package com.socialsim.app.ai.presence

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Schedules background fictional-presence refreshes.
 *
 * Presence does not require internet access or an AI model.
 * WorkManager's minimum periodic interval is 15 minutes.
 */
object CharacterPresenceScheduler {

    private const val PERIODIC_WORK_NAME =
        "socialsim_character_presence_refresh"

    private const val IMMEDIATE_WORK_NAME =
        "socialsim_character_presence_immediate_refresh"

    private const val REFRESH_INTERVAL_MINUTES = 15L

    /**
     * Starts or updates the persistent presence refresh schedule.
     *
     * Safe to call whenever the application starts.
     */
    fun start(context: Context) {
        val appContext = context.applicationContext

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        val request =
            PeriodicWorkRequestBuilder<CharacterPresenceWorker>(
                REFRESH_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

        WorkManager.getInstance(appContext)
            .enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
    }

    /**
     * Requests a one-time refresh.
     *
     * This can be called after changing a sleep schedule
     * or requesting a character to wake up.
     */
    fun scheduleImmediateRefresh(context: Context) {
        val appContext = context.applicationContext

        val request =
            OneTimeWorkRequestBuilder<CharacterPresenceWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                        .build()
                )
                .build()

        WorkManager.getInstance(appContext)
            .enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }

    /**
     * Cancels only the periodic presence refresh.
     */
    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(PERIODIC_WORK_NAME)
    }
}
