package com.echoread.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import com.echoread.app.data.Prefs

class EchoReadApp : Application() {

    companion object {
        /**
         * Number of EchoRead activities currently resumed. OverlayService
         * consults this right after starting so it never draws over its own
         * UI when the app is already in the foreground.
         */
        @Volatile
        var resumedActivities = 0
            private set
    }

    override fun onCreate() {
        super.onCreate()
        // Apply the saved theme before any activity inflates.
        AppCompatDelegate.setDefaultNightMode(Prefs.get(this).themeMode)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) {
                resumedActivities++
            }
            override fun onActivityPaused(activity: Activity) {
                if (resumedActivities > 0) resumedActivities--
            }
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}