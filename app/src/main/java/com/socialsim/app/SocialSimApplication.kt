package com.socialsim.app

import android.app.Application
import com.socialsim.app.ai.autonomy.AutonomyScheduler
import com.socialsim.app.ai.autonomy.LiveAutonomyRuntime
import com.socialsim.app.ai.runtime.LlamaRuntimeStatusHub
import com.socialsim.app.ai.presence.CharacterPresenceScheduler
import com.socialsim.app.notifications.SocialNotificationManager

/**
 * SocialSim application entry point.
 *
 * Initializes notification channels and starts the background
 * schedulers for autonomous character activity and fictional
 * character presence.
 */
class SocialSimApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Discard process-local runtime display state before schedulers start.
        LlamaRuntimeStatusHub.resetForApplicationStart()

        // Initialize notification channels.
        SocialNotificationManager.initialize(
            applicationContext
        )

        // Preserve the existing background autonomy scheduler.
        AutonomyScheduler.startObserving(
            applicationContext
        )

        // Start the foreground-only live autonomy runtime.
        LiveAutonomyRuntime.register(this)

        // Preserve periodic fictional character presence updates.
        CharacterPresenceScheduler.start(
            applicationContext
        )

        // Refresh presence once after application startup instead
        // of waiting for the first periodic WorkManager interval.
        CharacterPresenceScheduler.scheduleImmediateRefresh(
            applicationContext
        )
    }
}
