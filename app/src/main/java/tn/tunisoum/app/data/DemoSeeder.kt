package tn.tunisoum.app.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tn.tunisoum.domain.*
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Annonces d'exemple : marques fictives, images de synthèse, aucun numéro de téléphone. */
@Serializable
data class DemoListing(
    val id: String, val kind: ListingKind = ListingKind.SELL, val title: LocalizedText, val description: LocalizedText, val category: String, val sub: String,
    val brand: String = "", val model: String = "", val reference: String = "", val condition: Condition? = null, val priceMode: PriceMode = PriceMode.FIXED,
    val saleMode: SaleMode = SaleMode.RETAIL, val price: Long? = null, val oldPrice: Long? = null, val unit: PriceUnit = PriceUnit.PIECE, val tiers: List<PriceTier> = emptyList(),
    val quantity: Int? = 1, val governorate: String, val city: String = "", val delivery: Boolean = false, val warranty: String = "", val defects: String = "",
    val attributes: Map<String, String> = emptyMap(), val images: List<String> = emptyList(), val seller: String, val ageHours: Long,
    /** Traductions des valeurs courtes (couleur, garantie, défauts…), écrites en français ci-dessus. */
    val words: Map<String, Map<String, String>> = emptyMap(),
) {
    fun word(value: String, lang: String) = words[value]?.get(lang) ?: value
}

class DemoSeeder @Inject constructor(@ApplicationContext private val context: Context, private val listings: ListingDao, private val prices: PriceDao, private val clock: Clock) {
    private fun asset(path: String) = context.assets.open(path).bufferedReader().use { it.readText() }

    suspend fun seed(lang: String) {
        val now = clock.millis()
        listings.deleteDemo(); prices.deleteExternal(demo = true)
        Json.decodeFromString<List<DemoListing>>(asset("demo/listings.json")).forEach { d ->
            val at = now - TimeUnit.HOURS.toMillis(d.ageHours)
            listings.upsert(ListingRow(Listing(
                id = "demo-${d.id}", kind = d.kind, title = d.title[lang], description = d.description[lang], categoryId = d.category, subcategoryId = d.sub, brand = d.brand,
                model = d.model, reference = d.reference, condition = d.condition, priceMode = d.priceMode, saleMode = d.saleMode, priceMillimes = d.price, oldPriceMillimes = d.oldPrice,
                unit = d.unit, tiers = d.tiers, quantity = d.quantity, governorate = d.governorate, city = d.city, delivery = d.delivery, warranty = d.word(d.warranty, lang), defects = d.word(d.defects, lang),
                attributes = d.attributes.mapValues { d.word(it.value, lang) }, media = d.images.map { MediaItem(it, "file:///android_asset/demo/$it.webp", "file:///android_asset/demo/$it.webp", "file:///android_asset/demo/thumb/$it.webp") },
                sellerId = "demo-${d.seller}", sellerName = d.seller, status = ListingStatus.SYNCED, isDemo = true, createdAt = at, updatedAt = at)))
        }
        prices.upsertExternal(PriceCsv.parse(asset("demo/external_prices.csv"), isDemo = true).offers.map(::ExternalOfferRow))
    }
    companion object { const val VERSION = 1 }
}
