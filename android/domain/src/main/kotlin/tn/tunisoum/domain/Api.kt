package tn.tunisoum.domain

import kotlinx.serialization.Serializable

/** Modèles échangés avec la base en ligne (supabase/migrations) et avec l'ancien serveur Ktor. */
object Api {
    const val V1 = "/api/v1"
    const val MAX_TITLE = 120; const val MAX_DESCRIPTION = 3000; const val MAX_SHORT = 100; const val MAX_MESSAGE = 2000; const val MAX_PHOTOS = 15; const val MIN_PASSWORD = 8; const val MAX_PASSWORD = 128
}

@Serializable data class ApiError(val error: String, val details: List<String> = emptyList())

@Serializable data class OtpRequest(val phone: String)
/** [newPassword] : la preuve par SMS permet aussi de choisir ou de remplacer le mot de passe. */
@Serializable data class OtpVerify(val phone: String, val code: String, val device: String = "", val newPassword: String? = null)
@Serializable data class RegisterRequest(val phone: String, val password: String, val name: String, val device: String = "")
@Serializable data class LoginRequest(val phone: String, val password: String, val device: String = "")
@Serializable data class PasswordRequest(val current: String? = null, val new: String)
/** Ce que ce serveur permet, pour que l'application ne propose pas un écran qui échouera. */
@Serializable data class ServerInfo(val sms: Boolean = false, val openSignup: Boolean = true, val listingDays: Int = 60, val announcement: String = "", val catalogVersion: Int = 0,
    /** Réglages des photos, choisis par l'administration pour rester dans l'espace de stockage gratuit. */
    val maxPhotos: Int = 6, val photoSide: Int = 1280, val photoQuality: Int = 78, val photoMaxKb: Int = 600, val video: Boolean = false)
@Serializable data class RefreshRequest(val refreshToken: String)
@Serializable data class Tokens(val accessToken: String, val refreshToken: String, val expiresAt: Long, val userId: String)

enum class AccountType { INDIVIDUAL, PROFESSIONAL, COMPANY }
enum class Role { USER, SUPPORT, MODERATOR, ADMIN, SUPERADMIN }

@Serializable
data class AccountProfile(val name: String = "", val shop: String = "", val about: String = "", val whatsapp: String = "", val governorate: String = "", val city: String = "",
    val hours: String = "", val type: AccountType = AccountType.INDIVIDUAL) { val displayName get() = shop.ifBlank { name } }
@Serializable data class Me(val id: String, val phone: String = "", val role: Role, val verified: Boolean, val profile: AccountProfile, val createdAt: Long,
    val phoneVerified: Boolean = true, val hasPassword: Boolean = false, val email: String = "", val emailVerified: Boolean = false)
@Serializable data class PublicUser(val id: String, val name: String, val about: String, val governorate: String, val city: String, val hours: String, val type: AccountType, val verified: Boolean,
    val memberSince: Long, val listings: Int, val rating: Double?, val reviews: Int, val phoneVerified: Boolean = true)

/** [phone] et [whatsapp] ne sont jamais renvoyés dans les listes : il faut un compte et une demande explicite de contact. */
@Serializable
data class ListingPayload(
    val id: String, val kind: ListingKind, val title: String, val description: String, val categoryId: String, val subcategoryId: String,
    val brand: String, val model: String, val reference: String, val condition: Condition?, val priceMode: PriceMode, val saleMode: SaleMode,
    val priceMillimes: Long?, val oldPriceMillimes: Long?, val unit: PriceUnit, val tiers: List<PriceTier>, val quantity: Int?, val governorate: String,
    val city: String, val delivery: Boolean, val warranty: String, val defects: String, val attributes: Map<String, String>, val version: Long,
    val sellerName: String = "", val phone: String = "", val whatsapp: String = "", val media: List<String> = emptyList(),
    val delegation: String = "", val minQuantity: Int = 1,
    /** Version du serveur sur laquelle cette modification a été faite ; 0 pour une nouvelle annonce. Sert à détecter un conflit. */
    val baseVersion: Long = 0,
    val showPhone: Boolean = false,
) {
    fun toListing() = Listing(id = id, kind = kind, title = title, description = description, categoryId = categoryId, subcategoryId = subcategoryId, brand = brand, model = model,
        reference = reference, condition = condition, priceMode = priceMode, saleMode = saleMode, priceMillimes = priceMillimes, oldPriceMillimes = oldPriceMillimes, unit = unit, tiers = tiers,
        quantity = quantity, governorate = governorate, city = city, delivery = delivery, warranty = warranty, defects = defects, attributes = attributes, sellerName = sellerName, phone = phone, whatsapp = whatsapp, delegation = delegation, minQuantity = minQuantity, showPhone = showPhone)

    companion object {
        fun of(l: Listing, version: Long, media: List<String>, base: Long = 0) = l.run { ListingPayload(id, kind, title, description, categoryId, subcategoryId, brand, model, reference, condition, priceMode, saleMode,
            priceMillimes, oldPriceMillimes, unit, tiers, quantity, governorate, city, delivery, warranty, defects, attributes, version, sellerName, phone, whatsapp, media, delegation, minQuantity, base, showPhone) }
    }
}

enum class Moderation { APPROVED, PENDING, REJECTED }

@Serializable
data class RemoteListing(val listing: ListingPayload, val sellerId: String, val sellerVerified: Boolean, val moderation: Moderation, val moderationNote: String = "", val paused: Boolean = false,
    val promoted: Boolean = false, val createdAt: Long, val updatedAt: Long, val expiresAt: Long = 0, val expired: Boolean = false)
@Serializable data class ListingPage(val items: List<RemoteListing>, val next: Int? = null)
@Serializable data class StoredFile(val bucket: String, val name: String)
@Serializable data class PausedRequest(val paused: Boolean)
@Serializable data class ContactInfo(val phone: String, val whatsapp: String)
@Serializable data class ListingStats(val listingId: String, val views: Int, val contacts: Int, val negotiations: Int)
@Serializable data class MediaUploaded(val id: String)

@Serializable data class OfferRequest(val id: String = "", val quantity: Int, val unitMillimes: Long, val conditions: String = "", val seenOffers: Int? = null)
@Serializable data class AnswerRequest(val confirmed: Boolean = false,
    /** Nombre d'offres affichées à l'écran : si une autre est arrivée entre-temps, la réponse est refusée. */
    val seenOffers: Int? = null)
@Serializable
data class RemoteNegotiation(val id: String, val listingId: String, val listingTitle: String, val initialUnitMillimes: Long?, val offers: List<NegotiationOffer>, val status: NegotiationStatus,
    val expiresAt: Long, val updatedAt: Long, val iAm: Party, val peerId: String, val peerName: String, val orderId: String? = null)

@Serializable data class OrderRequest(val delivery: Boolean, val address: String = "", val note: String = "")
@Serializable data class OrderActionRequest(val action: OrderAction, val note: String = "")
@Serializable data class OrderEvent(val action: String, val by: Party?, val note: String, val at: Long)
@Serializable
data class Order(val id: String, val negotiationId: String, val listingId: String, val listingTitle: String, val quantity: Int, val unitMillimes: Long, val totalMillimes: Long, val status: OrderStatus,
    val delivery: Boolean, val address: String, val note: String, val iAm: Party, val peerId: String, val peerName: String, val events: List<OrderEvent>, val reviewed: Boolean, val createdAt: Long, val updatedAt: Long)

@Serializable data class ReviewRequest(val rating: Int, val comment: String = "")
@Serializable data class Review(val author: String, val rating: Int, val comment: String, val at: Long)

@Serializable data class ConversationRequest(val listingId: String)
@Serializable data class Conversation(val id: String, val listingId: String, val listingTitle: String, val peerId: String, val peerName: String, val lastMessage: String, val lastAt: Long, val unread: Int, val blocked: Boolean)
@Serializable data class MessageRequest(val id: String, val body: String = "", val mediaId: String? = null)
@Serializable data class ChatMessage(val id: String, val seq: Long, val conversationId: String, val mine: Boolean, val body: String, val mediaId: String? = null, val at: Long)

enum class EventType { MESSAGE, NEGOTIATION, ORDER, LISTING, ACCOUNT }
@Serializable data class UserEvent(val id: Long, val type: EventType, val ref: String, val title: String, val at: Long)
@Serializable data class EventPage(val events: List<UserEvent>, val last: Long)

enum class ReportReason { SCAM, FORBIDDEN, COUNTERFEIT, WRONG_PRICE, OFFENSIVE, OTHER }
enum class ReportTarget { LISTING, USER }
@Serializable data class ReportRequest(val target: ReportTarget, val targetId: String, val reason: ReportReason, val details: String = "")

@Serializable data class FavoriteItem(val listingId: String, val priceWhenAdded: Long? = null, val addedAt: Long)
@Serializable data class FavoriteRequest(val priceWhenAdded: Long? = null, val addedAt: Long)
/** [listings] : les annonces encore lisibles ; les autres identifiants restent dans [items]. */
@Serializable data class FavoritePage(val items: List<FavoriteItem>, val listings: List<RemoteListing>)

@Serializable data class NotificationItem(val id: Long, val type: EventType, val ref: String, val title: String, val at: Long, val read: Boolean)
@Serializable data class NotificationPage(val items: List<NotificationItem>, val unread: Int, val next: Long? = null)

/** Publicité vendue ou offerte par l'administration ; toujours présentée comme telle. */
@Serializable data class Ad(val id: String, val title: String, val body: String = "", val url: String = "", val mediaId: String? = null, val category: String = "", val governorate: String = "")
/** Trame du canal temps réel : il y a du nouveau jusqu'au numéro [last]. Le contenu se lit ensuite par /events. */
@Serializable data class LiveSignal(val last: Long)
