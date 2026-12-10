
package com.moneesh.digitalwellbeing

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import java.util.Calendar

data class ScreenTimeData(
    val totalMinutes: Long,
    val appUsageMinutes: Map<String, Int>
)

object ScreenTimeHelper {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(
            Context.APP_OPS_SERVICE
        ) as? AppOpsManager ?: return false

        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )

        return mode == AppOpsManager.MODE_ALLOWED
    }

    @Suppress("DEPRECATION")
    fun getTodayScreenTimeData(
        context: Context
    ): ScreenTimeData {

        if (!hasUsageAccess(context)) {
            return ScreenTimeData(-1L, emptyMap())
        }

        val manager = context.getSystemService(
            Context.USAGE_STATS_SERVICE
        ) as? UsageStatsManager
            ?: return ScreenTimeData(-1L, emptyMap())

        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val startOfDay = calendar.timeInMillis
        val now = System.currentTimeMillis()

        if (now <= startOfDay) {
            return ScreenTimeData(0L, emptyMap())
        }

        // Look back to reconstruct sessions crossing midnight.
        calendar.add(Calendar.DAY_OF_YEAR, -1)
        val queryStart = calendar.timeInMillis

        val events = manager.queryEvents(queryStart, now)
            ?: return ScreenTimeData(-1L, emptyMap())

        val homeIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)

        val homePackage = context.packageManager
            .resolveActivity(
                homeIntent,
                PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName

        val ignoredPackages = setOf(
            "android",
            "com.android.systemui",
            "com.google.android.inputmethod.latin"
        )

        val activeActivities =
            mutableMapOf<String, MutableSet<String>>()

        val appUsageMillis = mutableMapOf<String, Long>()

        var totalMillis = 0L
        var lastTimestamp = queryStart
        var screenInteractive = true
        var deviceLocked = false

        fun accumulate(until: Long) {

            val from = maxOf(lastTimestamp, startOfDay)
            val to = minOf(until, now)

            if (to > from &&
                screenInteractive &&
                !deviceLocked
            ) {
                val activePackages = activeActivities
                    .filter { (pkg, activities) ->
                        activities.isNotEmpty() &&
                                pkg != homePackage &&
                                pkg !in ignoredPackages
                    }.keys

                if (activePackages.isNotEmpty()) {
                    val duration = to - from

                    // Count overlapping app usage only once
                    // in the overall screen-time total.
                    totalMillis += duration

                    for (pkg in activePackages) {
                        appUsageMillis[pkg] =
                            (appUsageMillis[pkg] ?: 0L) +
                                    duration
                    }
                }
            }

            lastTimestamp = maxOf(lastTimestamp, until)
        }

        val event = UsageEvents.Event()

        while (events.hasNextEvent()) {

            events.getNextEvent(event)

            accumulate(event.timeStamp)

            val pkg = event.packageName ?: ""
            val activity = event.className ?: pkg

            when (event.eventType) {

                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    if (pkg.isNotEmpty()) {
                        activeActivities
                            .getOrPut(pkg) { mutableSetOf() }
                            .add(activity)
                    }
                }

                UsageEvents.Event.ACTIVITY_PAUSED,
                UsageEvents.Event.ACTIVITY_STOPPED -> {
                    activeActivities[pkg]?.remove(activity)

                    if (activeActivities[pkg]
                            ?.isEmpty() == true
                    ) {
                        activeActivities.remove(pkg)
                    }
                }

                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    screenInteractive = true
                }

                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    screenInteractive = false
                }

                UsageEvents.Event.KEYGUARD_SHOWN -> {
                    deviceLocked = true
                }

                UsageEvents.Event.KEYGUARD_HIDDEN -> {
                    deviceLocked = false
                }

                UsageEvents.Event.DEVICE_SHUTDOWN,
                UsageEvents.Event.DEVICE_STARTUP -> {
                    activeActivities.clear()
                    screenInteractive = false
                }
            }
        }

        // Include sessions that are still active.
        accumulate(now)

        val appUsageMinutes = appUsageMillis
            .mapValues { (_, millis) ->
                (millis / 60_000L).toInt()
            }
            .filterValues { it > 0 }
        return ScreenTimeData(
            totalMinutes = totalMillis / 60_000L,
            appUsageMinutes = appUsageMinutes
        )
    }
    fun getTodayScreenTimeMinutes(context: Context): Long {
        return getTodayScreenTimeData(context).totalMinutes
    }
}
