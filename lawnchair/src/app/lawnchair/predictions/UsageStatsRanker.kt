package app.lawnchair.predictions

import android.app.AppOpsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.util.Log
import com.android.launcher3.AppFilter
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.ln

/**
 * Queries [UsageStatsManager] across multiple time windows with logarithmic duration damping
 * and exponential recency decay, returning either a ranked list of store keys or normalized
 * `[0f, 1f]` usage scores cached briefly in memory.
 */
class UsageStatsRanker(context: Context) {

    private val appContext = context.applicationContext

    @Volatile
    private var cachedNormalizedScores: Map<String, Float> = emptyMap()

    @Volatile
    private var cacheTimestampMs: Long = 0L

    /** Returns `true` when Usage Access (`PACKAGE_USAGE_STATS`) is granted. */
    fun hasUsageStatsPermission(): Boolean {
        val appOps = appContext.getSystemService(AppOpsManager::class.java) ?: return false
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            appContext.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Returns package usage scores normalized to `[0f, 1f]` relative to the top-scoring app.
     * Results are cached for [CACHE_TTL_MS] so rapid keystrokes never repeatedly query
     * [UsageStatsManager]. Returns an empty map immediately when usage access is not granted.
     */
    fun getNormalizedUsageScores(): Map<String, Float> {
        if (!hasUsageStatsPermission()) {
            return emptyMap()
        }
        val now = System.currentTimeMillis()
        val cached = cachedNormalizedScores
        if (now - cacheTimestampMs < CACHE_TTL_MS && cached.isNotEmpty()) {
            return cached
        }
        synchronized(this) {
            val freshNow = System.currentTimeMillis()
            if (freshNow - cacheTimestampMs < CACHE_TTL_MS && cachedNormalizedScores.isNotEmpty()) {
                return cachedNormalizedScores
            }
            val rawScores = queryRawScores(freshNow)
            val maxScore = rawScores.values.maxOrNull() ?: 0.0
            val normalized = if (maxScore <= 0.0) {
                emptyMap()
            } else {
                rawScores.mapValues { (_, score) -> (score / maxScore).toFloat().coerceIn(0f, 1f) }
            }
            cachedNormalizedScores = normalized
            cacheTimestampMs = freshNow
            return normalized
        }
    }

    /**
     * Queries usage stats across all configured time windows and returns
     * package store keys ranked by weighted score.
     *
     * @param launcherApps System [LauncherApps] service for resolving activities.
     * @param appFilter Filter for apps that should appear in the launcher.
     * @param resolveStoreKey Resolves a package name to a store key, or `null`
     *   if the package should be excluded.
     */
    fun getUsageStatsRanked(
        launcherApps: LauncherApps,
        appFilter: AppFilter,
        resolveStoreKey: (String, LauncherApps, AppFilter) -> String?,
    ): List<String> {
        val scores = queryRawScores(System.currentTimeMillis())
        if (scores.isEmpty()) return emptyList()

        return scores.entries
            .sortedByDescending { it.value }
            .mapNotNull { (packageName, _) ->
                resolveStoreKey(packageName, launcherApps, appFilter)
            }
    }

    private fun queryRawScores(now: Long): Map<String, Double> {
        val usageStatsManager =
            appContext.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
        val scores = LinkedHashMap<String, Double>()

        try {
            USAGE_WINDOWS.forEach { window ->
                addUsageStatsToScores(
                    scores = scores,
                    stats = usageStatsManager.queryAndAggregateUsageStats(
                        now - window.durationMs,
                        now,
                    ),
                    now = now,
                    window = window,
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query usage stats", e)
            return emptyMap()
        }

        return scores
    }

    private fun addUsageStatsToScores(
        scores: MutableMap<String, Double>,
        stats: Map<String, UsageStats>,
        now: Long,
        window: UsageStatsWindow,
    ) {
        stats.values.forEach { stat ->
            val packageName = stat.packageName
            if (packageName.isNullOrEmpty() || packageName == appContext.packageName) return@forEach

            val foregroundMinutes =
                (stat.totalTimeInForeground.coerceAtLeast(0L).toDouble() / MINUTE_MS)
            // Logarithmic damping prevents binge-used apps from drowning out quick daily tools.
            val durationScore = ln(1.0 + foregroundMinutes)

            val recencyScore = if (stat.lastTimeUsed <= 0L) {
                0.0
            } else {
                val ageHours =
                    (now - stat.lastTimeUsed).coerceAtLeast(0L).toDouble() / HOUR_MS
                exp(-ageHours / window.recencyHalfLifeHours)
            }

            val score =
                (durationScore * window.durationWeight) +
                    (recencyScore * window.recencyWeight)
            if (score <= 0.0) return@forEach

            scores[packageName] = (scores[packageName] ?: 0.0) + score
        }
    }

    private data class UsageStatsWindow(
        val durationMs: Long,
        val durationWeight: Double,
        val recencyWeight: Double,
        val recencyHalfLifeHours: Double,
    )

    companion object {
        private const val TAG = "UsageStatsRanker"
        private const val CACHE_TTL_MS = 60_000L
        private val MINUTE_MS = TimeUnit.MINUTES.toMillis(1).toDouble()
        private val HOUR_MS = TimeUnit.HOURS.toMillis(1).toDouble()

        private val USAGE_WINDOWS = listOf(
            UsageStatsWindow(
                durationMs = TimeUnit.HOURS.toMillis(6),
                durationWeight = 2.0,
                recencyWeight = 5.0,
                recencyHalfLifeHours = 2.0,
            ),
            UsageStatsWindow(
                durationMs = TimeUnit.DAYS.toMillis(1),
                durationWeight = 1.2,
                recencyWeight = 2.5,
                recencyHalfLifeHours = 8.0,
            ),
            UsageStatsWindow(
                durationMs = TimeUnit.DAYS.toMillis(7),
                durationWeight = 0.6,
                recencyWeight = 1.0,
                recencyHalfLifeHours = 48.0,
            ),
        )
    }
}
