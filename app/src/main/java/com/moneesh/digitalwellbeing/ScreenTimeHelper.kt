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
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false

        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )

        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Calculates today's screen time and per-app usage.
     * Uses aggregated usage statistics for user-facing applications,
     * filtering out system daemons, input methods, and background overlays.
     * Clamps the result strictly within [0, 1440] and bounded by elapsed minutes today.
     */
    fun getTodayScreenTimeData(context: Context): ScreenTimeData {
        if (!hasUsageAccess(context)) {
            return ScreenTimeData(totalMinutes = -1L, appUsageMinutes = emptyMap())
        }

        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return ScreenTimeData(totalMinutes = -1L, appUsageMinutes = emptyMap())

        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val startOfDay = calendar.timeInMillis
        val now = System.currentTimeMillis()
        if (now <= startOfDay) {
            return ScreenTimeData(totalMinutes = 0L, appUsageMinutes = emptyMap())
        }

        val maxAllowedMinutes = ((now - startOfDay) / 60_000L).coerceIn(0L, 1440L)

        val stats = usageStatsManager.queryAndAggregateUsageStats(startOfDay, now)
        if (stats.isNullOrEmpty()) {
            return ScreenTimeData(totalMinutes = 0L, appUsageMinutes = emptyMap())
        }

        val packageManager = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePackage = try {
            packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }

        // System packages to exclude from screen-time counting
        val ignoredPackages = setOf(
            "com.android.systemui",
            "com.google.android.inputmethod.latin",
            "android"
        )

        val appUsageMap = mutableMapOf<String, Int>()
        var totalForegroundMillis = 0L

        stats.values.forEach { usage ->
            val pkg = usage.packageName
            val time = usage.totalTimeInForeground

            if (time > 0 && pkg != homePackage && pkg !in ignoredPackages) {
                val hasLauncherIntent = try {
                    packageManager.getLaunchIntentForPackage(pkg) != null
                } catch (_: Exception) {
                    false
                }

                // Count user launchable apps or user-facing packages with active time
                if (hasLauncherIntent || time >= 60_000L) {
                    val minutes = (time / 60_000L).toInt()
                    if (minutes > 0) {
                        appUsageMap[pkg] = minutes
                    }
                    totalForegroundMillis += time
                }
            }
        }

        // Calculate total minutes clamped to maximum possible elapsed today
        val totalMinutes = (totalForegroundMillis / 60_000L).coerceIn(0L, maxAllowedMinutes)

        return ScreenTimeData(
            totalMinutes = totalMinutes,
            appUsageMinutes = appUsageMap
        )
    }

    fun getTodayScreenTimeMinutes(context: Context): Long {
        return getTodayScreenTimeData(context).totalMinutes
    }
}



