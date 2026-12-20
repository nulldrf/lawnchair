package app.lawnchair.search.algorithms.engine.provider.web

import android.content.Context
import android.net.Uri
import android.util.Log
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

/**
 * A [WebSearchProvider] for user-hosted or public SearXNG instances.
 *
 * Supports:
 * - Bare instance URLs (e.g. `https://search.example.com` or `https://example.com/searxng`)
 * - Full URL templates containing `%s` (including embedded `?preferences=...` hashes)
 * - Base URLs with query parameters (e.g. `https://search.example.com/?preferences=HASH`)
 */
object SearXNGWebSearchProvider : WebSearchProvider {
    private const val TAG = "SearXNGWebSearchProvider"

    override val id: String = "searxng"
    override val label: Int = R.string.search_provider_searxng
    override val iconRes: Int = R.drawable.ic_searxng

    private var instanceUrl: String = ""
    private var suggestionsUrlOverride: String = ""
    private val okHttpClient = OkHttpClient()

    override fun configure(context: Context): WebSearchProvider {
        val prefs = PreferenceManager2.getInstance(context)
        instanceUrl = prefs.webSuggestionSearxngUrl.firstCached().trim()
        suggestionsUrlOverride = prefs.webSuggestionSearxngSuggestionsUrl.firstCached().trim()
        return this
    }

    override fun getSuggestions(query: String): Flow<List<String>> = flow {
        if (query.isBlank()) {
            emit(emptyList())
            return@flow
        }

        val template = if (suggestionsUrlOverride.isNotBlank()) {
            suggestionsUrlOverride
        } else {
            buildSuggestionsUrlTemplate(instanceUrl)
        }

        if (template.isNullOrBlank()) {
            emit(emptyList())
            return@flow
        }

        try {
            val encodedQuery = Uri.encode(query)
            val url = template.replace("%s", encodedQuery)
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json, application/x-suggestions+json, */*")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val responseBody = response.body.string()
                    emit(parseOpenSearchResponse(responseBody))
                } else {
                    Log.w(TAG, "Failed to retrieve suggestions (${response.code}) from $url")
                    emit(emptyList())
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error during SearXNG suggestion retrieval", e)
            emit(emptyList())
        }
    }.flowOn(Dispatchers.IO)

    override fun getSearchUrl(query: String): String {
        val template = buildSearchUrlTemplate(instanceUrl)
        if (template.isNullOrBlank()) {
            return GoogleWebSearchProvider.getSearchUrl(query)
        }
        val encodedQuery = Uri.encode(query)
        return template.replace("%s", encodedQuery)
    }

    private fun parseOpenSearchResponse(responseBody: String): List<String> {
        return try {
            val jsonArray = JSONArray(responseBody)
            if (jsonArray.length() < 2) return emptyList()
            val suggestionsArray = jsonArray.getJSONArray(1)
            (0 until suggestionsArray.length()).map { suggestionsArray.getString(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse SearXNG OpenSearch response", e)
            emptyList()
        }
    }

    override fun toString(): String = id

    /**
     * Checks that [raw] is a valid `http://` or `https://` URL with a non-blank host.
     */
    fun isValidInstanceUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val uri = Uri.parse(trimmed)
        val scheme = uri.scheme?.lowercase()
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }

    /**
     * Extracts the clean base URL (`scheme://authority/optional-subpath`, without query/fragment
     * or trailing `/search`) suitable for homepage opening and `/autocompleter` derivation.
     */
    fun extractBaseUrl(raw: String): String? {
        if (!isValidInstanceUrl(raw)) return null
        val uri = Uri.parse(raw.trim())
        val scheme = uri.scheme?.lowercase() ?: return null
        val authority = uri.encodedAuthority ?: return null
        val rawPath = uri.encodedPath.orEmpty().trimEnd('/')
        val cleanPath = if (rawPath.endsWith("/search")) {
            rawPath.removeSuffix("/search")
        } else {
            rawPath
        }
        return "$scheme://$authority$cleanPath"
    }

    /**
     * Builds the search URL template containing `%s`, preserving any existing query parameters
     * such as SearXNG's `?preferences=<hash>` (see issue #4924).
     */
    fun buildSearchUrlTemplate(raw: String): String? {
        val trimmed = raw.trim()
        if (!isValidInstanceUrl(trimmed)) return null
        if (trimmed.contains("%s")) {
            return trimmed
        }
        return if (trimmed.contains("?")) {
            when {
                trimmed.endsWith("?") || trimmed.endsWith("&") -> "${trimmed}q=%s"
                else -> "$trimmed&q=%s"
            }
        } else {
            val base = trimmed.trimEnd('/')
            "$base/search?q=%s"
        }
    }

    /**
     * Derives the OpenSearch autocomplete endpoint `<base>/autocompleter?q=%s`.
     */
    fun buildSuggestionsUrlTemplate(raw: String): String? {
        val base = extractBaseUrl(raw) ?: return null
        return "$base/autocompleter?q=%s"
    }
}
