package tn.tunisoum.domain

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode

/** Palier de gros : à partir de [minQty] unités, le prix unitaire est [unitMillimes]. */
@Serializable
data class PriceTier(val minQty: Int, val unitMillimes: Long)

data class PriceQuote(
    val quantity: Int,
    val unitMillimes: Long,
    val totalMillimes: Long,
    val savingsMillimes: Long,
    val nextTier: PriceTier?,
)

enum class TierProblem { QUANTITY_NOT_INCREASING, PRICE_NOT_DECREASING, INVALID_VALUE }

object Pricing {
    fun validateTiers(baseMillimes: Long, tiers: List<PriceTier>): TierProblem? {
        var lastQty = 1
        var lastPrice = baseMillimes
        for (t in tiers) {
            if (t.minQty < 1 || t.unitMillimes <= 0) return TierProblem.INVALID_VALUE
            if (t.minQty <= lastQty) return TierProblem.QUANTITY_NOT_INCREASING
            if (t.unitMillimes >= lastPrice) return TierProblem.PRICE_NOT_DECREASING
            lastQty = t.minQty
            lastPrice = t.unitMillimes
        }
        return null
    }

    fun quote(baseMillimes: Long, tiers: List<PriceTier>, quantity: Int): PriceQuote {
        require(quantity >= 1) { "quantity must be >= 1" }
        val sorted = tiers.sortedBy { it.minQty }
        val unit = sorted.lastOrNull { quantity >= it.minQty }?.unitMillimes ?: baseMillimes
        val total = Math.multiplyExact(unit, quantity.toLong())
        val full = Math.multiplyExact(baseMillimes, quantity.toLong())
        return PriceQuote(quantity, unit, total, (full - total).coerceAtLeast(0), sorted.firstOrNull { it.minQty > quantity })
    }
}

/** Calculateurs commerciaux. Les taux sont des pourcentages décimaux (19 = 19 %). */
object Calculators {
    private val HUNDRED = BigDecimal(100)

    private fun percentOf(millimes: Long, percent: BigDecimal): Long =
        BigDecimal(millimes).multiply(percent).divide(HUNDRED, 0, RoundingMode.HALF_UP).longValueExact()

    fun discount(millimes: Long, percent: BigDecimal): Long {
        require(percent >= BigDecimal.ZERO && percent <= HUNDRED)
        return millimes - percentOf(millimes, percent)
    }

    fun vat(netMillimes: Long, percent: BigDecimal): Long = percentOf(netMillimes, percent)

    /** Marge brute en pourcentage du prix de vente ; null si le prix de vente est nul. */
    fun marginPercent(costMillimes: Long, saleMillimes: Long): BigDecimal? =
        if (saleMillimes <= 0) null else percentChange(saleMillimes - costMillimes, saleMillimes)

    fun unitPrice(lotMillimes: Long, units: Int): Long {
        require(units > 0)
        return BigDecimal(lotMillimes).divide(BigDecimal(units), 0, RoundingMode.HALF_UP).longValueExact()
    }

    fun percentChange(diff: Long, reference: Long): BigDecimal =
        BigDecimal(diff).multiply(HUNDRED).divide(BigDecimal(reference), 1, RoundingMode.HALF_UP)

    data class QuoteTotal(val goods: Long, val discount: Long, val net: Long, val vat: Long, val transport: Long, val total: Long)

    fun quoteTotal(unit: Long, quantity: Int, discountPercent: BigDecimal, vatPercent: BigDecimal, transport: Long): QuoteTotal {
        val goods = Math.multiplyExact(unit, quantity.toLong())
        val net = discount(goods, discountPercent)
        val vat = vat(net, vatPercent)
        return QuoteTotal(goods, goods - net, net, vat, transport, Math.addExact(Math.addExact(net, vat), transport))
    }
}
