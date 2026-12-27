package dev.sifi11.materialisland.service

import android.app.ActivityOptions
import android.app.PendingIntent
import android.os.Build

/** Fires [intent] from the island; Android 14+ requires opting in to background activity starts,
 *  which the island may do because it is a visible overlay the user tapped. */
object PendingIntents {
    @Suppress("DEPRECATION")
    fun sendAllowingBackgroundStart(intent: PendingIntent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return intent.send()
        val options = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        intent.send(null, 0, null, null, null, null, options.toBundle())
    }
}
