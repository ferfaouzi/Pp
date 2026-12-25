package tn.tunisoum.domain

import org.junit.Assert.*
import org.junit.Test

class ListingSearchNegotiationTest {
    private val ok = Listing("1", title = "Moteur électrique triphasé", categoryId = "elec", priceMillimes = 500_000, governorate = "tunis",
        sellerName = "Test", phone = "20 123 456", priceMode = PriceMode.NEGOTIABLE, createdAt = 1)

    @Test fun validation() {
        assertEquals(emptyList<ListingIssue>(), ListingValidator.validate(ok))
        assertEquals(setOf(ListingIssue.CATEGORY_MISSING, ListingIssue.TITLE_TOO_SHORT, ListingIssue.PRICE_MISSING, ListingIssue.LOCATION_MISSING,
            ListingIssue.NAME_MISSING, ListingIssue.PHONE_INVALID), ListingValidator.validate(Listing("x")).toSet())
        assertTrue(ListingIssue.PRICE_MISSING !in ListingValidator.validate(ok.copy(priceMode = PriceMode.QUOTE, priceMillimes = null)))
        assertTrue(ListingIssue.OLD_PRICE_INVALID in ListingValidator.validate(ok.copy(oldPriceMillimes = 400_000)))
        assertTrue(ListingIssue.TIERS_INVALID in ListingValidator.validate(ok.copy(saleMode = SaleMode.BOTH, tiers = listOf(PriceTier(10, 600_000)))))
    }

    @Test fun phones() {
        assertEquals("+21620123456", ListingValidator.normalizePhone("20 123 456"))
        assertEquals("+21620123456", ListingValidator.normalizePhone("00216 20-123-456"))
        assertEquals("+21620123456", ListingValidator.normalizePhone("٢٠١٢٣٤٥٦"))
        assertEquals("+33612345678", ListingValidator.normalizePhone("+33 6 12 34 56 78"))
        listOf("", "123", "10123456", "+216123", "abc45678").forEach { assertNull(it, ListingValidator.normalizePhone(it)) }
    }

    @Test fun assistantNeverInventsATitle() {
        assertNull(ListingAssistant.suggestTitle("PC portable", Listing("1"), "Très bon état", emptyList()))
        assertEquals("PC portable Dell — Core i5 — 16 Go — Très bon état",
            ListingAssistant.suggestTitle("PC portable", Listing("1", brand = "Dell"), "Très bon état", listOf("Core i5", "16 Go")))
        assertEquals(ListingAssistant.Tip.ADD_PHOTOS, ListingAssistant.quality(ok).tips.first())
    }

    private val items = listOf(ok, ok.copy(id = "2", title = "جرّار فلاحي مستعمل", priceMillimes = 45_000_000, governorate = "beja", condition = Condition.GOOD, createdAt = 2),
        ok.copy(id = "3", title = "SSD 1 To", brand = "Nova", priceMode = PriceMode.QUOTE, priceMillimes = null, createdAt = 3),
        ok.copy(id = "4", title = "Consultation Android", kind = ListingKind.CONSULTATION, priceMode = PriceMode.FREE, priceMillimes = null, createdAt = 4))
    private fun ids(f: SearchFilter) = SearchEngine().search(items, f).map { it.id }

    @Test fun searchToleratesAccentsTyposAndArabic() {
        assertEquals(listOf("1"), ids(SearchFilter("moteur electrique")))
        assertEquals(listOf("1"), ids(SearchFilter("motuer")))
        assertEquals(listOf("2"), ids(SearchFilter("الجرار")))
        assertEquals(listOf("3"), ids(SearchFilter("nova ssd")))
        assertEquals(emptyList<String>(), ids(SearchFilter("réfrigérateur")))
    }

    @Test fun filtersAndSorts() {
        assertEquals(listOf("2"), ids(SearchFilter(governorate = "beja")))
        assertEquals(listOf("1"), ids(SearchFilter(minMillimes = 1, maxMillimes = 1_000_000)))
        assertEquals(listOf("4"), ids(SearchFilter(freeOnly = true)))
        assertEquals(listOf("2"), ids(SearchFilter(condition = SearchFilter.ConditionFilter.USED)))
        assertEquals(listOf("4", "1", "2", "3"), ids(SearchFilter(sort = SortBy.PRICE_ASC)))
        assertEquals(listOf("2", "1", "4", "3"), ids(SearchFilter(sort = SortBy.PRICE_DESC)))
    }

    private fun NegotiationResult.ok() = (this as NegotiationResult.Ok).negotiation
    private fun NegotiationResult.err() = (this as NegotiationResult.Error).reason

    @Test fun negotiationFromTheSpec() {
        var n = NegotiationEngine.start("n", ok, 10, 420_000, "", 0).ok()
        assertEquals(NegotiationStatus.PENDING, n.status); assertEquals(4_200_000L, n.last.totalMillimes); assertEquals(800_000L, n.savingsMillimes)
        assertEquals(NegotiationResult.Reason.NOT_YOUR_TURN, NegotiationEngine.accept(n, Party.BUYER, true, 1).err())
        n = NegotiationEngine.counter(n, Party.SELLER, 10, 460_000, "Livraison non comprise", 1).ok()
        n = NegotiationEngine.counter(n, Party.BUYER, 10, 440_000, "", 2).ok()
        assertEquals(NegotiationResult.Reason.NEEDS_CONFIRMATION, NegotiationEngine.accept(n, Party.SELLER, false, 3).err())
        n = NegotiationEngine.accept(n, Party.SELLER, true, 3).ok()
        assertEquals(NegotiationStatus.ACCEPTED, n.status); assertEquals(600_000L, n.savingsMillimes); assertEquals(3, n.offers.size)
        assertEquals(NegotiationResult.Reason.CLOSED, NegotiationEngine.cancel(n, 4).err())
    }

    @Test fun negotiationExpiresAndRejectsBadOffers() {
        assertEquals(NegotiationResult.Reason.INVALID_OFFER, NegotiationEngine.start("n", ok, 0, 1, "", 0).err())
        val n = NegotiationEngine.start("n", ok, 1, 400_000, "", 0).ok()
        assertEquals(NegotiationStatus.EXPIRED, NegotiationEngine.effective(n, NegotiationEngine.VALIDITY_MS).status)
        assertEquals(NegotiationResult.Reason.CLOSED, NegotiationEngine.accept(n, Party.SELLER, true, NegotiationEngine.VALIDITY_MS).err())
    }

    @Test fun syncOnlyConfirmsOnServerSuccess() {
        assertEquals(SyncOutcome.CONFIRMED, SyncPolicy.fromHttp(201)); assertEquals("un conflit n'est pas une réussite", SyncOutcome.REJECTED, SyncPolicy.fromHttp(409)); assertEquals(SyncOutcome.SIGN_IN_REQUIRED, SyncPolicy.fromHttp(401))
        listOf(408, 429, 500, 503).forEach { assertEquals(SyncOutcome.RETRY, SyncPolicy.fromHttp(it)) }
        assertEquals(SyncOutcome.REJECTED, SyncPolicy.fromHttp(422))
        assertEquals(ListingStatus.REVIEW, SyncPolicy.status(Moderation.PENDING, false)); assertEquals(ListingStatus.REJECTED, SyncPolicy.status(Moderation.REJECTED, true)); assertEquals(ListingStatus.PAUSED, SyncPolicy.status(Moderation.APPROVED, true)); assertEquals(ListingStatus.SYNCED, SyncPolicy.status(Moderation.APPROVED, false))
        assertEquals(SyncPolicy.key(SyncOpType.PUBLISH, "a", 1), SyncPolicy.key(SyncOpType.PUBLISH, "a", 1))
    }

    @Test fun everyChosenFilterIsCounted() { assertEquals(0, SearchFilter().activeCount); assertEquals(3, SearchFilter(categoryId = "electricity", subcategoryId = "motors", freeOnly = true).activeCount) }
}
