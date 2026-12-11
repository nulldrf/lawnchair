package app.lawnchair.search.algorithms.engine.provider

import android.content.Context
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.data.UnitConverter
import app.lawnchair.search.algorithms.engine.SearchProvider
import app.lawnchair.search.algorithms.engine.SearchResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

object UnitConverterSearchProvider : SearchProvider {

    override val id: String = "unit_converter"

    override fun search(
        context: Context,
        query: String,
    ): Flow<List<SearchResult>> = flow {
        val prefs = PreferenceManager2.getInstance(context)
        if (query.isBlank() || !prefs.searchResultUnitConverter.firstCached()) {
            emit(emptyList())
            return@flow
        }

        val conversion = UnitConverter.parse(query)
        if (conversion != null) {
            emit(listOf(SearchResult.UnitConversion(data = conversion)))
        } else {
            emit(emptyList())
        }
    }
}
