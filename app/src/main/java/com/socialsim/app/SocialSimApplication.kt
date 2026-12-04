package com.socialsim.app

import android.app.Application
import com.socialsim.app.ai.autonomy.AutonomyScheduler
import com.socialsim.app.notifications.SocialNotificationManager

/**
 * SocialSim application entry point.
 *
 * Starts background autonomy settings observation and
 * initializes notification channels.
 */
class SocialSimApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        SocialNotificationManager.initialize(
            applicationContext
        )

        AutonomyScheduler.startObserving(
            applicationContext
        )
    }
}
