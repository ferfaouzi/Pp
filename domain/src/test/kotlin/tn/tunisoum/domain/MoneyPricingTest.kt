package tn.tunisoum.domain

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class MoneyPricingTest {
    private fun plain(s: String) = s.replace('\u00A0', ' ')

    @Test fun formatsTunisianAmounts() {
        assertEquals("15,000 DT", plain(Money.format(15_000)))
        assertEquals("125,500 DT", plain(Money.format(125_500)))
        assertEquals("1 250,000 DT", plain(Money.format(1_250_000)))
        assertEquals("-29,000 DT", plain(Money.format(-29_000)))
        assertEquals("0,005 DT", plain(Money.format(5)))
    }

    @Test fun parsesUserInput() {
        assertEquals(1_250_500L, Money.parse("1 250,500"))
        assertEquals(1_250_500L, Money.parse("1250.5"))
        assertEquals(15_000L, Money.parse("١٥"))
        assertEquals(500L, Money.parse(",5"))
        assertEquals(1_250_000L, Money.parse(Money.formatDecimal(BigDecimal("1250"), 3)))
        listOf("", "abc", "-5", "1,2,3", "1,2345", "9999999999999").forEach { assertNull(it, Money.parse(it)) }
    }

    @Test fun inputRoundTrip() {
        for (m in listOf(1L, 500L, 15_000L, 100_000L, 1_250_555L)) assertEquals(m, Money.parse(Money.toInput(m)))
        assertEquals("100", Money.toInput(100_000))
    }

    private val tiers = listOf(PriceTier(10, 22_000), PriceTier(50, 19_000), PriceTier(100, 17_000))

    @Test fun wholesaleTiersFromTheSpec() {
        fun unit(q: Int) = Pricing.quote(25_000, tiers, q).unitMillimes
        assertEquals(listOf(25_000L, 25_000L, 22_000L, 22_000L, 19_000L, 19_000L, 17_000L, 17_000L), listOf(1, 9, 10, 49, 50, 99, 100, 5000).map(::unit))
        val q = Pricing.quote(25_000, tiers, 60)
        assertEquals(1_140_000L, q.totalMillimes); assertEquals(360_000L, q.savingsMillimes); assertEquals(100, q.nextTier?.minQty)
        assertNull(Pricing.quote(25_000, tiers, 100).nextTier)
    }

    @Test fun tierValidation() {
        assertNull(Pricing.validateTiers(25_000, tiers))
        assertEquals(TierProblem.QUANTITY_NOT_INCREASING, Pricing.validateTiers(25_000, listOf(PriceTier(10, 22_000), PriceTier(10, 20_000))))
        assertEquals(TierProblem.PRICE_NOT_DECREASING, Pricing.validateTiers(25_000, listOf(PriceTier(10, 26_000))))
        assertEquals(TierProblem.INVALID_VALUE, Pricing.validateTiers(25_000, listOf(PriceTier(0, 1))))
    }

    @Test(expected = ArithmeticException::class) fun totalNeverOverflowsSilently() { Pricing.quote(Long.MAX_VALUE / 2, emptyList(), 3) }

    @Test fun calculators() {
        assertEquals(80_000L, Calculators.discount(100_000, BigDecimal(20)))
        assertEquals(19_000L, Calculators.vat(100_000, BigDecimal(19)))
        assertEquals(BigDecimal("25.0"), Calculators.marginPercent(75_000, 100_000))
        assertNull(Calculators.marginPercent(1, 0))
        assertEquals(3_333L, Calculators.unitPrice(10_000, 3))
        val t = Calculators.quoteTotal(10_000, 10, BigDecimal(10), BigDecimal(19), 7_000)
        assertEquals(listOf(100_000L, 10_000L, 90_000L, 17_100L, 114_100L), listOf(t.goods, t.discount, t.net, t.vat, t.total))
    }
}
