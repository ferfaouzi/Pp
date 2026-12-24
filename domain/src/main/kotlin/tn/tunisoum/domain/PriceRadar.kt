package tn.tunisoum.domain

import java.math.BigDecimal
import java.math.RoundingMode

/** Une offre à comparer, interne (annonce TUNISOUM) ou externe (source autorisée, import CSV). */
data class Offer(
    val id: String,
    val source: String,
    val title: String,
    val brand: String,
    val model: String,
    val reference: String,
    val condition: Condition?,
    val attributes: Map<String, String>,
    val price: BigDecimal,
    val currency: String,
    val packSize: Int = 1,
    val unit: PriceUnit = PriceUnit.PIECE,
    val deliveryFee: BigDecimal? = null,
    val warranty: String = "",
    val url: String = "",
    val collectedAt: Long,
    val external: Boolean,
    val isDemo: Boolean,
)

enum class MatchLevel { EXACT, PROBABLE, SIMILAR, NOT_COMPARABLE }
enum class Difference { BRAND, MODEL, REFERENCE, CONDITION, SPECS, UNIT, MISSING_INFO }
data class MatchResult(val level: MatchLevel, val score: Int, val differences: Map<Difference, String>)

object ProductMatcher {
    fun match(a: Offer, b: Offer): MatchResult {
        val diffs = linkedMapOf<Difference, String>()
        fun differs(x: String, y: String) = x.isNotBlank() && y.isNotBlank() && !UnitNormalizer.sameValue(x, y)
        fun same(x: String, y: String) = x.isNotBlank() && y.isNotBlank() && UnitNormalizer.sameValue(x, y)

        if (a.unit != b.unit) {
            diffs[Difference.UNIT] = ""
            return MatchResult(MatchLevel.NOT_COMPARABLE, 0, diffs)
        }
        if (differs(a.brand, b.brand)) diffs[Difference.BRAND] = "${a.brand} ≠ ${b.brand}"
        if (differs(a.model, b.model)) diffs[Difference.MODEL] = "${a.model} ≠ ${b.model}"
        if (differs(a.reference, b.reference)) diffs[Difference.REFERENCE] = "${a.reference} ≠ ${b.reference}"
        val shared = a.attributes.keys intersect b.attributes.keys
        val specDiff = shared.filter { differs(a.attributes.getValue(it), b.attributes.getValue(it)) }
        if (specDiff.isNotEmpty()) diffs[Difference.SPECS] =
            specDiff.joinToString(", ") { "${a.attributes[it]} ≠ ${b.attributes[it]}" }
        val conditionGap = a.condition != null && b.condition != null && a.condition.isUsed != b.condition.isUsed
        if (conditionGap) diffs[Difference.CONDITION] = ""

        val sameBrand = same(a.brand, b.brand)
        val sameModel = same(a.model, b.model)
        val sameRef = same(a.reference, b.reference)
        val titleOverlap = overlap(a.title, b.title)
        val conditionKnown = a.condition != null && b.condition != null
        if (!conditionKnown || !(sameRef || (sameBrand && sameModel))) diffs[Difference.MISSING_INFO] = ""

        var score = 0
        if (sameBrand) score += 20
        if (sameModel) score += 30
        if (sameRef) score += 25
        if (shared.isNotEmpty() && specDiff.isEmpty()) score += 10
        if (conditionKnown && !conditionGap) score += 5
        score += (titleOverlap * 10).toInt()
        if (sameRef || sameModel) score = score.coerceAtLeast(60)
        if (specDiff.isNotEmpty() || conditionGap) score = score.coerceAtMost(55)
        if (Difference.MODEL in diffs || Difference.REFERENCE in diffs) score = score.coerceAtMost(45)
        if (Difference.BRAND in diffs) score = score.coerceAtMost(35)

        val identical = (sameBrand && sameModel) || (sameRef && Difference.BRAND !in diffs)
        val conflict = diffs.keys.any { it != Difference.MISSING_INFO }
        val level = when {
            identical && !conflict && conditionKnown -> MatchLevel.EXACT
            !conflict && (identical || (sameModel && titleOverlap >= 0.5)) -> MatchLevel.PROBABLE
            identical || sameModel || titleOverlap >= 0.5 -> MatchLevel.SIMILAR
            else -> MatchLevel.NOT_COMPARABLE
        }
        val bounded = when (level) {
            MatchLevel.EXACT -> score.coerceIn(85, 100)
            MatchLevel.PROBABLE -> score.coerceIn(60, 84)
            MatchLevel.SIMILAR -> score.coerceIn(25, 59)
            MatchLevel.NOT_COMPARABLE -> score.coerceAtMost(24)
        }
        return MatchResult(level, bounded, diffs)
    }

    private fun overlap(a: String, b: String): Double {
        val x = TextNormalizer.tokens(a).toSet(); val y = TextNormalizer.tokens(b).toSet()
        return if (x.isEmpty() || y.isEmpty()) 0.0 else (x intersect y).size.toDouble() / minOf(x.size, y.size)
    }
}

/** Ramène chaque offre à un prix unitaire en millimes TND ; null si le taux de change manque. */
class PriceNormalizer(private val rates: RateTable?) {
    fun toMillimes(amount: BigDecimal, currency: String): Long? {
        val tnd = if (currency == "TND") amount else rates?.let { CurrencyConverter.convert(it, amount, currency, "TND") } ?: return null
        return Money.ofDecimal(tnd)
    }
    fun unitMillimes(o: Offer): Long? = toMillimes(o.price, o.currency)?.let { UnitNormalizer.perUnit(it, o.packSize) }
}

data class ComparedOffer(val offer: Offer, val unitMillimes: Long?, val deliveryMillimes: Long?, val match: MatchResult,
    /** Écart par rapport au produit de référence ; négatif = moins cher. */
    val deltaMillimes: Long?, val deltaPercent: BigDecimal?)

data class ComparisonStats(val count: Int, val lowest: Long, val highest: Long, val median: Long, val spread: Long, val lastCollectedAt: Long)
data class Comparison(val referenceMillimes: Long?, val offers: List<ComparedOffer>, val stats: ComparisonStats?)

class PriceComparisonEngine(private val normalizer: PriceNormalizer) {
    /** Les statistiques ne couvrent que la référence et les correspondances exactes ou probables. */
    fun compare(reference: Offer, candidates: List<Offer>): Comparison {
        val ref = normalizer.unitMillimes(reference)
        val compared = candidates.filter { it.id != reference.id }.map { o ->
            val m = ProductMatcher.match(reference, o)
            val unit = normalizer.unitMillimes(o)
            val delta = if (ref != null && unit != null && m.level != MatchLevel.NOT_COMPARABLE) unit - ref else null
            ComparedOffer(o, unit, o.deliveryFee?.let { normalizer.toMillimes(it, o.currency) }, m, delta,
                if (delta != null && ref != null && ref > 0) Calculators.percentChange(delta, ref) else null)
        }.filter { it.match.level != MatchLevel.NOT_COMPARABLE }
            .sortedWith(compareBy<ComparedOffer> { it.match.level }.thenBy(nullsLast()) { it.unitMillimes })
        val solid = compared.filter { it.match.level <= MatchLevel.PROBABLE && it.unitMillimes != null }
        val prices = (solid.map { it.unitMillimes!! } + listOfNotNull(ref)).sorted()
        val stats = if (solid.isEmpty()) null else ComparisonStats(prices.size, prices.first(), prices.last(), median(prices),
            prices.last() - prices.first(), (solid.map { it.offer.collectedAt } + reference.collectedAt).max())
        return Comparison(ref, compared, stats)
    }

    companion object {
        fun median(sorted: List<Long>): Long {
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid]
            else BigDecimal(sorted[mid - 1]).add(BigDecimal(sorted[mid])).divide(BigDecimal(2), 0, RoundingMode.HALF_UP).longValueExact()
        }
    }
}

sealed interface SourceResult {
    data class Available(val offers: List<Offer>) : SourceResult
    data object NotConfigured : SourceResult
}

/** Contrat des sources de prix : API officielle, flux partenaire autorisé ou import CSV. */
interface PriceSource {
    val name: String
    suspend fun offersFor(reference: Offer): SourceResult
}

/** Import CSV : `source,title,brand,model,reference,condition,price,currency,delivery_fee,warranty,url,collected_at,attributes`. */
object PriceCsv {
    const val HEADER = "source,title,brand,model,reference,condition,price,currency,delivery_fee,warranty,url,collected_at,attributes"
    data class Result(val offers: List<Offer>, val rejectedLines: List<Int>)

    fun parse(text: String, isDemo: Boolean): Result {
        val rows = readRows(text.removePrefix("\uFEFF"))
        if (rows.isEmpty()) return Result(emptyList(), emptyList())
        val cols = rows.first().second.map { it.trim().lowercase() }
        if (!cols.containsAll(listOf("source", "title", "price", "currency", "collected_at"))) return Result(emptyList(), listOf(1))
        val offers = mutableListOf<Offer>(); val bad = mutableListOf<Int>()
        for ((line, cells) in rows.drop(1)) {
            fun cell(n: String) = cols.indexOf(n).takeIf { it >= 0 }?.let { cells.getOrNull(it) }?.trim().orEmpty()
            val price = Money.parseDecimal(cell("price"))?.takeIf { it.signum() > 0 }
            val date = runCatching { java.time.LocalDate.parse(cell("collected_at")).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
            val currency = cell("currency").uppercase()
            val url = cell("url")
            if (price == null || date == null || Currencies[currency] == null || cell("source").isEmpty() || cell("title").isEmpty() ||
                (url.isNotEmpty() && !url.startsWith("https://"))) { bad += line; continue }
            offers += Offer(
                id = "csv:" + listOf(cell("source"), cell("title"), cell("reference"), url).joinToString("|"),
                source = cell("source"), title = cell("title"), brand = cell("brand"), model = cell("model"), reference = cell("reference"),
                condition = Condition.entries.find { it.name == cell("condition").uppercase() },
                attributes = cell("attributes").split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }.toMap(),
                price = price, currency = currency, deliveryFee = Money.parseDecimal(cell("delivery_fee")), warranty = cell("warranty"),
                url = url, collectedAt = date, external = true, isDemo = isDemo)
        }
        return Result(offers.distinctBy { it.id }, bad)
    }

    private fun readRows(text: String): List<Pair<Int, List<String>>> {
        val rows = mutableListOf<Pair<Int, List<String>>>()
        var cells = mutableListOf<String>(); val cur = StringBuilder(); var quoted = false; var line = 1; var start = 1; var i = 0
        fun endRow() { cells.add(cur.toString()); cur.clear(); if (cells.any { it.isNotBlank() }) rows += start to cells; cells = mutableListOf() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { cells.add(cur.toString()); cur.clear() }
                c == '\n' && !quoted -> { endRow(); line++; start = line }
                c == '\r' -> Unit
                else -> { if (c == '\n') line++; cur.append(c) }
            }
            i++
        }
        endRow()
        return rows
    }
}
