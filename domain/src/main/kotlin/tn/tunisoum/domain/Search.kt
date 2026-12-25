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

enum class SortBy { RELEVANCE, NEWEST, PRICE_ASC, PRICE_DESC }

data class SearchFilter(
    val query: String = "",
    val kinds: Set<ListingKind> = emptySet(),
    val categoryId: String? = null,
    val subcategoryId: String? = null,
    val governorate: String? = null,
    val minMillimes: Long? = null,
    val maxMillimes: Long? = null,
    val condition: ConditionFilter = ConditionFilter.ANY,
    val wholesaleOnly: Boolean = false,
    val freeOnly: Boolean = false,
    val negotiableOnly: Boolean = false,
    val deliveryOnly: Boolean = false,
    val warrantyOnly: Boolean = false,
    val promoOnly: Boolean = false,
    val sort: SortBy = SortBy.RELEVANCE,
) {
    enum class ConditionFilter { ANY, NEW, USED }
    val activeCount get() = listOf(categoryId != null, subcategoryId != null, governorate != null, minMillimes != null, maxMillimes != null,
        condition != ConditionFilter.ANY, wholesaleOnly, freeOnly, negotiableOnly, deliveryOnly, warrantyOnly, promoOnly).count { it }
}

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
            (f.governorate == null || l.governorate == f.governorate) &&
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
        val weak = TextNormalizer.tokens("${l.description} ${l.city} ${l.attributes.values.joinToString(" ")}")
        var total = 0
        for (q in query) {
            val s = maxOf(best(q, title) * 3, best(q, strong) * 2, best(q, weak))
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

    fun suggestions(all: List<Listing>, query: String, limit: Int = 6): List<String> {
        if (TextNormalizer.normalize(query).length < 2) return emptyList()
        return search(all, SearchFilter(query = query)).map { it.title }.distinct().take(limit)
    }

    companion object {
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
