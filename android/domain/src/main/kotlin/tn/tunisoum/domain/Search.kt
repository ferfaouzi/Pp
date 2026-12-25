package tn.tunisoum.domain

import java.text.Normalizer

object TextNormalizer {
    private val marks = Regex("\\p{Mn}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    /** Minuscules, sans accents ni tachkil ; unifie أإآ→ا, ة→ه, ى→ي ; chiffres arabes → latins. */
    fun normalize(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")
        .map { c -> when (c) {
            'أ', 'إ', 'آ', 'ٱ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; 'ـ' -> ' '
            else -> if (c.isDigit()) Character.digit(c, 10).digitToChar() else c
        } }.joinToString("").replace(separators, " ").trim()

    fun tokens(s: String) = normalize(s).split(' ').filter { it.isNotEmpty() }
}

enum class SortBy { RELEVANCE, NEWEST, PRICE_ASC, PRICE_DESC, DISTANCE }

data class SearchFilter(
    val query: String = "",
    val kinds: Set<ListingKind> = emptySet(),
    val categoryId: String? = null,
    val subcategoryId: String? = null,
    val governorate: String? = null,
    val delegation: String? = null,
    val minMillimes: Long? = null,
    val maxMillimes: Long? = null,
    val condition: ConditionFilter = ConditionFilter.ANY,
    val wholesaleOnly: Boolean = false,
    val freeOnly: Boolean = false,
    val negotiableOnly: Boolean = false,
    val deliveryOnly: Boolean = false,
    val warrantyOnly: Boolean = false,
    val promoOnly: Boolean = false,
    val inStockOnly: Boolean = false,
    /** Position arrondie de la personne, seulement si elle l'a permise. Nécessaire au tri par distance. */
    val near: GeoPoint? = null,
    val maxKm: Int? = null,
    val sort: SortBy = SortBy.RELEVANCE,
) {
    enum class ConditionFilter { ANY, NEW, USED }
    val activeCount get() = listOf(categoryId != null, subcategoryId != null, governorate != null, delegation != null, inStockOnly, near != null && maxKm != null, minMillimes != null, maxMillimes != null,
        condition != ConditionFilter.ANY, wholesaleOnly, freeOnly, negotiableOnly, deliveryOnly, warrantyOnly, promoOnly).count { it }
}

/** [categoryId] est rempli pour une rubrique ; l'écran affiche alors son nom dans la langue de la personne. */
data class Suggestion(val kind: Kind, val text: String, val categoryId: String? = null, val subcategoryId: String? = null) { enum class Kind { HISTORY, CATEGORY, BRAND, TITLE } }

/** Recherche locale tolérante aux fautes simples. [extraText] ajoute p. ex. les noms de catégories traduits. */
class SearchEngine(private val extraText: (Listing) -> String = { "" }) {

    fun search(all: List<Listing>, f: SearchFilter): List<Listing> {
        val q = TextNormalizer.tokens(f.query)
        val scored = all.asSequence().filter { matches(it, f) }.mapNotNull { l ->
            val s = if (q.isEmpty()) 0 else score(l, q) ?: return@mapNotNull null
            l to s
        }.toList()
        val newest = compareByDescending<Pair<Listing, Int>> { it.first.createdAt }
        val order = when (f.sort) {
            SortBy.RELEVANCE -> compareByDescending<Pair<Listing, Int>> { it.second }.then(newest)
            SortBy.NEWEST -> newest
            SortBy.PRICE_ASC -> compareBy<Pair<Listing, Int>, Long?>(nullsLast()) { comparablePrice(it.first) }.then(newest)
            SortBy.DISTANCE -> compareBy<Pair<Listing, Int>, Double?>(nullsLast()) { distanceKm(it.first, f.near) }.then(newest)
            SortBy.PRICE_DESC -> compareBy<Pair<Listing, Int>, Long?>(nullsLast(reverseOrder())) { comparablePrice(it.first) }.then(newest)
        }
        return scored.sortedWith(order).map { it.first }
    }

    private fun comparablePrice(l: Listing): Long? = when {
        l.priceMode == PriceMode.FREE -> 0
        l.hasPrice -> l.priceMillimes
        else -> null
    }

    private fun matches(l: Listing, f: SearchFilter): Boolean {
        val price = comparablePrice(l)
        return (f.kinds.isEmpty() || l.kind in f.kinds) &&
            (f.categoryId == null || l.categoryId == f.categoryId) &&
            (f.subcategoryId == null || l.subcategoryId == f.subcategoryId) &&
            (f.governorate == null || l.governorate == f.governorate) && (f.delegation == null || l.delegation == f.delegation) &&
            (!f.inStockOnly || l.quantity != 0) && (f.near == null || f.maxKm == null || (distanceKm(l, f.near) ?: Double.MAX_VALUE) <= f.maxKm) &&
            (f.minMillimes == null || (price != null && price >= f.minMillimes)) &&
            (f.maxMillimes == null || (price != null && price <= f.maxMillimes)) &&
            when (f.condition) {
                SearchFilter.ConditionFilter.ANY -> true
                SearchFilter.ConditionFilter.NEW -> l.condition == Condition.NEW
                SearchFilter.ConditionFilter.USED -> l.condition?.isUsed == true
            } &&
            (!f.wholesaleOnly || l.saleMode != SaleMode.RETAIL) &&
            (!f.freeOnly || l.priceMode == PriceMode.FREE) &&
            (!f.negotiableOnly || l.priceMode == PriceMode.NEGOTIABLE) &&
            (!f.deliveryOnly || l.delivery) && (!f.warrantyOnly || l.warranty.isNotBlank()) &&
            (!f.promoOnly || l.oldPriceMillimes != null)
    }

    private fun score(l: Listing, query: List<String>): Int? {
        val title = TextNormalizer.tokens(l.title)
        val strong = TextNormalizer.tokens("${l.brand} ${l.model} ${l.reference} ${extraText(l)}")
        val weak = TextNormalizer.tokens("${l.description} ${l.city} ${Delegations.find(l.delegation)?.all.orEmpty()} ${l.attributes.values.joinToString(" ")}")
        var total = 0
        for (q in query) {
            var s = maxOf(best(q, title) * 3, best(q, strong) * 2, best(q, weak))
            // Un synonyme compte un peu moins que le mot écrit, et sans tolérance aux fautes.
            for (w in Synonyms.of(q)) s = maxOf(s, if (w in title) 24 else if (w in strong) 16 else if (w in weak) 8 else 0)
            if (s == 0) return null
            total += s
        }
        return total
    }

    private fun best(q: String, words: List<String>): Int = words.maxOfOrNull { w ->
        val bare = if (w.startsWith("ال") && w.length > 4) w.drop(2) else w
        val bq = if (q.startsWith("ال") && q.length > 4) q.drop(2) else q
        when {
            bare == bq -> 10
            bare.startsWith(bq) -> 7
            bq.length >= 3 && bare.contains(bq) -> 4
            bq.length >= 4 && !bq.any { it.isDigit() } && distance(bare, bq) <= (if (bq.length >= 7) 2 else 1) -> 3
            else -> 0
        }
    } ?: 0

    /** Propose, dans l'ordre : ce que la personne a déjà cherché, les rubriques, les marques, puis des titres. */
    fun suggestions(all: List<Listing>, query: String, catalog: Catalog? = null, history: List<String> = emptyList(), limit: Int = 8): List<Suggestion> {
        val q = TextNormalizer.normalize(query); if (q.length < 2) return emptyList()
        val words = q.split(' '); val last = words.last(); val near = Synonyms.of(last) + last
        fun begins(text: String) = TextNormalizer.tokens(text).any { w -> val b = Synonyms.bare(w); near.any { b.startsWith(Synonyms.bare(it)) } }
        val old = history.filter { val h = TextNormalizer.normalize(it); h.startsWith(q) && h != q }.take(2).map { Suggestion(Suggestion.Kind.HISTORY, it) }
        val rubrics = catalog?.takeIf { words.size == 1 }?.categories.orEmpty().flatMap { c ->
            (if (begins(c.name.all)) listOf(Suggestion(Suggestion.Kind.CATEGORY, c.name.fr, c.id)) else emptyList()) + c.subcategories.filter { begins(it.name.all) }.map { Suggestion(Suggestion.Kind.CATEGORY, it.name.fr, c.id, it.id) }
        }.take(3)
        val brands = all.asSequence().map { it.brand.trim() }.filter { it.isNotEmpty() && TextNormalizer.normalize(it).let { b -> b.startsWith(q) && b != q } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(2).map { Suggestion(Suggestion.Kind.BRAND, it.key) }
        val titles = search(all, SearchFilter(query = query)).map { it.title }.distinct().take(limit).map { Suggestion(Suggestion.Kind.TITLE, it) }
        return (old + rubrics + brands + titles).distinctBy { listOf(TextNormalizer.normalize(it.text), it.categoryId, it.subcategoryId) }.take(limit)
    }

    companion object {
        fun distanceKm(l: Listing, from: GeoPoint?): Double? = from?.let { p -> Delegations.center(l.governorate, l.delegation)?.kmTo(p) }

        fun distance(a: String, b: String): Int {
            if (kotlin.math.abs(a.length - b.length) > 2) return 3
            // Distance de Damerau : l'inversion de deux lettres voisines compte pour une seule faute.
            var before = IntArray(0)
            var prev = IntArray(b.length + 1) { it }
            for (i in 1..a.length) {
                val cur = IntArray(b.length + 1); cur[0] = i
                for (j in 1..b.length) {
                    cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) cur[j] = minOf(cur[j], before[j - 2] + 1)
                }
                before = prev
                prev = cur
            }
            return prev[b.length]
        }
    }
}

/** Repère une annonce déjà publiée par la même personne. Il prévient, il ne bloque jamais. */
object DuplicateFinder {
    fun find(draft: Listing, others: List<Listing>): Listing? = others.filter { it.id != draft.id && it.kind == draft.kind && it.status != ListingStatus.DRAFT && it.categoryId == draft.categoryId }
        .map { it to likeness(draft, it) }.filter { it.second >= .8 }.maxByOrNull { it.second }?.first

    fun likeness(a: Listing, b: Listing): Double {
        val x = TextNormalizer.tokens(a.title).toSet(); val y = TextNormalizer.tokens(b.title).toSet()
        val title = if (x.isEmpty() || y.isEmpty()) 0.0 else x.intersect(y).size.toDouble() / x.union(y).size
        val sameReference = a.reference.isNotBlank() && TextNormalizer.normalize(a.reference) == TextNormalizer.normalize(b.reference) && a.condition == b.condition
        // Empreintes visuelles : moins de 6 bits d'écart sur 64, c'est la même photo recadrée ou recompressée.
        val samePhoto = a.cover?.hash.let { h -> h != null && h != 0L && b.media.any { !it.video && it.hash != 0L && java.lang.Long.bitCount(it.hash xor h) <= 5 } }
        return when { sameReference -> maxOf(title, .9); samePhoto -> maxOf(title, .85); else -> title }
    }
}
