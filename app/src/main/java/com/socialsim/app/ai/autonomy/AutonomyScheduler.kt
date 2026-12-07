package com.socialsim.app.ai.autonomy

import android.content.Context

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

import com.socialsim.app.data.repository.AutonomySettingsStore

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

import java.util.concurrent.TimeUnit

/**
 * Manages SocialSim's persistent background autonomy schedule.
 *
 * Responsibilities:
 * - Keeps the periodic background schedule synchronized with
 *   the user's selected autonomy interval.
 * - Enqueues an immediate expedited cycle when Global Autonomy
 *   becomes enabled.
 * - Cancels scheduled and pending immediate work when Global
 *   Autonomy is disabled.
 *
 * The foreground LiveAutonomyRuntime remains responsible for
 * fast autonomous activity while the app is active. WorkManager
 * provides the additional persistent background execution path.
 */
object AutonomyScheduler {

    private const val UNIQUE_WORK_NAME =
        "socialsim_background_autonomy"

    private const val IMMEDIATE_WORK_NAME =
        "socialsim_immediate_autonomy"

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

                /*
                 * null means this is the first settings emission.
                 * Remembering the previous state prevents an
                 * interval change from repeatedly scheduling
                 * additional immediate cycles.
                 */
                var previousEnabled: Boolean? = null

                settingsStore.settings.collect { settings ->

                    if (!settings.isEnabled) {

                        // Global pause cancels scheduled autonomy.
                        workManager.cancelUniqueWork(
                            UNIQUE_WORK_NAME
                        )

                        // Also cancel a pending immediate cycle.
                        workManager.cancelUniqueWork(
                            IMMEDIATE_WORK_NAME
                        )

                        // Do not accumulate offline time while paused.
                        CatchUpSimulator(appContext)
                            .resetCheckpoint()

                        previousEnabled = false

                    } else {

                        val intervalMinutes =
                            settings.intervalMinutes.coerceIn(
                                AutonomySettingsStore.MIN_INTERVAL_MINUTES,
                                AutonomySettingsStore.MAX_INTERVAL_MINUTES
                            )

                        val periodicRequest =
                            PeriodicWorkRequestBuilder<AutonomyWorker>(
                                intervalMinutes.toLong(),
                                TimeUnit.MINUTES
                            ).build()

                        /*
                         * UPDATE modifies the existing unique periodic
                         * schedule instead of creating another schedule.
                         *
                         * This also applies interval changes immediately
                         * to the next scheduled execution.
                         */
                        workManager.enqueueUniquePeriodicWork(
                            UNIQUE_WORK_NAME,
                            ExistingPeriodicWorkPolicy.UPDATE,
                            periodicRequest
                        )

                        /*
                         * Enqueue one immediate cycle on the initial
                         * enabled state or when Global Autonomy changes
                         * from OFF to ON.
                         *
                         * Interval changes while already enabled do not
                         * enqueue another immediate cycle.
                         */
                        if (previousEnabled != true) {

                            val immediateRequest =
                                OneTimeWorkRequestBuilder<AutonomyWorker>()
                                    .setInputData(
                                        workDataOf(
                                            AutonomyWorker.INPUT_MANUAL_CYCLE to true
                                        )
                                    )
                                    .setExpedited(
                                        OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST
                                    )
                                    .build()

                            /*
                             * REPLACE ensures a newly enabled session
                             * receives a fresh immediate request rather
                             * than retaining an older pending request.
                             */
                            workManager.enqueueUniqueWork(
                                IMMEDIATE_WORK_NAME,
                                ExistingWorkPolicy.REPLACE,
                                immediateRequest
                            )
                        }

                        previousEnabled = true
                    }
                }
            }
        }
    }
}
