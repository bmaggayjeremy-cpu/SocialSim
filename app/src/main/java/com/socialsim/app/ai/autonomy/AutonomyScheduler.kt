package com.socialsim.app.ai.autonomy

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.socialsim.app.data.repository.AutonomySettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Manages SocialSim's persistent background autonomy schedule.
 *
 * The scheduler observes saved autonomy settings and
 * automatically updates or cancels the periodic worker.
 */
object AutonomyScheduler {

    private const val UNIQUE_WORK_NAME =
        "socialsim_background_autonomy"

    private val schedulerScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var observationStarted = false

    /**
     * Starts observing autonomy settings.
     *
     * This should be called once when the application starts.
     */
    fun startObserving(context: Context) {

        if (observationStarted) {
            return
        }

        synchronized(this) {

            if (observationStarted) {
                return
            }

            observationStarted = true

            val appContext = context.applicationContext

            schedulerScope.launch {

                val settingsStore =
                    AutonomySettingsStore(appContext)

                val workManager =
                    WorkManager.getInstance(appContext)

                settingsStore.settings.collectLatest { settings ->

                    if (!settings.isEnabled) {

                        // Global pause cancels scheduled autonomy.
                        workManager.cancelUniqueWork(
                            UNIQUE_WORK_NAME
                        )

                        // Do not accumulate offline time while paused.
                        CatchUpSimulator(appContext)
                            .resetCheckpoint()

                    } else {

                        val intervalMinutes =
                            settings.intervalMinutes.coerceIn(
                                AutonomySettingsStore.MIN_INTERVAL_MINUTES,
                                AutonomySettingsStore.MAX_INTERVAL_MINUTES
                            )

                        val workRequest =
                            PeriodicWorkRequestBuilder<AutonomyWorker>(
                                intervalMinutes.toLong(),
                                TimeUnit.MINUTES
                            ).build()

                        // UPDATE prevents duplicate periodic schedules.
                        workManager.enqueueUniquePeriodicWork(
                            UNIQUE_WORK_NAME,
                            ExistingPeriodicWorkPolicy.UPDATE,
                            workRequest
                        )
                    }
                }
            }
        }
    }
}
