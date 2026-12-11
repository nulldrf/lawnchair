package app.lawnchair.search.algorithms.data

import androidx.annotation.StringRes
import com.android.launcher3.R
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs

enum class UnitCategory(@StringRes val labelRes: Int) {
    LENGTH(R.string.unit_category_length),
    AREA(R.string.unit_category_area),
    TEMPERATURE(R.string.unit_category_temperature),
    VOLUME(R.string.unit_category_volume),
    MASS(R.string.unit_category_mass),
    SPEED(R.string.unit_category_speed),
    DATA(R.string.unit_category_data),
    TIME(R.string.unit_category_time),
}

data class UnitDef(
    val id: String,
    val category: UnitCategory,
    val name: String,
    val symbol: String,
    val aliases: Set<String>,
    val defaultTargetId: String,
    val toBase: (Double) -> Double,
    val fromBase: (Double) -> Double,
)

data class UnitConversion(
    val inputValue: Double,
    val fromUnit: UnitDef,
    val toUnit: UnitDef,
) {
    val category: UnitCategory get() = fromUnit.category

    fun convert(target: UnitDef = toUnit): Double = target.fromBase(fromUnit.toBase(inputValue))
}

object UnitConverter {

    private fun linear(
        id: String,
        category: UnitCategory,
        name: String,
        symbol: String,
        aliases: List<String>,
        defaultTargetId: String,
        factorToBase: Double,
    ): UnitDef = UnitDef(
        id = id,
        category = category,
        name = name,
        symbol = symbol,
        aliases = aliases.map { it.lowercase() }.toSet(),
        defaultTargetId = defaultTargetId,
        toBase = { it * factorToBase },
        fromBase = { it / factorToBase },
    )

    val allUnits: List<UnitDef> = listOf(
        // Length (base: meter)
        linear("mm", UnitCategory.LENGTH, "Millimeter", "mm", listOf("mm", "millimeter", "millimeters", "millimetre", "millimetres"), "in", 0.001),
        linear("cm", UnitCategory.LENGTH, "Centimeter", "cm", listOf("cm", "centimeter", "centimeters", "centimetre", "centimetres"), "in", 0.01),
        linear("m", UnitCategory.LENGTH, "Meter", "m", listOf("m", "meter", "meters", "metre", "metres"), "ft", 1.0),
        linear("km", UnitCategory.LENGTH, "Kilometer", "km", listOf("km", "kilometer", "kilometers", "kilometre", "kilometres"), "mi", 1000.0),
        linear("in", UnitCategory.LENGTH, "Inch", "in", listOf("in", "inch", "inches"), "cm", 0.0254),
        linear("ft", UnitCategory.LENGTH, "Foot", "ft", listOf("ft", "foot", "feet"), "m", 0.3048),
        linear("yd", UnitCategory.LENGTH, "Yard", "yd", listOf("yd", "yard", "yards"), "m", 0.9144),
        linear("mi", UnitCategory.LENGTH, "Mile", "mi", listOf("mi", "mile", "miles"), "km", 1609.344),
        linear("nmi", UnitCategory.LENGTH, "Nautical mile", "nmi", listOf("nmi"), "km", 1852.0),

        // Area (base: square meter)
        linear("mm2", UnitCategory.AREA, "Square mm", "mm²", listOf("mm2", "mm²", "sqmm"), "cm2", 1e-6),
        linear("cm2", UnitCategory.AREA, "Square cm", "cm²", listOf("cm2", "cm²", "sqcm"), "in2", 1e-4),
        linear("m2", UnitCategory.AREA, "Square meter", "m²", listOf("m2", "m²", "sqm"), "ft2", 1.0),
        linear("ha", UnitCategory.AREA, "Hectare", "ha", listOf("ha", "hectare", "hectares"), "ac", 10_000.0),
        linear("km2", UnitCategory.AREA, "Square km", "km²", listOf("km2", "km²", "sqkm"), "mi2", 1_000_000.0),
        linear("in2", UnitCategory.AREA, "Square inch", "in²", listOf("in2", "in²", "sqin"), "cm2", 0.00064516),
        linear("ft2", UnitCategory.AREA, "Square foot", "ft²", listOf("ft2", "ft²", "sqft"), "m2", 0.09290304),
        linear("yd2", UnitCategory.AREA, "Square yard", "yd²", listOf("yd2", "yd²", "sqyd"), "m2", 0.83612736),
        linear("ac", UnitCategory.AREA, "Acre", "ac", listOf("ac", "acre", "acres"), "ha", 4046.8564224),
        linear("mi2", UnitCategory.AREA, "Square mile", "mi²", listOf("mi2", "mi²", "sqmi"), "km2", 2_589_988.110336),

        // Temperature (base: Celsius)
        UnitDef(
            id = "c",
            category = UnitCategory.TEMPERATURE,
            name = "Celsius",
            symbol = "°C",
            aliases = setOf("c", "°c", "celsius"),
            defaultTargetId = "f",
            toBase = { it },
            fromBase = { it },
        ),
        UnitDef(
            id = "f",
            category = UnitCategory.TEMPERATURE,
            name = "Fahrenheit",
            symbol = "°F",
            aliases = setOf("f", "°f", "fahrenheit"),
            defaultTargetId = "c",
            toBase = { (it - 32.0) * 5.0 / 9.0 },
            fromBase = { it * 9.0 / 5.0 + 32.0 },
        ),
        UnitDef(
            id = "k",
            category = UnitCategory.TEMPERATURE,
            name = "Kelvin",
            symbol = "K",
            aliases = setOf("k", "kelvin"),
            defaultTargetId = "c",
            toBase = { it - 273.15 },
            fromBase = { it + 273.15 },
        ),

        // Volume (base: liter)
        linear("ml", UnitCategory.VOLUME, "Milliliter", "mL", listOf("ml", "milliliter", "milliliters", "millilitre", "millilitres"), "floz", 0.001),
        linear("l", UnitCategory.VOLUME, "Liter", "L", listOf("l", "liter", "liters", "litre", "litres"), "gal", 1.0),
        linear("tsp", UnitCategory.VOLUME, "Teaspoon", "tsp", listOf("tsp", "teaspoon", "teaspoons"), "ml", 0.00492892159375),
        linear("tbsp", UnitCategory.VOLUME, "Tablespoon", "tbsp", listOf("tbsp", "tablespoon", "tablespoons"), "ml", 0.01478676478125),
        linear("floz", UnitCategory.VOLUME, "Fluid ounce", "fl oz", listOf("floz", "fl oz"), "ml", 0.0295735295625),
        linear("cup", UnitCategory.VOLUME, "Cup", "cup", listOf("cup", "cups"), "ml", 0.2365882365),
        linear("pt", UnitCategory.VOLUME, "Pint", "pt", listOf("pt", "pint", "pints"), "l", 0.473176473),
        linear("qt", UnitCategory.VOLUME, "Quart", "qt", listOf("qt", "quart", "quarts"), "l", 0.946352946),
        linear("gal", UnitCategory.VOLUME, "Gallon", "gal", listOf("gal", "gallon", "gallons"), "l", 3.785411784),

        // Mass (base: gram)
        linear("mg", UnitCategory.MASS, "Milligram", "mg", listOf("mg", "milligram", "milligrams"), "g", 0.001),
        linear("g", UnitCategory.MASS, "Gram", "g", listOf("g", "gram", "grams"), "oz", 1.0),
        linear("kg", UnitCategory.MASS, "Kilogram", "kg", listOf("kg", "kilogram", "kilograms"), "lb", 1000.0),
        linear("t", UnitCategory.MASS, "Metric ton", "t", listOf("t", "ton", "tons", "tonne", "tonnes"), "kg", 1_000_000.0),
        linear("oz", UnitCategory.MASS, "Ounce", "oz", listOf("oz", "ounce", "ounces"), "g", 28.349523125),
        linear("lb", UnitCategory.MASS, "Pound", "lb", listOf("lb", "lbs", "pound", "pounds"), "kg", 453.59237),
        linear("st", UnitCategory.MASS, "Stone", "st", listOf("st", "stone", "stones"), "kg", 6350.29318),

        // Speed (base: m/s)
        linear("mps", UnitCategory.SPEED, "Meters/sec", "m/s", listOf("m/s", "mps"), "kmh", 1.0),
        linear("kmh", UnitCategory.SPEED, "Kilometers/h", "km/h", listOf("km/h", "kmh", "kph"), "mph", 1.0 / 3.6),
        linear("mph", UnitCategory.SPEED, "Miles/hour", "mph", listOf("mph"), "kmh", 0.44704),
        linear("kn", UnitCategory.SPEED, "Knot", "kn", listOf("kn", "knot", "knots"), "kmh", 0.514444444444),

        // Data (base: byte)
        linear("b", UnitCategory.DATA, "Byte", "B", listOf("b", "byte", "bytes"), "kb", 1.0),
        linear("kb", UnitCategory.DATA, "Kilobyte", "KB", listOf("kb", "kilobyte", "kilobytes"), "mb", 1e3),
        linear("mb", UnitCategory.DATA, "Megabyte", "MB", listOf("mb", "megabyte", "megabytes"), "gb", 1e6),
        linear("gb", UnitCategory.DATA, "Gigabyte", "GB", listOf("gb", "gigabyte", "gigabytes"), "mb", 1e9),
        linear("tb", UnitCategory.DATA, "Terabyte", "TB", listOf("tb", "terabyte", "terabytes"), "gb", 1e12),
        linear("pb", UnitCategory.DATA, "Petabyte", "PB", listOf("pb", "petabyte", "petabytes"), "tb", 1e15),
        linear("kib", UnitCategory.DATA, "Kibibyte", "KiB", listOf("kib"), "mib", 1024.0),
        linear("mib", UnitCategory.DATA, "Mebibyte", "MiB", listOf("mib"), "gib", 1_048_576.0),
        linear("gib", UnitCategory.DATA, "Gibibyte", "GiB", listOf("gib"), "gb", 1_073_741_824.0),
        linear("tib", UnitCategory.DATA, "Tebibyte", "TiB", listOf("tib"), "gib", 1_099_511_627_776.0),

        // Time (base: second)
        linear("ms", UnitCategory.TIME, "Millisecond", "ms", listOf("ms", "millisecond", "milliseconds"), "s", 0.001),
        linear("s", UnitCategory.TIME, "Second", "s", listOf("s", "sec", "secs", "second", "seconds"), "min", 1.0),
        linear("min", UnitCategory.TIME, "Minute", "min", listOf("min", "mins", "minute", "minutes"), "h", 60.0),
        linear("h", UnitCategory.TIME, "Hour", "h", listOf("h", "hr", "hrs", "hour", "hours"), "min", 3600.0),
        linear("d", UnitCategory.TIME, "Day", "d", listOf("d", "day", "days"), "h", 86_400.0),
        linear("wk", UnitCategory.TIME, "Week", "wk", listOf("wk", "wks", "week", "weeks"), "d", 604_800.0),
        linear("mo", UnitCategory.TIME, "Month", "mo", listOf("mo", "month", "months"), "d", 2_629_746.0),
        linear("yr", UnitCategory.TIME, "Year", "yr", listOf("yr", "yrs", "year", "years"), "d", 31_556_952.0),
    )

    private val unitsByCategory: Map<UnitCategory, List<UnitDef>> = allUnits.groupBy { it.category }
    private val unitsById: Map<String, UnitDef> = allUnits.associateBy { it.id }
    private val unitsByAlias: Map<String, UnitDef> = buildMap {
        allUnits.forEach { unit ->
            unit.aliases.forEach { alias -> put(alias, unit) }
        }
    }

    // Single-letter aliases that commonly collide with non-conversion shorthand queries like "3d" or "4k"
    private val shorthandBlockedAliases = setOf("d", "k", "b", "t", "s")

    private val explicitRegex = Regex(
        """^(-?\d+(?:[.,]\d+)?)\s*([a-zA-Z°²/]+(?:\s+oz)?)\s+(?:to|in|->|=)\s+([a-zA-Z°²/]+(?:\s+oz)?)$""",
        RegexOption.IGNORE_CASE,
    )
    private val shorthandRegex = Regex(
        """^(-?\d+(?:[.,]\d+)?)\s*([a-zA-Z°²/]+(?:\s+oz)?)$""",
        RegexOption.IGNORE_CASE,
    )

    fun unitsFor(category: UnitCategory): List<UnitDef> = unitsByCategory[category].orEmpty()

    fun findById(id: String): UnitDef? = unitsById[id]

    fun parse(query: String): UnitConversion? {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return null

        explicitRegex.matchEntire(trimmed)?.let { match ->
            val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            val from = unitsByAlias[match.groupValues[2].trim().lowercase()] ?: return null
            val to = unitsByAlias[match.groupValues[3].trim().lowercase()] ?: return null
            if (from.category != to.category) return null
            return UnitConversion(inputValue = value, fromUnit = from, toUnit = to)
        }

        shorthandRegex.matchEntire(trimmed)?.let { match ->
            val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            val rawAlias = match.groupValues[2].trim().lowercase()
            if (rawAlias in shorthandBlockedAliases && !trimmed.contains(' ')) return null
            val from = unitsByAlias[rawAlias] ?: return null
            val defaultTarget = unitsById[from.defaultTargetId] ?: return null
            return UnitConversion(inputValue = value, fromUnit = from, toUnit = defaultTarget)
        }

        return null
    }

    fun formatValue(value: Double): String {
        if (!value.isFinite()) return "—"
        if (value == 0.0) return "0"
        val absVal = abs(value)
        return try {
            if (absVal >= 1e9 || absVal < 1e-4) {
                BigDecimal(value, MathContext(6, RoundingMode.HALF_UP))
                    .stripTrailingZeros()
                    .toString()
            } else {
                BigDecimal.valueOf(value)
                    .setScale(4, RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString()
            }
        } catch (_: Exception) {
            value.toString()
        }
    }
}
