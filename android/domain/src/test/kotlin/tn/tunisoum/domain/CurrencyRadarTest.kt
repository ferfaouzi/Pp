package tn.tunisoum.domain

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

/** Taux fictifs, choisis pour des calculs vérifiables à la main. */
class CurrencyRadarTest {
    private val table = RateTable("TND", mapOf("EUR" to BigDecimal("0.25"), "USD" to BigDecimal("0.5"), "JPY" to BigDecimal("50")), 1, "test")

    @Test fun convertsBothWaysAndCross() {
        assertEquals(BigDecimal("250.00"), CurrencyConverter.convert(table, BigDecimal(1000), "TND", "EUR"))
        assertEquals(BigDecimal("4.000"), CurrencyConverter.convert(table, BigDecimal.ONE, "EUR", "TND"))
        assertEquals(BigDecimal("2.00"), CurrencyConverter.convert(table, BigDecimal.ONE, "EUR", "USD"))
        assertEquals(BigDecimal("50"), CurrencyConverter.convert(table, BigDecimal.ONE, "TND", "JPY"))
        assertEquals(BigDecimal("1.00"), CurrencyConverter.convert(table, BigDecimal.ONE, "EUR", "EUR"))
    }

    @Test fun missingRateIsNeverInvented() {
        assertNull(CurrencyConverter.convert(table, BigDecimal.ONE, "TND", "GBP"))
        assertNull(CurrencyConverter.rate(table.copy(rates = mapOf("EUR" to BigDecimal.ZERO)), "EUR", "TND"))
    }

    private fun offer(id: String, price: String, currency: String = "TND", brand: String = "Nova", model: String = "S1", ref: String = "NV-S1",
        cond: Condition? = Condition.NEW, attrs: Map<String, String> = mapOf("storage" to "1 To"), title: String = "SSD Nova S1", pack: Int = 1, unit: PriceUnit = PriceUnit.PIECE) =
        Offer(id, id, title, brand, model, ref, cond, attrs, BigDecimal(price), currency, pack, unit, collectedAt = 5, external = true, isDemo = true)

    private val engine = PriceComparisonEngine(PriceNormalizer(table))

    @Test fun exampleFromTheSpec() {
        val c = engine.compare(offer("A", "210"), listOf(offer("B", "225"), offer("X", "239")))
        val s = c.stats!!
        assertEquals(listOf(3L, 210_000L, 239_000L, 225_000L, 29_000L), listOf(s.count.toLong(), s.lowest, s.highest, s.median, s.spread))
        assertEquals(29_000L, c.offers.last().deltaMillimes)
        assertEquals(MatchLevel.EXACT, c.offers.first().match.level)
    }

    @Test fun differentRamOrConditionIsNotTheSameProduct() {
        val ref = offer("A", "1500", attrs = mapOf("ram" to "8 Go"))
        val ram = engine.compare(ref, listOf(offer("B", "1700", attrs = mapOf("ram" to "16 Go"))))
        assertEquals(MatchLevel.SIMILAR, ram.offers.single().match.level)
        assertTrue(Difference.SPECS in ram.offers.single().match.differences)
        assertNull(ram.stats)
        val used = engine.compare(ref, listOf(offer("B", "900", cond = Condition.GOOD, attrs = ref.attributes)))
        assertEquals(MatchLevel.SIMILAR, used.offers.single().match.level)
        assertTrue(Difference.CONDITION in used.offers.single().match.differences)
        assertNull(used.stats)
    }

    @Test fun missingInformationIsOnlyProbableAndForeignProductsAreDropped() {
        val c = engine.compare(offer("A", "210"), listOf(
            offer("B", "200", brand = "", model = "", ref = "nv s1", cond = null),
            offer("C", "50", brand = "Autre", model = "Z", ref = "Z9", title = "Aspirateur"),
            offer("D", "50", unit = PriceUnit.KG)))
        assertEquals(listOf("B"), c.offers.map { it.offer.id })
        assertEquals(MatchLevel.PROBABLE, c.offers.single().match.level)
    }

    @Test fun normalizesCurrencyAndPacks() {
        val c = engine.compare(offer("A", "210"), listOf(offer("E", "50", "EUR"), offer("P", "2000", pack = 10), offer("G", "50", "GBP")))
        val by = c.offers.associateBy { it.offer.id }
        assertEquals(200_000L, by.getValue("E").unitMillimes)
        assertEquals(200_000L, by.getValue("P").unitMillimes)
        assertNull("aucun taux GBP : prix non converti", by.getValue("G").unitMillimes)
        assertEquals(3, c.stats!!.count)
    }

    @Test fun units() {
        assertTrue(UnitNormalizer.sameValue("1 To", "1024 Go")); assertTrue(UnitNormalizer.sameValue("2,2 kW", "2200 W"))
        assertTrue(UnitNormalizer.sameValue("0.5 kg", "500 g")); assertFalse(UnitNormalizer.sameValue("8 Go", "16 Go"))
        assertFalse(UnitNormalizer.sameValue("1 kg", "1 l")); assertTrue(UnitNormalizer.sameValue("NV-S1", "nv s1"))
        assertEquals(225L, PriceComparisonEngine.median(listOf(200, 250)))
    }

    @Test fun csvImport() {
        val r = PriceCsv.parse(PriceCsv.HEADER + "\n" +
            "Site A,\"SSD Nova, 1 To\",Nova,S1,NV-S1,new,239,TND,7,1 an,https://example.com/p,2026-12-01,storage=1 To\r\n" +
            "Site B,Sans prix,,,,,,TND,,,,2026-12-01,\n" +
            "Site C,Lien non sûr,,,,,10,TND,,,http://example.com,2026-12-01,\n" +
            "Site D,Date absente,,,,,10,TND,,,,,\n" +
            "Site E,Devise inconnue,,,,,10,XXX,,,,2026-12-01,\n", isDemo = true)
        assertEquals(listOf(3, 4, 5, 6), r.rejectedLines)
        val o = r.offers.single()
        assertEquals("SSD Nova, 1 To", o.title); assertEquals(Condition.NEW, o.condition); assertEquals("1 To", o.attributes["storage"])
        assertEquals(BigDecimal("7"), o.deliveryFee); assertTrue(o.isDemo && o.external)
        assertEquals(listOf(1), PriceCsv.parse("a,b\n1,2", false).rejectedLines)
    }
}
