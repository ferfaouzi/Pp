package tn.tunisoum.app.ui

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
import tn.tunisoum.domain.*

val LocalCatalog = staticCompositionLocalOf<Catalog> { error("Catalog missing") }

/** Conversion secondaire facultative ; renvoie null si l'option est coupée ou si aucun taux réel n'est connu. */
val LocalSecondPrice = compositionLocalOf<(Long) -> String?> { { null } }

@Composable @ReadOnlyComposable
fun lang(): String = when (LocalConfiguration.current.locales[0].language) { "ar" -> "ar"; "en" -> "en"; else -> "fr" }

/** Isole un montant ou une référence latine pour qu'il garde son ordre dans une phrase arabe. */
fun ltr(s: String) = "\u2066$s\u2069"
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
    ListingStatus.DRAFT -> R.string.status_draft; ListingStatus.QUEUED -> R.string.status_queued; ListingStatus.SYNCED -> R.string.status_synced; ListingStatus.PAUSED -> R.string.status_paused }
@get:StringRes val NegotiationStatus.label get() = when (this) {
    NegotiationStatus.PENDING -> R.string.neg_pending; NegotiationStatus.COUNTERED -> R.string.neg_countered; NegotiationStatus.ACCEPTED -> R.string.neg_accepted
    NegotiationStatus.REFUSED -> R.string.neg_refused; NegotiationStatus.EXPIRED -> R.string.neg_expired; NegotiationStatus.CANCELLED -> R.string.neg_cancelled }
@get:StringRes val MatchLevel.label get() = when (this) {
    MatchLevel.EXACT -> R.string.match_exact; MatchLevel.PROBABLE -> R.string.match_probable; MatchLevel.SIMILAR -> R.string.match_similar; MatchLevel.NOT_COMPARABLE -> R.string.match_none }
@get:StringRes val Difference.label get() = when (this) {
    Difference.BRAND -> R.string.diff_brand; Difference.MODEL -> R.string.diff_model; Difference.REFERENCE -> R.string.diff_reference; Difference.CONDITION -> R.string.diff_condition
    Difference.SPECS -> R.string.diff_specs; Difference.UNIT -> R.string.diff_unit; Difference.MISSING_INFO -> R.string.diff_missing }
@get:StringRes val SortBy.label get() = when (this) {
    SortBy.RELEVANCE -> R.string.sort_relevance; SortBy.NEWEST -> R.string.sort_newest; SortBy.PRICE_ASC -> R.string.sort_price_asc; SortBy.PRICE_DESC -> R.string.sort_price_desc }
@get:StringRes val InquiryKind.label get() = when (this) {
    InquiryKind.CONSULTATION -> R.string.inq_consultation; InquiryKind.TRANSPORT -> R.string.inq_transport; InquiryKind.QUOTE -> R.string.inq_quote
    InquiryKind.CALLBACK -> R.string.inq_callback; InquiryKind.ANSWER -> R.string.inq_answer; InquiryKind.MESSAGE -> R.string.inq_message }
@get:StringRes val ListingAssistant.Tip.label get() = when (this) {
    ListingAssistant.Tip.ADD_PHOTOS -> R.string.tip_photos; ListingAssistant.Tip.ADD_MORE_PHOTOS -> R.string.tip_more_photos; ListingAssistant.Tip.LONGER_TITLE -> R.string.tip_title
    ListingAssistant.Tip.LONGER_DESCRIPTION -> R.string.tip_description; ListingAssistant.Tip.ADD_BRAND_MODEL -> R.string.tip_brand; ListingAssistant.Tip.ADD_SPECS -> R.string.tip_specs
    ListingAssistant.Tip.STATE_CONDITION -> R.string.tip_condition; ListingAssistant.Tip.DESCRIBE_DEFECTS -> R.string.tip_defects; ListingAssistant.Tip.ADD_WARRANTY -> R.string.tip_warranty }
@get:StringRes val ListingIssue.label get() = when (this) {
    ListingIssue.CATEGORY_MISSING -> R.string.issue_category; ListingIssue.TITLE_TOO_SHORT -> R.string.issue_title; ListingIssue.PRICE_MISSING -> R.string.issue_price
    ListingIssue.TIERS_INVALID -> R.string.issue_tiers; ListingIssue.OLD_PRICE_INVALID -> R.string.issue_old_price; ListingIssue.QUANTITY_INVALID -> R.string.issue_quantity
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
