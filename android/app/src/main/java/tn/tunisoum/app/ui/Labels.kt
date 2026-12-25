package tn.tunisoum.app.ui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import tn.tunisoum.app.R
import tn.tunisoum.app.data.InquiryKind
import tn.tunisoum.app.data.Outcome
import tn.tunisoum.domain.*

val LocalCatalog = staticCompositionLocalOf<Catalog> { error("Catalog missing") }

/** Présence du serveur et du compte, pour que chaque écran dise la vérité sur ce qui est envoyé. */
val LocalServer = compositionLocalOf { ServerState() }

/** Conversion secondaire facultative ; renvoie null si l'option est coupée ou si aucun taux réel n'est connu. */
val LocalSecondPrice = compositionLocalOf<(Long) -> String?> { { null } }

@Composable @ReadOnlyComposable
fun lang(): String = when (LocalConfiguration.current.locales[0].language) { "ar" -> "ar"; "en" -> "en"; else -> "fr" }

/** Isole un montant ou une référence latine pour qu'il garde son ordre dans une phrase arabe. */
fun ltr(s: String) = "\u2066$s\u2069"
/** Texte écrit par une personne : dans l'interface arabe, il garde son propre sens de lecture, ponctuation comprise. */
@Composable
fun natural(s: String) = if (LocalLayoutDirection.current == LayoutDirection.Rtl && s.isNotEmpty()) s.lines().joinToString("\n") { "\u2068$it\u2069" } else s
fun money(millimes: Long) = ltr(Money.format(millimes))

@get:StringRes val ListingKind.label get() = when (this) {
    ListingKind.SELL -> R.string.kind_sell; ListingKind.WANTED -> R.string.kind_wanted; ListingKind.SERVICE -> R.string.kind_service
    ListingKind.CONSULTATION -> R.string.kind_consultation; ListingKind.TRANSPORT_OFFER -> R.string.kind_transport_offer; ListingKind.TRANSPORT_REQUEST -> R.string.kind_transport_request }
@get:StringRes val Condition.label get() = when (this) {
    Condition.NEW -> R.string.cond_new; Condition.VERY_GOOD -> R.string.cond_very_good; Condition.GOOD -> R.string.cond_good
    Condition.REFURBISHED -> R.string.cond_refurbished; Condition.TO_REPAIR -> R.string.cond_to_repair; Condition.FOR_PARTS -> R.string.cond_for_parts }
@get:StringRes val PriceUnit.label get() = when (this) {
    PriceUnit.PIECE -> R.string.unit_piece; PriceUnit.KG -> R.string.unit_kg; PriceUnit.LITRE -> R.string.unit_litre; PriceUnit.METRE -> R.string.unit_metre
    PriceUnit.CARTON -> R.string.unit_carton; PriceUnit.PALLET -> R.string.unit_pallet; PriceUnit.HOUR -> R.string.unit_hour; PriceUnit.JOB -> R.string.unit_job }
@get:StringRes val PriceMode.label get() = when (this) {
    PriceMode.FIXED -> R.string.price_fixed; PriceMode.NEGOTIABLE -> R.string.price_negotiable; PriceMode.QUOTE -> R.string.price_quote; PriceMode.FREE -> R.string.price_free }
@get:StringRes val SaleMode.label get() = when (this) {
    SaleMode.RETAIL -> R.string.sale_retail; SaleMode.WHOLESALE -> R.string.sale_wholesale; SaleMode.BOTH -> R.string.sale_both }
@get:StringRes val ListingStatus.label get() = when (this) {
    ListingStatus.DRAFT -> R.string.status_draft; ListingStatus.QUEUED -> R.string.status_queued; ListingStatus.SYNCED -> R.string.status_synced; ListingStatus.PAUSED -> R.string.status_paused
    ListingStatus.REVIEW -> R.string.status_review; ListingStatus.REJECTED -> R.string.status_rejected; ListingStatus.EXPIRED -> R.string.status_expired }
@get:StringRes val OrderStatus.label get() = when (this) {
    OrderStatus.PLACED -> R.string.order_placed; OrderStatus.CONFIRMED -> R.string.order_confirmed; OrderStatus.SHIPPED -> R.string.order_shipped
    OrderStatus.RECEIVED -> R.string.order_received; OrderStatus.CANCELLED -> R.string.order_cancelled; OrderStatus.DISPUTED -> R.string.order_disputed }
@get:StringRes val OrderAction.label get() = when (this) {
    OrderAction.CONFIRM -> R.string.act_confirm; OrderAction.SHIP -> R.string.act_ship; OrderAction.RECEIVE -> R.string.act_receive; OrderAction.CANCEL -> R.string.act_cancel; OrderAction.DISPUTE -> R.string.act_dispute }
@get:StringRes val ReportReason.label get() = when (this) {
    ReportReason.SCAM -> R.string.r_scam; ReportReason.FORBIDDEN -> R.string.r_forbidden; ReportReason.COUNTERFEIT -> R.string.r_counterfeit
    ReportReason.WRONG_PRICE -> R.string.r_wrong_price; ReportReason.OFFENSIVE -> R.string.r_offensive; ReportReason.OTHER -> R.string.r_other }
@get:StringRes val AccountType.label get() = when (this) {
    AccountType.INDIVIDUAL -> R.string.type_individual; AccountType.PROFESSIONAL -> R.string.type_professional; AccountType.COMPANY -> R.string.type_company }

/** Chaque code d'erreur du serveur devient une phrase qui dit quoi faire. */
@StringRes fun errorText(code: String): Int = when (code.substringBefore(':')) {
    Outcome.OFFLINE -> R.string.err_offline; Outcome.NO_SERVER -> R.string.err_no_server; Outcome.SIGNED_OUT, "session_expired" -> R.string.need_account; "too_many_requests" -> R.string.err_too_many
    "over_request_rate_limit" -> R.string.err_too_many; "otp_expired", "invalid_code" -> R.string.err_code; "blocked", "user_banned" -> R.string.err_blocked
    "invalid_credentials" -> R.string.err_credentials; "weak_password" -> R.string.err_weak_password; "same_password" -> R.string.err_same_password; "user_already_exists", "email_exists" -> R.string.err_user_exists
    "validation_failed", "email_address_invalid" -> R.string.err_email; "confirm_email", "email_not_confirmed" -> R.string.err_confirm_email; "over_email_send_rate_limit", "email_address_not_authorized", "signup_disabled" -> R.string.err_mail_off
    SyncPolicy.CONFLICT -> R.string.err_conflict; "too_many_listings" -> R.string.err_too_many_listings; "offer_changed" -> R.string.err_offer_changed; "below_minimum" -> R.string.err_below_minimum
    "phone_private" -> R.string.err_phone_private; "too_many_photos" -> R.string.err_too_many_photos; "upload_refused" -> R.string.err_upload; "blocked_user" -> R.string.chat_blocked
    "already_negotiating" -> R.string.err_already_negotiating; "closed" -> R.string.err_closed; "not_your_turn" -> R.string.err_turn; "not_enough_stock" -> R.string.err_stock
    "not_allowed", "not_accepted", "not_received", "already_reviewed", "too_many_offers", "own_listing", "buyer_only", "forbidden" -> R.string.err_not_allowed; "open_orders" -> R.string.err_open_orders; "reason_required" -> R.string.err_reason
    "invalid_phone" -> R.string.issue_phone; "not_found" -> R.string.err_not_found; "removed" -> R.string.removed_explain; "not_owner" -> R.string.err_not_owner; "bad_image", "too_large", "photo_missing" -> R.string.err_photo
    "invalid", "invalid_listing", "invalid_offer" -> if (code.endsWith(":media")) R.string.err_photo else R.string.err_invalid
    else -> R.string.err_server }

/** Raison donnée par le serveur : des codes connus, ou la phrase écrite par le modérateur. */
@Composable fun statusNote(note: String): String {
    val known = mapOf("ADVANCE_PAYMENT" to R.string.risk_advance, "OUTSIDE_LINK" to R.string.risk_link, "PIRACY" to R.string.risk_piracy, "PHONE_IN_TEXT" to R.string.risk_phone, "reported" to R.string.risk_reported, "DUPLICATE" to R.string.risk_duplicate, "ALL" to R.string.risk_all)
    val parts = note.split(',').map { it.trim() }
    return if (parts.all { it in known }) parts.map { stringResource(known.getValue(it)) }.joinToString(if (lang() == "ar") "، " else ", ") else note
}
@get:StringRes val NegotiationStatus.label get() = when (this) {
    NegotiationStatus.PENDING -> R.string.neg_pending; NegotiationStatus.COUNTERED -> R.string.neg_countered; NegotiationStatus.ACCEPTED -> R.string.neg_accepted
    NegotiationStatus.REFUSED -> R.string.neg_refused; NegotiationStatus.EXPIRED -> R.string.neg_expired; NegotiationStatus.CANCELLED -> R.string.neg_cancelled }
@get:StringRes val MatchLevel.label get() = when (this) {
    MatchLevel.EXACT -> R.string.match_exact; MatchLevel.PROBABLE -> R.string.match_probable; MatchLevel.SIMILAR -> R.string.match_similar; MatchLevel.NOT_COMPARABLE -> R.string.match_none }
@get:StringRes val Difference.label get() = when (this) {
    Difference.BRAND -> R.string.diff_brand; Difference.MODEL -> R.string.diff_model; Difference.REFERENCE -> R.string.diff_reference; Difference.CONDITION -> R.string.diff_condition
    Difference.SPECS -> R.string.diff_specs; Difference.UNIT -> R.string.diff_unit; Difference.MISSING_INFO -> R.string.diff_missing }
@get:StringRes val SortBy.label get() = when (this) {
    SortBy.RELEVANCE -> R.string.sort_relevance; SortBy.NEWEST -> R.string.sort_newest; SortBy.PRICE_ASC -> R.string.sort_price_asc; SortBy.PRICE_DESC -> R.string.sort_price_desc; SortBy.DISTANCE -> R.string.sort_distance }
@get:StringRes val InquiryKind.label get() = when (this) {
    InquiryKind.CONSULTATION -> R.string.inq_consultation; InquiryKind.TRANSPORT -> R.string.inq_transport; InquiryKind.QUOTE -> R.string.inq_quote
    InquiryKind.CALLBACK -> R.string.inq_callback; InquiryKind.ANSWER -> R.string.inq_answer; InquiryKind.MESSAGE -> R.string.inq_message }
@get:StringRes val ListingAssistant.Tip.label get() = when (this) {
    ListingAssistant.Tip.ADD_PHOTOS -> R.string.tip_photos; ListingAssistant.Tip.ADD_MORE_PHOTOS -> R.string.tip_more_photos; ListingAssistant.Tip.LONGER_TITLE -> R.string.tip_title
    ListingAssistant.Tip.LONGER_DESCRIPTION -> R.string.tip_description; ListingAssistant.Tip.ADD_BRAND_MODEL -> R.string.tip_brand; ListingAssistant.Tip.ADD_SPECS -> R.string.tip_specs
    ListingAssistant.Tip.STATE_CONDITION -> R.string.tip_condition; ListingAssistant.Tip.DESCRIBE_DEFECTS -> R.string.tip_defects; ListingAssistant.Tip.ADD_WARRANTY -> R.string.tip_warranty }
@get:StringRes val ListingIssue.label get() = when (this) {
    ListingIssue.CATEGORY_MISSING -> R.string.issue_category; ListingIssue.TITLE_TOO_SHORT -> R.string.issue_title; ListingIssue.PRICE_MISSING -> R.string.issue_price
    ListingIssue.TIERS_INVALID -> R.string.issue_tiers; ListingIssue.OLD_PRICE_INVALID -> R.string.issue_old_price; ListingIssue.QUANTITY_INVALID -> R.string.issue_quantity; ListingIssue.MIN_QUANTITY_INVALID -> R.string.issue_min_quantity
    ListingIssue.LOCATION_MISSING -> R.string.issue_location; ListingIssue.NAME_MISSING -> R.string.issue_name; ListingIssue.PHONE_INVALID -> R.string.issue_phone }

fun categoryIcon(key: String): ImageVector = when (key) {
    "agriculture" -> Icons.Rounded.Agriculture; "food" -> Icons.Rounded.ShoppingBasket; "electricity" -> Icons.Rounded.ElectricBolt; "electronics" -> Icons.Rounded.Memory
    "industry" -> Icons.Rounded.PrecisionManufacturing; "computer" -> Icons.Rounded.Computer; "phone" -> Icons.Rounded.Smartphone; "tv" -> Icons.Rounded.Tv; "software" -> Icons.Rounded.Apps
    "games" -> Icons.Rounded.SportsEsports; "appliances" -> Icons.Rounded.LocalLaundryService; "wood" -> Icons.Rounded.Carpenter; "hardware" -> Icons.Rounded.Hardware
    "transport" -> Icons.Rounded.LocalShipping; "car" -> Icons.Rounded.DirectionsCar; "home" -> Icons.Rounded.HomeWork; "textile" -> Icons.Rounded.Checkroom; "office" -> Icons.Rounded.Chair
    "energy" -> Icons.Rounded.SolarPower; "services" -> Icons.Rounded.SupportAgent; else -> Icons.Rounded.Category
}
fun kindIcon(k: ListingKind): ImageVector = when (k) {
    ListingKind.SELL -> Icons.Rounded.Sell; ListingKind.WANTED -> Icons.Rounded.PersonSearch; ListingKind.SERVICE -> Icons.Rounded.Handyman
    ListingKind.CONSULTATION -> Icons.Rounded.SupportAgent; ListingKind.TRANSPORT_OFFER -> Icons.Rounded.LocalShipping; ListingKind.TRANSPORT_REQUEST -> Icons.Rounded.Inventory2
}

@Composable fun priceLabel(l: Listing): String = when {
    l.priceMode == PriceMode.FREE -> stringResource(R.string.price_free)
    l.hasPrice -> money(l.priceMillimes!!)
    else -> stringResource(R.string.price_quote)
}
