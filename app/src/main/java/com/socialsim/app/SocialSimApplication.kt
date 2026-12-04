package com.socialsim.app

import android.app.Application
import com.socialsim.app.ai.autonomy.AutonomyScheduler

/**
 * SocialSim application entry point.
 *
 * Starts background autonomy settings observation when
 * the application process is created.
 */
class SocialSimApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        AutonomyScheduler.startObserving(
            applicationContext
        )
    }
}
