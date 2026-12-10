package com.moneesh.digitalwellbeing

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Calendar

data class BehaviouralFeatures(
    val totalScreenMinutes: Long,
    val unlockCount: Int,
    val appOpenCount: Int,
    val appSwitchCount: Int,
    val uniqueAppsUsed: Int,
    val appUsageMinutes: Map<String, Int>,
    val sessionCount: Int = 0,
    val averageSessionSeconds: Double = 0.0,
    val longestSessionSeconds: Long = 0L,
    val shortSessionCount: Int = 0,
    val averageSessionGapSeconds: Double = 0.0,
    val nightUsageMinutes: Long = 0L
)

object BehaviouralFeatureExtractor {
    private const val SHORT_SESSION_MS = 60_000L

    private data class PhoneSession(val start: Long, val end: Long) {
        val duration: Long get() = end - start
    }

    @Suppress("DEPRECATION")
    fun extractToday(context: Context): BehaviouralFeatures? {
        if (!ScreenTimeHelper.hasUsageAccess(context)) return null
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE)
                as? UsageStatsManager ?: return null
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = calendar.timeInMillis
        val now = System.currentTimeMillis()
        val queryStart = (calendar.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis
        val events = manager.queryEvents(queryStart, now) ?: return null

        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val homePackage = pm.resolveActivity(homeIntent,
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val homePackages = pm.queryIntentActivities(homeIntent, 0)
            .map { it.activityInfo.packageName }.toSet() + listOfNotNull(homePackage)
        val ignoredPackages = setOf("android", "com.android.systemui",
            "com.google.android.inputmethod.latin")
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchablePackages = pm.queryIntentActivities(launcherIntent, 0)
            .map { it.activityInfo.packageName }.toSet()

        var unlockCount = 0
        var appOpenCount = 0
        var appSwitchCount = 0
        var currentApp: String? = null
        var previousApp: String? = null
        val uniqueApps = mutableSetOf<String>()
        val sessions = mutableListOf<PhoneSession>()
        var screenInteractive = false
        var deviceLocked = true
        var sessionStart: Long? = null

        fun endSession(timestamp: Long) {
            val start = sessionStart ?: return
            val clippedStart = maxOf(start, startOfDay)
            val clippedEnd = minOf(timestamp, now)
            if (clippedEnd > clippedStart) {
                sessions.add(PhoneSession(clippedStart, clippedEnd))
            }
            sessionStart = null
        }
        fun updateSession(timestamp: Long) {
            if (screenInteractive && !deviceLocked) {
                if (sessionStart == null) sessionStart = timestamp
            } else {
                endSession(timestamp)
            }
        }
        fun resetApps() {
            currentApp = null
            previousApp = null
        }

        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val timestamp = event.timeStamp
            val pkg = event.packageName ?: ""
            val isToday = timestamp >= startOfDay
            when (event.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> {
                    screenInteractive = true
                    updateSession(timestamp)
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> {
                    deviceLocked = false
                    if (isToday) unlockCount++
                    updateSession(timestamp)
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    screenInteractive = false
                    endSession(timestamp)
                    resetApps()
                }
                UsageEvents.Event.KEYGUARD_SHOWN -> {
                    deviceLocked = true
                    endSession(timestamp)
                    resetApps()
                }
                UsageEvents.Event.DEVICE_SHUTDOWN,
                UsageEvents.Event.DEVICE_STARTUP -> {
                    endSession(timestamp)
                    screenInteractive = false
                    deviceLocked = true
                    resetApps()
                }
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    // Ignore activity events outside observed unlocked sessions.
                    if (!screenInteractive || deviceLocked) continue
                    // Home and FedWell represent departures, not counted apps.
                    if (pkg in homePackages || pkg == context.packageName) {
                        currentApp = null
                        continue
                    }
                    // Temporary system overlays must not reset app identity.
                    if (pkg.isEmpty() || pkg in ignoredPackages ||
                        pkg !in launchablePackages) continue
                    if (isToday) uniqueApps.add(pkg)
                    if (currentApp != pkg) {
                        if (isToday) {
                            appOpenCount++
                            if (previousApp != null && previousApp != pkg) {
                                appSwitchCount++
                            }
                        }
                        currentApp = pkg
                        previousApp = pkg
                    }
                }
            }
        }
        // Include the observed portion of an ongoing session.
        endSession(now)

        val sessionCount = sessions.size
        val averageSessionSeconds = if (sessions.isNotEmpty()) {
            sessions.map { it.duration / 1000.0 }.average()
        } else 0.0
        val longestSessionSeconds = (sessions.maxOfOrNull { it.duration } ?: 0L) / 1000L
        val shortSessionCount = sessions.count { it.duration < SHORT_SESSION_MS }
        val sessionGaps = sessions.zipWithNext { previous, next ->
            (next.start - previous.end).coerceAtLeast(0L) / 1000.0
        }
        val averageSessionGapSeconds = if (sessionGaps.isNotEmpty()) sessionGaps.average() else 0.0
        val morningEnd = (calendar.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 6)
        }.timeInMillis
        val nightStart = (calendar.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 23)
        }.timeInMillis
        val endOfDay = (calendar.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        fun overlap(session: PhoneSession, windowStart: Long, windowEnd: Long): Long {
            return (minOf(session.end, windowEnd) - maxOf(session.start, windowStart))
                .coerceAtLeast(0L)
        }
        val nightUsageMillis = sessions.sumOf { session ->
            overlap(session, startOfDay, morningEnd) + overlap(session, nightStart, endOfDay)
        }
        val screenTime = ScreenTimeHelper.getTodayScreenTimeData(context)
        if (screenTime.totalMinutes < 0) return null
        return BehaviouralFeatures(
            totalScreenMinutes = screenTime.totalMinutes,
            unlockCount = unlockCount,
            appOpenCount = appOpenCount,
            appSwitchCount = appSwitchCount,
            uniqueAppsUsed = uniqueApps.size,
            appUsageMinutes = screenTime.appUsageMinutes,
            sessionCount = sessionCount,
            averageSessionSeconds = averageSessionSeconds,
            longestSessionSeconds = longestSessionSeconds,
            shortSessionCount = shortSessionCount,
            averageSessionGapSeconds = averageSessionGapSeconds,
            nightUsageMinutes = nightUsageMillis / 60_000L
        )
    }
}
