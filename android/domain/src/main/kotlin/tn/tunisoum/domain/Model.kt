package tn.tunisoum.domain

import kotlinx.serialization.Serializable

enum class ListingKind { SELL, WANTED, SERVICE, CONSULTATION, TRANSPORT_OFFER, TRANSPORT_REQUEST }
enum class PriceMode { FIXED, NEGOTIABLE, QUOTE, FREE }
enum class SaleMode { RETAIL, WHOLESALE, BOTH }
enum class Condition { NEW, VERY_GOOD, GOOD, REFURBISHED, TO_REPAIR, FOR_PARTS;
    val isUsed get() = this != NEW }
enum class PriceUnit { PIECE, KG, LITRE, METRE, CARTON, PALLET, HOUR, JOB }
enum class ContactChannel { CALL, WHATSAPP, SMS }

/** DRAFT : brouillon. QUEUED : prête, en attente du serveur. SYNCED : en ligne, confirmée par le serveur. PAUSED : désactivée. REVIEW : reçue, un modérateur la vérifie. REJECTED : refusée. EXPIRED : durée de publication terminée. */
enum class ListingStatus { DRAFT, QUEUED, SYNCED, PAUSED, REVIEW, REJECTED, EXPIRED }

@Serializable
data class MediaItem(
    val id: String,
    /** Chemin de fichier local ou URI `file:///android_asset/…` pour les images DEMO. */
    val hd: String,
    val medium: String = hd,
    val thumb: String = hd,
    val hash: Long = 0,
    val video: Boolean = false,
    val durationMs: Long = 0,
)

data class Listing(
    val id: String,
    val kind: ListingKind = ListingKind.SELL,
    val title: String = "",
    val description: String = "",
    val categoryId: String = "",
    val subcategoryId: String = "",
    val brand: String = "",
    val model: String = "",
    val reference: String = "",
    val condition: Condition? = null,
    val priceMode: PriceMode = PriceMode.FIXED,
    val saleMode: SaleMode = SaleMode.RETAIL,
    val priceMillimes: Long? = null,
    val oldPriceMillimes: Long? = null,
    val unit: PriceUnit = PriceUnit.PIECE,
    val tiers: List<PriceTier> = emptyList(),
    val quantity: Int? = 1,
    val governorate: String = "",
    val city: String = "",
    val delivery: Boolean = false,
    val warranty: String = "",
    val defects: String = "",
    val attributes: Map<String, String> = emptyMap(),
    val media: List<MediaItem> = emptyList(),
    val sellerId: String = "",
    val sellerName: String = "",
    val phone: String = "",
    val whatsapp: String = "",
    val status: ListingStatus = ListingStatus.DRAFT,
    val isDemo: Boolean = false,
    val isMine: Boolean = false,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val views: Int = 0,
    val wizardStep: Int = 0,
    val sellerVerified: Boolean = false,
    /** Mise en avant payée ou offerte : toujours signalée à l'acheteur. */
    val promoted: Boolean = false,
    /** Raison donnée par le serveur ou le modérateur. */
    val statusNote: String = "",
    /** Code INS de la délégation, vide si la personne ne l'a pas précisée. */
    val delegation: String = "",
    /** Plus petite quantité vendue, pour la vente en gros. */
    val minQuantity: Int = 1,
    /** Fin de publication donnée par le serveur ; 0 si inconnue. */
    val expiresAt: Long = 0,
    /** Accord du vendeur pour montrer son numéro aux personnes connectées. Sans lui, le numéro reste privé. */
    val showPhone: Boolean = false,
) {
    val cover get() = media.firstOrNull { !it.video }
    val hasPrice get() = priceMillimes != null && (priceMode == PriceMode.FIXED || priceMode == PriceMode.NEGOTIABLE)
    val isPublic get() = status == ListingStatus.QUEUED || status == ListingStatus.SYNCED
}

enum class ListingIssue(val step: Int) {
    CATEGORY_MISSING(1), TITLE_TOO_SHORT(3), PRICE_MISSING(4), TIERS_INVALID(4), OLD_PRICE_INVALID(4),
    QUANTITY_INVALID(5), MIN_QUANTITY_INVALID(5), LOCATION_MISSING(6), NAME_MISSING(7), PHONE_INVALID(7)
}

object ListingValidator {
    /** Huit chiffres tunisiens (indicatif +216 facultatif) ou numéro international E.164. */
    fun normalizePhone(input: String): String? {
        val s = input.filterNot { it.isWhitespace() || it in "-.()" }.map { c ->
            if (c.isDigit()) Character.digit(c, 10).digitToChar() else c
        }.joinToString("").replaceFirst(Regex("^00"), "+")
        val digits = s.removePrefix("+")
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return null
        return when {
            s.startsWith("+216") -> if (digits.length == 11 && digits[3] in "234579") "+$digits" else null
            s.startsWith("+") -> if (digits.length in 8..15 && digits[0] != '0') "+$digits" else null
            digits.length == 8 && digits[0] in "234579" -> "+216$digits"
            digits.length == 11 && digits.startsWith("216") -> "+$digits"
            else -> null
        }
    }

    fun validate(l: Listing): List<ListingIssue> = buildList {
        if (l.categoryId.isBlank()) add(ListingIssue.CATEGORY_MISSING)
        if (l.title.trim().length < 5) add(ListingIssue.TITLE_TOO_SHORT)
        val needsPrice = l.priceMode == PriceMode.FIXED || l.priceMode == PriceMode.NEGOTIABLE
        if (needsPrice && (l.priceMillimes ?: 0) <= 0) add(ListingIssue.PRICE_MISSING)
        if (needsPrice && l.priceMillimes != null && l.saleMode != SaleMode.RETAIL &&
            Pricing.validateTiers(l.priceMillimes, l.tiers) != null) add(ListingIssue.TIERS_INVALID)
        if (l.oldPriceMillimes != null && l.priceMillimes != null && l.oldPriceMillimes <= l.priceMillimes) add(ListingIssue.OLD_PRICE_INVALID)
        if (l.quantity != null && l.quantity < 1) add(ListingIssue.QUANTITY_INVALID)
        if (l.minQuantity < 1 || (l.quantity != null && l.quantity >= 1 && l.minQuantity > l.quantity)) add(ListingIssue.MIN_QUANTITY_INVALID)
        if (l.governorate.isBlank()) add(ListingIssue.LOCATION_MISSING)
        if (l.sellerName.isBlank()) add(ListingIssue.NAME_MISSING)
        // Le numéro est facultatif : on peut discuter et négocier sans le donner.
        if (listOf(l.phone, l.whatsapp).any { it.isNotBlank() && normalizePhone(it) == null }) add(ListingIssue.PHONE_INVALID)
    }
}

/** ANNONCE PRO : propose un titre et signale ce qui manque, sans jamais inventer une valeur. */
object ListingAssistant {
    fun suggestTitle(subcategoryName: String, l: Listing, conditionLabel: String?, titleAttributes: List<String>): String? {
        val head = listOf(subcategoryName, l.brand, l.model).map { it.trim() }.filter { it.isNotEmpty() }
            .fold(mutableListOf<String>()) { acc, s -> if (acc.none { it.contains(s, true) }) acc.add(s); acc }
        val parts = titleAttributes.map { it.trim() }.filter { it.isNotEmpty() }
        if (l.brand.isBlank() && l.model.isBlank() && parts.isEmpty()) return null
        return (listOf(head.joinToString(" ")) + parts + listOfNotNull(conditionLabel))
            .filter { it.isNotBlank() }.joinToString(" — ").take(120)
    }

    enum class Tip { ADD_PHOTOS, ADD_MORE_PHOTOS, LONGER_TITLE, LONGER_DESCRIPTION, ADD_BRAND_MODEL, ADD_SPECS, STATE_CONDITION, DESCRIBE_DEFECTS, ADD_WARRANTY }
    data class Quality(val score: Int, val tips: List<Tip>)

    fun quality(l: Listing): Quality {
        val goods = l.kind == ListingKind.SELL
        val photos = l.media.count { !it.video }
        val checks = buildList {
            if (goods || l.kind == ListingKind.WANTED) add(Triple(20, photos >= 1, Tip.ADD_PHOTOS))
            if (goods) add(Triple(15, photos >= 3, Tip.ADD_MORE_PHOTOS))
            add(Triple(15, l.title.trim().length >= 20, Tip.LONGER_TITLE))
            add(Triple(15, l.description.trim().length >= 60, Tip.LONGER_DESCRIPTION))
            if (goods) {
                add(Triple(10, l.brand.isNotBlank() || l.model.isNotBlank(), Tip.ADD_BRAND_MODEL))
                add(Triple(10, l.attributes.count { it.value.isNotBlank() } >= 2, Tip.ADD_SPECS))
                add(Triple(5, l.condition != null, Tip.STATE_CONDITION))
                add(Triple(5, l.condition?.isUsed != true || l.defects.isNotBlank(), Tip.DESCRIBE_DEFECTS))
                add(Triple(5, l.warranty.isNotBlank(), Tip.ADD_WARRANTY))
            }
        }
        val max = checks.sumOf { it.first }
        val got = checks.filter { it.second }.sumOf { it.first }
        val missing = checks.filterNot { it.second }.map { it.third }
        return Quality(got * 100 / max, if (Tip.ADD_PHOTOS in missing) missing - Tip.ADD_MORE_PHOTOS else missing)
    }
}
