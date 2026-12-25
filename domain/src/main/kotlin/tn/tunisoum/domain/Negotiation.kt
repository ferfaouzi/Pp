package tn.tunisoum.domain

import kotlinx.serialization.Serializable

enum class Party { BUYER, SELLER; fun other() = if (this == BUYER) SELLER else BUYER }
enum class NegotiationStatus { PENDING, COUNTERED, ACCEPTED, REFUSED, EXPIRED, CANCELLED;
    val isOpen get() = this == PENDING || this == COUNTERED }

@Serializable
data class NegotiationOffer(val by: Party, val quantity: Int, val unitMillimes: Long, val conditions: String, val at: Long) {
    val totalMillimes: Long get() = Math.multiplyExact(unitMillimes, quantity.toLong())
}

data class Negotiation(
    val id: String,
    val listingId: String,
    val listingTitle: String,
    val initialUnitMillimes: Long?,
    val offers: List<NegotiationOffer>,
    val status: NegotiationStatus,
    val expiresAt: Long,
    val updatedAt: Long,
    val iAm: Party = Party.BUYER,
) {
    val last get() = offers.last()
    /** Économie par rapport au prix affiché pour la même quantité ; null sans prix affiché. */
    val savingsMillimes get() = initialUnitMillimes?.let { (it - last.unitMillimes) * last.quantity }
}

sealed interface NegotiationResult {
    data class Ok(val negotiation: Negotiation) : NegotiationResult
    data class Error(val reason: Reason) : NegotiationResult
    enum class Reason { CLOSED, NOT_YOUR_TURN, INVALID_OFFER, BELOW_MINIMUM, NEEDS_CONFIRMATION }
}

/** Une offre acceptée est un accord de principe, jamais un paiement. */
object NegotiationEngine {
    const val VALIDITY_MS = 7L * 24 * 3600 * 1000

    fun start(id: String, listing: Listing, quantity: Int, unitMillimes: Long, conditions: String, now: Long): NegotiationResult {
        if (!valid(quantity, unitMillimes)) return NegotiationResult.Error(NegotiationResult.Reason.INVALID_OFFER)
        if (quantity < listing.minQuantity) return NegotiationResult.Error(NegotiationResult.Reason.BELOW_MINIMUM)
        val initial = if (listing.hasPrice) Pricing.quote(listing.priceMillimes!!, listing.tiers, quantity).unitMillimes else null
        return NegotiationResult.Ok(Negotiation(id, listing.id, listing.title, initial,
            listOf(NegotiationOffer(Party.BUYER, quantity, unitMillimes, conditions.trim(), now)),
            NegotiationStatus.PENDING, now + VALIDITY_MS, now))
    }

    fun counter(n: Negotiation, by: Party, quantity: Int, unitMillimes: Long, conditions: String, now: Long): NegotiationResult =
        guard(n, by, now) {
            if (!valid(quantity, unitMillimes)) NegotiationResult.Error(NegotiationResult.Reason.INVALID_OFFER)
            else NegotiationResult.Ok(n.copy(offers = n.offers + NegotiationOffer(by, quantity, unitMillimes, conditions.trim(), now),
                status = NegotiationStatus.COUNTERED, expiresAt = now + VALIDITY_MS, updatedAt = now))
        }

    fun accept(n: Negotiation, by: Party, confirmed: Boolean, now: Long): NegotiationResult = guard(n, by, now) {
        if (!confirmed) NegotiationResult.Error(NegotiationResult.Reason.NEEDS_CONFIRMATION)
        else NegotiationResult.Ok(n.copy(status = NegotiationStatus.ACCEPTED, updatedAt = now))
    }

    fun refuse(n: Negotiation, by: Party, now: Long): NegotiationResult =
        guard(n, by, now) { NegotiationResult.Ok(n.copy(status = NegotiationStatus.REFUSED, updatedAt = now)) }

    fun cancel(n: Negotiation, now: Long): NegotiationResult =
        if (!effective(n, now).status.isOpen) NegotiationResult.Error(NegotiationResult.Reason.CLOSED)
        else NegotiationResult.Ok(n.copy(status = NegotiationStatus.CANCELLED, updatedAt = now))

    fun effective(n: Negotiation, now: Long): Negotiation =
        if (n.status.isOpen && now >= n.expiresAt) n.copy(status = NegotiationStatus.EXPIRED) else n

    private fun valid(quantity: Int, unit: Long) = quantity in 1..1_000_000 && unit in 1..Money.MAX_MILLIMES &&
        runCatching { Math.multiplyExact(unit, quantity.toLong()) }.isSuccess

    private inline fun guard(n: Negotiation, by: Party, now: Long, block: () -> NegotiationResult): NegotiationResult = when {
        !effective(n, now).status.isOpen -> NegotiationResult.Error(NegotiationResult.Reason.CLOSED)
        n.last.by == by -> NegotiationResult.Error(NegotiationResult.Reason.NOT_YOUR_TURN)
        else -> block()
    }
}
