package app.lawnchair.search.algorithms

import android.content.Context
import android.content.pm.ShortcutInfo
import app.lawnchair.launcher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.engine.provider.apps.MatchType
import app.lawnchair.search.algorithms.engine.provider.apps.PinyinMatcher
import app.lawnchair.ui.preferences.components.HiddenAppsInSearch
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.pm.UserCache
import com.android.launcher3.popup.PopupPopulator
import com.android.launcher3.search.StringMatcherUtility
import com.android.launcher3.shortcuts.ShortcutRequest
import java.util.Locale
import me.xdrop.fuzzywuzzy.FuzzySearch
import me.xdrop.fuzzywuzzy.algorithms.WeightedRatio

object SearchUtils {
    fun normalSearch(
        apps: List<AppInfo>,
        query: String,
        maxResultsCount: Int,
        hiddenApps: Set<String>,
        hiddenAppsInSearch: String,
    ): List<AppInfo> {
        val queryNormalized = normalizeForSearch(query)
        return matchApps(
            apps = apps.asSequence().filterHiddenApps(queryNormalized, hiddenApps, hiddenAppsInSearch),
            query = queryNormalized,
            maxResultsCount = maxResultsCount,
        )
    }

    /**
     * Returns up to [maxResultsCount] of [apps] whose title matches [query] (which must already be
     * normalized with [normalizeForSearch]).
     *
     * Priority:
     * 1. Word-start matches via [StringMatcherUtility] (preserving native order).
     * 2. Arabic match-anywhere substring matches and Korean Hangul Choseong matches.
     * 3. Ranked Mandarin Pinyin matches for remaining CJK app titles.
     */
    fun matchApps(
        apps: Sequence<AppInfo>,
        query: String,
        maxResultsCount: Int,
    ): List<AppInfo> {
        if (maxResultsCount <= 0) return emptyList()

        val candidates = apps.toList()
        val matcher = StringMatcherUtility.StringMatcher.getInstance()
        val isArabic = query.containsArabicScript()
        val isChoseong = query.isHangulChoseongQuery()
        val compactChoseongQuery = if (isChoseong) query.filterNot { it.isWhitespace() } else ""

        val wordStart = ArrayList<AppInfo>()
        val secondary = ArrayList<AppInfo>()
        for (app in candidates) {
            val title = app.title?.toString().orEmpty()
            when (matchAppTitle(query, title, matcher, isArabic, isChoseong, compactChoseongQuery)) {
                TitleMatch.WORD_START -> wordStart.add(app)
                TitleMatch.SECONDARY -> secondary.add(app)
                TitleMatch.NONE -> {}
            }
        }

        val directMatches = (wordStart + secondary).take(maxResultsCount)
        if (directMatches.size >= maxResultsCount) {
            return directMatches
        }

        val matchedSet = directMatches.toHashSet()
        val pinyinMatches = candidates.asSequence()
            .filter { it !in matchedSet }
            .mapNotNull { app ->
                val title = app.title?.toString() ?: return@mapNotNull null
                val matchResult = PinyinMatcher.match(title, query)
                if (matchResult.type == MatchType.NO_MATCH) null else Pair(app, matchResult)
            }
            .sortedWith(
                compareBy(
                    { it.second.type.priority },
                    { -it.second.score },
                ),
            )
            .map { it.first }
            .take(maxResultsCount - directMatches.size)
            .toList()

        return directMatches + pinyinMatches
    }

    fun fuzzySearch(
        apps: List<AppInfo>,
        query: String,
        maxResultsCount: Int,
        hiddenApps: Set<String>,
        hiddenAppsInSearch: String,
    ): List<AppInfo> {
        val queryNormalized = normalizeForSearch(query)
        val filteredApps = apps.asSequence()
            .filterHiddenApps(queryNormalized, hiddenApps, hiddenAppsInSearch)
            .toList()
        val isChoseong = queryNormalized.isHangulChoseongQuery()
        val compactChoseongQuery = if (isChoseong) queryNormalized.filterNot { it.isWhitespace() } else ""

        val matches = FuzzySearch.extractSorted(
            queryNormalized,
            filteredApps,
            { normalizeForSearch(it.sectionName + it.title) },
            WeightedRatio(),
            65,
        )

        val nativeMatches = matches.map { it.referent to it.score }.toMutableList()
        if (isChoseong && compactChoseongQuery.isNotEmpty()) {
            val existing = nativeMatches.mapTo(HashSet()) { it.first }
            for (app in filteredApps) {
                if (app in existing) continue
                val title = app.title?.toString().orEmpty()
                if (!title.containsHangulSyllable()) continue
                val compactChoseong = extractHangulChoseong(title).filterNot { it.isWhitespace() }
                val score = when {
                    compactChoseong == compactChoseongQuery -> 95
                    compactChoseong.startsWith(compactChoseongQuery) -> 88
                    compactChoseong.contains(compactChoseongQuery) -> 72
                    else -> 0
                }
                if (score > 0) {
                    nativeMatches.add(app to score)
                }
            }
            nativeMatches.sortByDescending { it.second }
        }

        return PinyinMatcher.mergeLegacyFuzzyMatches(
            queryLower = queryNormalized,
            nativeMatches = nativeMatches,
            candidates = filteredApps,
            maxResultsCount = maxResultsCount,
            titleOf = { it.title?.toString() },
        )
    }

    private enum class TitleMatch { NONE, WORD_START, SECONDARY }

    /**
     * Returns how [title] matches [query] in the non-fuzzy search.
     *
     * [query] must already be normalized with [normalizeForSearch]. The title is normalized
     * keeping its case so camel-case word breaks still work (e.g. "tube" matches "YouTube").
     */
    private fun matchAppTitle(
        query: String,
        title: String,
        matcher: StringMatcherUtility.StringMatcher,
        isArabic: Boolean,
        isChoseong: Boolean,
        compactChoseongQuery: String,
    ): TitleMatch {
        val titleNormalized = normalizeForSearch(title, lowercase = false)
        if (StringMatcherUtility.matches(query, titleNormalized, matcher)) {
            return TitleMatch.WORD_START
        }
        if (isArabic && titleNormalized.lowercase(Locale.ROOT).contains(query)) {
            return TitleMatch.SECONDARY
        }
        if (isChoseong && compactChoseongQuery.isNotEmpty() && title.containsHangulSyllable()) {
            val compactChoseong = extractHangulChoseong(title).filterNot { it.isWhitespace() }
            if (compactChoseong.startsWith(compactChoseongQuery)) {
                return TitleMatch.WORD_START
            }
            if (compactChoseong.contains(compactChoseongQuery)) {
                return TitleMatch.SECONDARY
            }
        }
        return TitleMatch.NONE
    }

    fun getShortcuts(app: AppInfo, context: Context): List<ShortcutInfo> {
        val shortcuts = ShortcutRequest(context.launcher, app.user)
            .withContainer(app.targetComponent)
            .query(ShortcutRequest.PUBLISHED)
        return PopupPopulator.sortAndFilterShortcuts(shortcuts)
    }
}

/** Leaves out the apps of the private space if the user has hidden them in the search. */
fun List<AppInfo>.filterPrivateSpace(context: Context): List<AppInfo> {
    val prefs = PreferenceManager2.getInstance(context)
    if (!prefs.hidePrivateSpaceInSearch.firstCached()) return this
    val userCache = UserCache.INSTANCE.get(context)
    return filterNot { userCache.getUserInfo(it.user).isPrivate }
}

/**
 * Filters out hidden apps according to [hiddenAppsInSearch].
 *
 * @param query The search query, normalized with [normalizeForSearch].
 */
fun Sequence<AppInfo>.filterHiddenApps(
    query: String,
    hiddenApps: Set<String>,
    hiddenAppsInSearch: String,
): Sequence<AppInfo> {
    if (hiddenApps.isEmpty()) return this

    val queryNormalized = normalizeForSearch(query)
    return when (hiddenAppsInSearch) {
        HiddenAppsInSearch.ALWAYS -> {
            this
        }

        HiddenAppsInSearch.IF_NAME_TYPED -> {
            filter {
                val title = it.title?.toString().orEmpty()
                it.toComponentKey().toString() !in hiddenApps ||
                    normalizeForSearch(title) == queryNormalized ||
                    PinyinMatcher.isExactMatch(title, queryNormalized)
            }
        }

        else -> {
            filter { it.toComponentKey().toString() !in hiddenApps }
        }
    }
}
