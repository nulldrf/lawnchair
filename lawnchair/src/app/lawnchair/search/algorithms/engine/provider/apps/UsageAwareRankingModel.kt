package app.lawnchair.search.algorithms.engine.provider.apps

import kotlin.math.exp

/**
 * Combines a normalized text-match score (`[0f, 1f]`) with a normalized app-usage score
 * (`[0f, 1f]`) so usage history breaks ties and promotes frequently used relevant matches
 * without hiding newly installed apps or surfacing unrelated heavy-use apps.
 */
internal object UsageAwareRankingModel {
    private const val FUZZ_CURVE_STEEPNESS = 2.0f
    private const val LOW_TEXT_PENALTY = 3.0f
    private const val USAGE_BOOST = 0.85f

    private val fuzzNormDenominator = 1f - exp(-FUZZ_CURVE_STEEPNESS)
    private val maxScoreDenominator = exp(USAGE_BOOST)

    fun score(textScore: Float, usageScore: Float): Float {
        val f = textScore.coerceIn(0f, 1f)
        if (f <= 0f) return 0f
        val u = usageScore.coerceIn(0f, 1f)
        val boostedF = (1f - exp(-FUZZ_CURVE_STEEPNESS * f)) / fuzzNormDenominator
        return (boostedF * exp((boostedF - 1f) * LOW_TEXT_PENALTY + USAGE_BOOST * boostedF * u)) /
            maxScoreDenominator
    }
}
