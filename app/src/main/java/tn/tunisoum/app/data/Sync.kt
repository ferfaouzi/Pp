package tn.tunisoum.app.data

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.PUT
import retrofit2.http.Path
import tn.tunisoum.domain.*
import java.io.IOException

@Serializable
data class ListingPayload(
    val id: String, val kind: ListingKind, val title: String, val description: String, val categoryId: String, val subcategoryId: String,
    val brand: String, val model: String, val reference: String, val condition: Condition?, val priceMode: PriceMode, val saleMode: SaleMode,
    val priceMillimes: Long?, val oldPriceMillimes: Long?, val unit: PriceUnit, val tiers: List<PriceTier>, val quantity: Int?, val governorate: String,
    val city: String, val delivery: Boolean, val warranty: String, val defects: String, val attributes: Map<String, String>, val version: Long,
)

interface ListingApi {
    @PUT("api/v1/listings/{id}") suspend fun put(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: ListingPayload): Response<ResponseBody>
}

interface RemoteGateway { suspend fun push(listing: Listing, version: Long): SyncOutcome }

/** Phase 1 : aucun serveur n'est configuré. Rien n'est donc jamais annoncé comme publié. */
class HttpGateway(private val api: ListingApi?) : RemoteGateway {
    override suspend fun push(listing: Listing, version: Long): SyncOutcome {
        if (api == null) return SyncOutcome.SERVER_NOT_CONFIGURED
        val body = listing.run { ListingPayload(id, kind, title, description, categoryId, subcategoryId, brand, model, reference, condition, priceMode, saleMode,
            priceMillimes, oldPriceMillimes, unit, tiers, quantity, governorate, city, delivery, warranty, defects, attributes, version) }
        return try { SyncPolicy.fromHttp(api.put(listing.id, SyncPolicy.idempotencyKey(listing.id, version), body).code()) } catch (e: IOException) { SyncOutcome.RETRY }
    }
}

@HiltWorker
class SyncWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters,
    private val sync: SyncDao, private val listings: ListingDao, private val gateway: RemoteGateway) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        var retry = false
        for (op in sync.pending()) {
            if (op.attempts >= SyncPolicy.MAX_ATTEMPTS) continue
            val listing = listings.get(op.listingId)?.listing
            if (listing == null) { sync.delete(op.key); continue }
            when (val outcome = gateway.push(listing, op.version)) {
                SyncOutcome.CONFIRMED -> {
                    sync.delete(op.key)
                    // Une modification faite pendant l'envoi garde sa propre opération : ne pas la marquer synchronisée.
                    if (listings.get(op.listingId)?.listing?.updatedAt == op.version) listings.setStatus(op.listingId, SyncPolicy.statusAfter(outcome))
                }
                SyncOutcome.SERVER_NOT_CONFIGURED -> return Result.success()
                SyncOutcome.RETRY -> { sync.upsert(op.copy(attempts = op.attempts + 1, lastError = outcome.name)); retry = true }
                SyncOutcome.REJECTED -> sync.upsert(op.copy(attempts = SyncPolicy.MAX_ATTEMPTS, lastError = outcome.name))
            }
        }
        return if (retry) Result.retry() else Result.success()
    }
}
