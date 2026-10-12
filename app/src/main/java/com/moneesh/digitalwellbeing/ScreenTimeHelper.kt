package com.moneesh.digitalwellbeing

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import java.util.Calendar

object ScreenTimeHelper {

    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE)
                as AppOpsManager

        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )

        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun getTodayScreenTimeMinutes(context: Context): Long {
        if (!hasUsageAccess(context)) return -1L

        val usageStatsManager = context.getSystemService(
            Context.USAGE_STATS_SERVICE
        ) as UsageStatsManager

        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val startOfDay = calendar.timeInMillis
        val now = System.currentTimeMillis()

        val stats = usageStatsManager.queryAndAggregateUsageStats(
            startOfDay,
            now
        )


        val totalForegroundMillis = stats.values.sumOf {
            it.totalTimeInForeground
        }

        stats.values
            .filter { it.totalTimeInForeground > 0 }
            .sortedByDescending { it.totalTimeInForeground }
            .take(10)
            .forEach {
                android.util.Log.d(
                    "ScreenTimeDebug",
                    "Package usage: ${it.packageName}, " +
                            "minutes=${it.totalTimeInForeground / 60_000L}"
                )
            }

        android.util.Log.d(
            "ScreenTimeDebug",
            "Packages: ${stats.size}, " +
                    "Total foreground minutes: ${totalForegroundMillis / 60_000L}"
        )
        return totalForegroundMillis / 60_000L
    }
}


