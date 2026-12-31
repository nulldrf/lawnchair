package app.lawnchair.search.algorithms.engine.provider

import android.content.Context
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import app.lawnchair.search.algorithms.data.Calculation
import app.lawnchair.search.algorithms.data.calculator.Expressions
import app.lawnchair.search.algorithms.engine.SearchProvider
import app.lawnchair.search.algorithms.engine.SearchResult
import java.math.BigDecimal
import java.math.MathContext
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

object CalculatorSearchProvider : SearchProvider {

    override val id: String = "calculator"

    private val SCIENTIFIC_THRESHOLD = BigDecimal("9999999999999999")
    private val BARE_NUMBER_REGEX = Regex("^[+-]?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?$")
    private val THOUSANDS_COMMA_REGEX = Regex("(?<=\\d),(?=\\d{3}(?!\\d))")
    private val PERCENT_OF_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*%\\s+of\\s+", RegexOption.IGNORE_CASE)
    private val ADD_SUB_PERCENT_REGEX = Regex(
        "(\\d+(?:\\.\\d+)?)\\s*([+\\-−–—])\\s*(\\d+(?:\\.\\d+)?)\\s*%(?!\\s*[\\d.(a-zA-Z_])",
    )
    private val STANDALONE_PERCENT_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*%(?!\\s*[\\d.(a-zA-Z_])")

    override fun search(
        context: Context,
        query: String,
    ): Flow<List<SearchResult>> = flow {
        val prefs = PreferenceManager2.getInstance(context)

        if (query.isBlank() || !prefs.searchResultCalculator.firstCached()) {
            emit(emptyList())
            return@flow
        }

        val calculation = calculateEquationFromString(query)

        if (calculation.isValid) {
            val searchResult = SearchResult.Calculation(data = calculation)
            emit(listOf(searchResult))
        } else {
            emit(emptyList())
        }
    }

    internal fun calculateEquationFromString(
        query: String,
    ): Calculation {
        return try {
            val normalized = preprocessQuery(query)
            if (normalized.isEmpty() || BARE_NUMBER_REGEX.matches(normalized)) {
                return INVALID_CALCULATION
            }

            val evaluatedValue = Expressions().eval(normalized)
            val roundedValue = evaluatedValue.round(MathContext.DECIMAL64)
            val formattedValue = roundedValue.stripTrailingZeros()
            val result = formatResult(formattedValue)

            Calculation(
                equation = query.trim(),
                result = result,
                isValid = true,
            )
        } catch (_: Exception) {
            INVALID_CALCULATION
        }
    }

    internal fun preprocessQuery(raw: String): String {
        var expr = raw.trim()
        if (expr.isEmpty()) return ""

        // Strip thousands separators like "1,000 + 500" while keeping function commas like "min(1, 2)".
        expr = THOUSANDS_COMMA_REGEX.replace(expr, "")

        // "20% of 150" -> "(20/100)*150"
        expr = PERCENT_OF_REGEX.replace(expr) { match ->
            "(${match.groupValues[1]}/100)*"
        }

        // "100 + 10%" -> "(100+(100*10/100))", "500 - 15%" -> "(500-(500*15/100))"
        // Leave binary modulo like "10 % 3" untouched (lookahead excludes following operand).
        expr = ADD_SUB_PERCENT_REGEX.replace(expr) { match ->
            val base = match.groupValues[1]
            val op = match.groupValues[2]
            val pct = match.groupValues[3]
            "($base$op($base*$pct/100))"
        }

        // Remaining standalone percentages like "50% * 80" or "25%" -> "(50/100) * 80" or "(25/100)"
        expr = STANDALONE_PERCENT_REGEX.replace(expr) { match ->
            "(${match.groupValues[1]}/100)"
        }

        return expr
    }

    private fun formatResult(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return "0"
        }
        val absoluteValue = value.abs()
        if (absoluteValue > SCIENTIFIC_THRESHOLD) {
            return value.toString()
        }
        val symbols = DecimalFormatSymbols.getInstance(Locale.getDefault())
        val formatter = DecimalFormat("#,##0.##########", symbols).apply {
            isGroupingUsed = true
        }
        return formatter.format(value)
    }

    private val INVALID_CALCULATION = Calculation(
        equation = "",
        result = "",
        isValid = false,
    )
}
