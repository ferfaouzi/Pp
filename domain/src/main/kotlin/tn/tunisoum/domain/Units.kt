package tn.tunisoum.domain

import java.math.BigDecimal
import java.math.RoundingMode

enum class Dimension { MASS, VOLUME, LENGTH, STORAGE, POWER, VOLTAGE, COUNT }
data class Measure(val dimension: Dimension, val value: BigDecimal)

/** Ramène « 1 To », « 1024 Go », « 2.2kW », « 500 g » à une unité de base comparable. */
object UnitNormalizer {
    private val factors: Map<String, Pair<Dimension, BigDecimal>> = buildMap {
        fun put(d: Dimension, f: String, vararg names: String) = names.forEach { put(it, d to BigDecimal(f)) }
        put(Dimension.MASS, "1", "g"); put(Dimension.MASS, "1000", "kg", "kilo", "كغ", "كلغ", "كيلو")
        put(Dimension.MASS, "1000000", "t", "tonne", "طن")
        put(Dimension.VOLUME, "1", "ml"); put(Dimension.VOLUME, "10", "cl"); put(Dimension.VOLUME, "1000", "l", "litre", "لتر", "ل")
        put(Dimension.LENGTH, "1", "mm"); put(Dimension.LENGTH, "10", "cm", "صم"); put(Dimension.LENGTH, "1000", "m", "متر", "م")
        put(Dimension.LENGTH, "25.4", "\"", "pouces", "inch", "بوصة")
        put(Dimension.STORAGE, "0.001", "mo", "mb"); put(Dimension.STORAGE, "1", "go", "gb", "جيغا"); put(Dimension.STORAGE, "1000", "to", "tb", "تيرا")
        put(Dimension.POWER, "1", "w", "واط"); put(Dimension.POWER, "1000", "kw"); put(Dimension.POWER, "735.49875", "ch", "cv")
        put(Dimension.VOLTAGE, "1", "v", "فولت"); put(Dimension.VOLTAGE, "1000", "kv")
    }

    fun parse(text: String): Measure? {
        val m = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(\p{L}+|")\s*$""").find(text.lowercase()) ?: return null
        val (dim, factor) = factors[m.groupValues[2]] ?: return null
        var v = BigDecimal(m.groupValues[1].replace(',', '.')).multiply(factor)
        // 1024 Go et 2048 Go désignent commercialement 1 To et 2 To.
        if (dim == Dimension.STORAGE && v >= BigDecimal(1024) && v.remainder(BigDecimal(1024)).signum() == 0)
            v = v.divide(BigDecimal(1024)).multiply(BigDecimal(1000))
        return Measure(dim, v.stripTrailingZeros())
    }

    fun sameValue(a: String, b: String): Boolean {
        val ma = parse(a); val mb = parse(b)
        return if (ma != null && mb != null) ma.dimension == mb.dimension && ma.value.compareTo(mb.value) == 0
        else TextNormalizer.normalize(a).replace(" ", "") == TextNormalizer.normalize(b).replace(" ", "")
    }

    /** Prix ramené à une unité quand une offre porte sur un lot de [packSize]. */
    fun perUnit(totalMillimes: Long, packSize: Int): Long =
        BigDecimal(totalMillimes).divide(BigDecimal(packSize.coerceAtLeast(1)), 0, RoundingMode.HALF_UP).longValueExact()
}
