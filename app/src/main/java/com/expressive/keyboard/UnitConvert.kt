package com.expressive.keyboard

import java.math.BigDecimal
import java.math.MathContext

/**
 * Inline unit converter (12.0.0 beta): type `5 km in miles` (or `5 км в мили`) and the answer shows in the suggestion strip, next to the
 * inline calculator's. Works offline; money is not converted because it needs live rates. Pure logic, see UnitConvertTest.
 */
internal object UnitConvert {
    private enum class Dim { LENGTH, MASS, VOLUME, SPEED, AREA, TIME, DATA, TEMP }

    private class Unit(val dim: Dim, val toBase: Double, vararg val names: String)

    private val UNITS = listOf(
        Unit(Dim.LENGTH, 0.001, "mm", "millimeter", "millimeters", "millimetre", "millimetres", "мм", "миллиметр", "миллиметров"),
        Unit(Dim.LENGTH, 0.01, "cm", "centimeter", "centimeters", "centimetre", "centimetres", "см", "сантиметр", "сантиметров"),
        Unit(Dim.LENGTH, 1.0, "m", "meter", "meters", "metre", "metres", "м", "метр", "метра", "метров"),
        Unit(Dim.LENGTH, 1000.0, "km", "kilometer", "kilometers", "kilometre", "kilometres", "км", "километр", "километра", "километров"),
        Unit(Dim.LENGTH, 0.0254, "in", "inch", "inches", "дюйм", "дюйма", "дюймов"),
        Unit(Dim.LENGTH, 0.3048, "ft", "foot", "feet", "фут", "фута", "футов"),
        Unit(Dim.LENGTH, 0.9144, "yd", "yard", "yards", "ярд", "ярда", "ярдов"),
        Unit(Dim.LENGTH, 1609.344, "mi", "mile", "miles", "миля", "мили", "миль"),
        Unit(Dim.LENGTH, 1852.0, "nmi"),
        Unit(Dim.MASS, 0.001, "mg", "мг"),
        Unit(Dim.MASS, 1.0, "g", "gram", "grams", "г", "грамм", "грамма", "граммов"),
        Unit(Dim.MASS, 1000.0, "kg", "kilogram", "kilograms", "кг", "килограмм", "килограмма", "килограммов"),
        Unit(Dim.MASS, 1_000_000.0, "t", "tonne", "tonnes", "т", "тонна", "тонны", "тонн"),
        Unit(Dim.MASS, 28.349523125, "oz", "ounce", "ounces", "унция", "унции", "унций"),
        Unit(Dim.MASS, 453.59237, "lb", "lbs", "pound", "pounds", "фунт", "фунта", "фунтов"),
        Unit(Dim.MASS, 6350.29318, "st", "stone", "stones"),
        Unit(Dim.VOLUME, 0.001, "ml", "milliliter", "milliliters", "millilitre", "millilitres", "мл", "миллилитр", "миллилитров"),
        Unit(Dim.VOLUME, 1.0, "l", "liter", "liters", "litre", "litres", "л", "литр", "литра", "литров"),
        Unit(Dim.VOLUME, 0.00492892159375, "tsp", "teaspoon", "teaspoons"),
        Unit(Dim.VOLUME, 0.01478676478125, "tbsp", "tablespoon", "tablespoons"),
        Unit(Dim.VOLUME, 0.0295735295625, "floz"),
        Unit(Dim.VOLUME, 0.2365882365, "cup", "cups"),
        Unit(Dim.VOLUME, 0.473176473, "pt", "pint", "pints"),
        Unit(Dim.VOLUME, 0.946352946, "qt", "quart", "quarts"),
        Unit(Dim.VOLUME, 3.785411784, "gal", "gallon", "gallons"),
        Unit(Dim.SPEED, 1.0, "m/s", "mps", "м/с"),
        Unit(Dim.SPEED, 1.0 / 3.6, "km/h", "kmh", "kph", "км/ч"),
        Unit(Dim.SPEED, 0.44704, "mph", "mi/h"),
        Unit(Dim.SPEED, 0.514444444, "kn", "knot", "knots", "kt", "узел", "узлов"),
        Unit(Dim.AREA, 1.0, "m2", "m²", "sqm", "м2", "м²"),
        Unit(Dim.AREA, 1_000_000.0, "km2", "km²", "км2", "км²"),
        Unit(Dim.AREA, 0.0001, "cm2", "cm²", "см2", "см²"),
        Unit(Dim.AREA, 10_000.0, "ha", "hectare", "hectares", "га", "гектар", "гектаров"),
        Unit(Dim.AREA, 4046.8564224, "acre", "acres"),
        Unit(Dim.AREA, 0.09290304, "ft2", "ft²", "sqft"),
        Unit(Dim.AREA, 2_589_988.110336, "mi2", "mi²"),
        Unit(Dim.TIME, 1.0, "s", "sec", "second", "seconds", "с", "сек", "секунд", "секунды"),
        Unit(Dim.TIME, 60.0, "min", "minute", "minutes", "мин", "минут", "минуты"),
        Unit(Dim.TIME, 3600.0, "h", "hr", "hour", "hours", "ч", "час", "часа", "часов"),
        Unit(Dim.TIME, 86400.0, "day", "days", "дн", "день", "дня", "дней"),
        Unit(Dim.TIME, 604800.0, "week", "weeks", "нед", "неделя", "недели", "недель"),
        Unit(Dim.DATA, 1.0, "b", "byte", "bytes", "байт"),
        Unit(Dim.DATA, 1e3, "kb", "кб"),
        Unit(Dim.DATA, 1e6, "mb", "мб"),
        Unit(Dim.DATA, 1e9, "gb", "гб"),
        Unit(Dim.DATA, 1e12, "tb", "тб"),
        Unit(Dim.DATA, 1024.0, "kib"),
        Unit(Dim.DATA, 1048576.0, "mib"),
        Unit(Dim.DATA, 1073741824.0, "gib"),
        Unit(Dim.DATA, 1099511627776.0, "tib"),
        Unit(Dim.TEMP, 1.0, "c", "°c", "celsius", "degc"),
        Unit(Dim.TEMP, 2.0, "f", "°f", "fahrenheit", "degf"),
        Unit(Dim.TEMP, 3.0, "k", "kelvin", "кельвин")
    )

    private val LOOKUP: Map<String, Unit> = HashMap<String, Unit>().also { m ->
        for (u in UNITS) for (n in u.names) m.putIfAbsent(n, u)
    }

    /** Cheap check before the keyboard asks the app for the text before the cursor. */
    fun isUnitWord(word: String): Boolean = word.length in 1..14 && LOOKUP.containsKey(word.lowercase())

    private val EXPR = Regex(
        """(?<![\p{L}\p{N}.,])(-?\d+(?:[.,]\d+)?)\s*([\p{L}°²³/]+\d?)\s+(?:in|to|into|as|в|на|->|=>)\s+([\p{L}°²³/]+\d?)$""",
        RegexOption.IGNORE_CASE
    )

    private fun tempToCelsius(v: Double, code: Double) = when (code) { 2.0 -> (v - 32.0) * 5.0 / 9.0; 3.0 -> v - 273.15; else -> v }
    private fun celsiusTo(v: Double, code: Double) = when (code) { 2.0 -> v * 9.0 / 5.0 + 32.0; 3.0 -> v + 273.15; else -> v }

    fun convert(value: Double, from: String, to: String): Double? {
        val a = LOOKUP[from.lowercase()] ?: return null
        val b = LOOKUP[to.lowercase()] ?: return null
        if (a.dim != b.dim) return null
        val r = if (a.dim == Dim.TEMP) celsiusTo(tempToCelsius(value, a.toBase), b.toBase) else value * a.toBase / b.toBase
        return r.takeIf { it.isFinite() }
    }

    fun format(v: Double): String {
        if (v == 0.0) return "0"
        return BigDecimal(v).round(MathContext(7)).stripTrailingZeros().toPlainString()
    }

    /** `= 3.106856 mi` for text that ends in `5 km in mi`; null when the end of the text is not a conversion. */
    fun resultAtEnd(before: CharSequence): String? {
        if (before.length < 6) return null
        val tail = before.toString().takeLast(80)
        val m = EXPR.find(tail) ?: return null
        val number = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val to = m.groupValues[3]
        val r = convert(number, m.groupValues[2], to) ?: return null
        return "= " + format(r) + " " + to
    }
}
