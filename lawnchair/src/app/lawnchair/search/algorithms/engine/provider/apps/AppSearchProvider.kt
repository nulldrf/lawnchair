package app.lawnchair.search.algorithms.engine.provider.apps

import android.content.Context
import app.lawnchair.predictions.UsageStatsRanker
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.engine.SearchResult
import app.lawnchair.search.algorithms.filterHiddenApps
import app.lawnchair.search.algorithms.filterPrivateSpace
import com.android.launcher3.model.AllAppsList
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.search.StringMatcherUtility
import java.text.Normalizer
import java.util.Locale

object AppSearchProvider {

    private val DIACRITICS_REMOVE_PATTERN = "\\p{M}+".toRegex()

    @Volatile
    private var usageStatsRanker: UsageStatsRanker? = null

    private fun getUsageScores(context: Context): Map<String, Float> {
        val ranker = usageStatsRanker ?: synchronized(this) {
            usageStatsRanker ?: UsageStatsRanker(context.applicationContext).also {
                usageStatsRanker = it
            }
        }
        return ranker.getNormalizedUsageScores()
    }

    fun search(context: Context, query: String, allApps: AllAppsList): List<SearchResult.App> {
        val prefs = PreferenceManager2.getInstance(context)
        val hiddenApps = prefs.hiddenApps.firstCached()
        val hiddenAppsInSearch = prefs.hiddenAppsInSearch.firstCached()
        val maxAppResults = prefs.maxAppSearchResultCount.firstCached()
        val enableFuzzySearch = prefs.enableFuzzySearch.firstCached()

        val queryNormalized = stripDiacritics(query).lowercase(Locale.getDefault())
        val usageScores = getUsageScores(context)
        val apps = allApps.data.filterPrivateSpace(context)

        val appResults = if (enableFuzzySearch) {
            fuzzySearch(apps, queryNormalized, maxAppResults, hiddenApps, hiddenAppsInSearch, usageScores)
        } else {
            normalSearch(apps, queryNormalized, maxAppResults, hiddenApps, hiddenAppsInSearch, usageScores)
        }

        return appResults.map { SearchResult.App(data = it) }
    }

    private fun normalSearch(
        apps: List<AppInfo>,
        query: String,
        maxResultsCount: Int,
        hiddenApps: Set<String>,
        hiddenAppsInSearch: String,
        usageScores: Map<String, Float>,
    ): List<AppInfo> {
        // Do an intersection of the words in the query and each title, and filter out all the
        // apps that don't match all of the words in the query.
        val matcher = StringMatcherUtility.StringMatcher.getInstance()
        val matched = apps.asSequence()
            .filter { StringMatcherUtility.matches(query, stripDiacritics(it.title.toString()), matcher) }
            .filterHiddenApps(query, hiddenApps, hiddenAppsInSearch)

        if (usageScores.isEmpty()) {
            return matched.take(maxResultsCount).toList()
        }

        return matched
            .sortedWith(
                compareBy<AppInfo>(
                    { !isExactMatch(it, query) },
                    { -(usageScores[it.targetPackage] ?: 0f) },
                ),
            )
            .take(maxResultsCount)
            .toList()
    }

    private fun fuzzySearch(
        apps: List<AppInfo>,
        query: String,
        maxResultsCount: Int,
        hiddenApps: Set<String>,
        hiddenAppsInSearch: String,
        usageScores: Map<String, Float>,
    ): List<AppInfo> {
        val filteredApps = apps.asSequence()
            .filterHiddenApps(query, hiddenApps, hiddenAppsInSearch)
            .toList()

        val matches = filteredApps.mapNotNull { app ->
            val matchResult = AppMatcher.match(stripDiacritics(app.title.toString()), query)
            if (matchResult.type == MatchType.NO_MATCH) null else Pair(app, matchResult)
        }

        if (usageScores.isEmpty()) {
            return matches
                .sortedWith(
                    compareBy(
                        { it.second.type.priority },
                        { -it.second.score },
                    ),
                )
                .map { it.first }
                .take(maxResultsCount)
        }

        return matches
            .sortedWith(
                compareBy(
                    { it.second.type != MatchType.EXACT_MATCH },
                    { -UsageAwareRankingModel.score(it.second.score, usageScores[it.first.targetPackage] ?: 0f) },
                ),
            )
            .map { it.first }
            .take(maxResultsCount)
    }

    private fun isExactMatch(app: AppInfo, queryNormalized: String): Boolean {
        return stripDiacritics(app.title.toString()).lowercase(Locale.getDefault()) == queryNormalized
    }

    private fun stripDiacritics(input: String): String {
        return Normalizer.normalize(input, Normalizer.Form.NFKD)
            .replace(DIACRITICS_REMOVE_PATTERN, "")
    }
}
