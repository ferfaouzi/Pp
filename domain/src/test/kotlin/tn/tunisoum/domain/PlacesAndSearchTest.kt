package tn.tunisoum.domain

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PlacesAndSearchTest {
    private val catalog = Catalog.parse(File("../app/src/main/assets/catalog.json").readText())
    private val engine = SearchEngine { l -> catalog.category(l.categoryId)?.name?.all.orEmpty() }
    private fun l(id: String, title: String, gov: String = "tunis", del: String = "", brand: String = "", qty: Int? = 1, cat: String = "cars") =
        Listing(id, title = title, governorate = gov, delegation = del, brand = brand, quantity = qty, categoryId = cat, status = ListingStatus.SYNCED, createdAt = id.hashCode().toLong())
    private fun ids(all: List<Listing>, f: SearchFilter) = engine.search(all, f).map { it.id }

    @Test fun delegations() {
        assertEquals(279, Delegations.all.size); assertEquals(279, Delegations.all.map { it.id }.toSet().size)
        assertEquals(Governorates.all.map { it.first }.toSet(), Delegations.all.map { it.governorate }.toSet())
        assertTrue(Delegations.all.all { it.center.inTunisia && it.fr.isNotBlank() && it.ar.isNotBlank() })
        assertEquals("قرطاج", Delegations.name("1151", "ar"))
        val tunis = Delegations.center("tunis", "")!!; val sfax = Delegations.center("sfax", "")!!
        assertTrue("${tunis.kmTo(sfax)}", tunis.kmTo(sfax) in 210.0..250.0); assertEquals(0.0, tunis.kmTo(tunis), 1e-9)
    }
    @Test fun dialectFindsFrenchAndArabic() {
        val all = listOf(l("a", "Voiture Golf 7"), l("b", "سيارة شعبية"), l("c", "Réfrigérateur Samsung", cat = "appliances"))
        assertEquals(setOf("a", "b"), ids(all, SearchFilter("كرهبة")).toSet()); assertEquals(setOf("a", "b"), ids(all, SearchFilter("karhba")).toSet())
        assertEquals(listOf("c"), ids(all, SearchFilter("فريجيدار"))); assertEquals(listOf("c"), ids(all, SearchFilter("الثلاجة")))
        // Le mot écrit passe avant son synonyme.
        assertEquals("b", ids(all, SearchFilter("سيارة")).first())
    }
    @Test fun placeStockAndDistance() {
        val all = listOf(l("sfax", "Lit", "sfax"), l("carthage", "Lit", "tunis", "1151"), l("medina", "Lit", "tunis", "1152", qty = 0))
        assertEquals(listOf("carthage"), ids(all, SearchFilter(governorate = "tunis", delegation = "1151")))
        assertEquals(setOf("sfax", "carthage"), ids(all, SearchFilter(inStockOnly = true)).toSet())
        val here = GeoPoint(36.80, 10.17)
        assertEquals(listOf("medina", "carthage", "sfax"), ids(all, SearchFilter(near = here, sort = SortBy.DISTANCE)))
        assertEquals(listOf("medina", "carthage"), ids(all, SearchFilter(near = here, maxKm = 50, sort = SortBy.DISTANCE)))
        assertEquals(listOf("carthage"), ids(all, SearchFilter("قرطاج")))
    }
    @Test fun suggestionsMixSources() {
        val s = engine.suggestions(listOf(l("a", "Samsung A54", brand = "Samsung")), "sam", catalog, listOf("samsung a12", "vélo"))
        assertEquals(listOf(Suggestion.Kind.HISTORY, Suggestion.Kind.BRAND, Suggestion.Kind.TITLE), s.map { it.kind })
        val c = engine.suggestions(emptyList(), "tracteur", catalog); assertEquals("agriculture" to "tractors", c.first().let { it.categoryId to it.subcategoryId })
        assertEquals("tractors", engine.suggestions(emptyList(), "تراكتور", catalog).first().subcategoryId)
        assertTrue(engine.suggestions(emptyList(), "t", catalog).isEmpty())
    }
    @Test fun duplicates() {
        val old = l("a", "Tracteur Fiat 640 bon état").copy(media = listOf(MediaItem("p", "x", hash = 0b1111L)))
        assertEquals("a", DuplicateFinder.find(l("n", "tracteur FIAT 640, bon etat"), listOf(old))?.id)
        assertNull(DuplicateFinder.find(l("n", "Tracteur John Deere 5090"), listOf(old)))
        assertNull(DuplicateFinder.find(l("n", "Tracteur Fiat 640 bon état").copy(categoryId = "misc"), listOf(old)))
        assertEquals("a", DuplicateFinder.find(l("n", "Autre titre").copy(media = listOf(MediaItem("q", "y", hash = 0b1110L))), listOf(old))?.id)
        assertNull("jamais elle-même", DuplicateFinder.find(old, listOf(old)))
    }
    @Test fun minimumQuantity() {
        val w = l("a", "Farine", qty = 100).copy(minQuantity = 10, priceMillimes = 1000)
        assertEquals(NegotiationResult.Error(NegotiationResult.Reason.BELOW_MINIMUM), NegotiationEngine.start("n", w, 5, 900, "", 0)); assertTrue(NegotiationEngine.start("n", w, 10, 900, "", 0) is NegotiationResult.Ok)
        assertTrue(ListingIssue.MIN_QUANTITY_INVALID in ListingValidator.validate(w.copy(minQuantity = 101)))
    }
}
