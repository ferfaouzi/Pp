package tn.tunisoum.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import tn.tunisoum.domain.*
import java.math.BigDecimal

@Entity(tableName = "listings", primaryKeys = ["id"], indices = [Index("status"), Index("categoryId"), Index("createdAt")])
data class ListingRow(@Embedded val listing: Listing)

@Entity(tableName = "favorites")
data class FavoriteRow(@PrimaryKey val listingId: String, val addedAt: Long, val priceWhenAdded: Long?)

@Entity(tableName = "negotiations", primaryKeys = ["id"], indices = [Index("listingId")])
data class NegotiationRow(@Embedded val negotiation: Negotiation)

enum class InquiryKind { CONSULTATION, TRANSPORT, QUOTE, CALLBACK, ANSWER, MESSAGE }

/** Demande préparée dans l'application puis confiée à WhatsApp, SMS… L'envoi réel n'est pas vérifiable ici. */
@Entity(tableName = "inquiries")
data class InquiryRow(@PrimaryKey val id: String, val listingId: String, val listingTitle: String, val kind: InquiryKind, val message: String, val createdAt: Long)

@Entity(tableName = "external_price_records", primaryKeys = ["id"])
data class ExternalOfferRow(@Embedded val offer: Offer)

@Entity(tableName = "exchange_rates")
data class RateRow(@PrimaryKey val code: String, val perBase: BigDecimal, val base: String, val publishedAt: Long, val source: String)

@Entity(tableName = "sync_operations")
data class SyncOpRow(@PrimaryKey val key: String, val listingId: String, val version: Long, val attempts: Int = 0, val lastError: String? = null, val createdAt: Long)

class Converters {
    private val json = Json { ignoreUnknownKeys = true }
    @TypeConverter fun media(v: List<MediaItem>): String = json.encodeToString(v)
    @TypeConverter fun toMedia(v: String): List<MediaItem> = json.decodeFromString(v)
    @TypeConverter fun tiers(v: List<PriceTier>): String = json.encodeToString(v)
    @TypeConverter fun toTiers(v: String): List<PriceTier> = json.decodeFromString(v)
    @TypeConverter fun attrs(v: Map<String, String>): String = json.encodeToString(v)
    @TypeConverter fun toAttrs(v: String): Map<String, String> = json.decodeFromString(v)
    @TypeConverter fun offers(v: List<NegotiationOffer>): String = json.encodeToString(v)
    @TypeConverter fun toOffers(v: String): List<NegotiationOffer> = json.decodeFromString(v)
    @TypeConverter fun decimal(v: BigDecimal?): String? = v?.toPlainString()
    @TypeConverter fun toDecimal(v: String?): BigDecimal? = v?.let(::BigDecimal)
}

@Dao
interface ListingDao {
    @Query("SELECT * FROM listings ORDER BY createdAt DESC") fun observeAll(): Flow<List<ListingRow>>
    @Query("SELECT * FROM listings WHERE id = :id") fun observe(id: String): Flow<ListingRow?>
    @Query("SELECT * FROM listings WHERE id = :id") suspend fun get(id: String): ListingRow?
    @Upsert suspend fun upsert(row: ListingRow)
    @Query("DELETE FROM listings WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM listings WHERE isDemo = 1") suspend fun deleteDemo()
    @Query("UPDATE listings SET views = views + 1 WHERE id = :id") suspend fun addView(id: String)
    @Query("UPDATE listings SET status = :status WHERE id = :id") suspend fun setStatus(id: String, status: ListingStatus)

    @Query("SELECT * FROM favorites") fun observeFavorites(): Flow<List<FavoriteRow>>
    @Query("SELECT * FROM favorites WHERE listingId = :id") suspend fun favorite(id: String): FavoriteRow?
    @Upsert suspend fun addFavorite(row: FavoriteRow)
    @Query("DELETE FROM favorites WHERE listingId = :id") suspend fun removeFavorite(id: String)
}

@Dao
interface TradeDao {
    @Query("SELECT * FROM negotiations ORDER BY updatedAt DESC") fun observeNegotiations(): Flow<List<NegotiationRow>>
    @Query("SELECT * FROM negotiations WHERE id = :id") fun observeNegotiation(id: String): Flow<NegotiationRow?>
    @Upsert suspend fun upsert(row: NegotiationRow)
    @Query("DELETE FROM negotiations WHERE id = :id") suspend fun deleteNegotiation(id: String)
    @Query("SELECT * FROM inquiries ORDER BY createdAt DESC") fun observeInquiries(): Flow<List<InquiryRow>>
    @Insert suspend fun insert(row: InquiryRow)
    @Query("DELETE FROM inquiries WHERE id = :id") suspend fun deleteInquiry(id: String)
}

@Dao
interface PriceDao {
    @Query("SELECT * FROM external_price_records") fun observeExternal(): Flow<List<ExternalOfferRow>>
    @Upsert suspend fun upsertExternal(rows: List<ExternalOfferRow>)
    @Query("DELETE FROM external_price_records WHERE isDemo = :demo") suspend fun deleteExternal(demo: Boolean)
    @Query("SELECT * FROM exchange_rates") fun observeRates(): Flow<List<RateRow>>
    @Query("DELETE FROM exchange_rates") suspend fun clearRates()
    @Insert suspend fun insertRates(rows: List<RateRow>)
    @Transaction suspend fun replaceRates(rows: List<RateRow>) { clearRates(); insertRates(rows) }
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_operations ORDER BY createdAt") suspend fun pending(): List<SyncOpRow>
    @Query("SELECT COUNT(*) FROM sync_operations") fun observeCount(): Flow<Int>
    @Upsert suspend fun upsert(op: SyncOpRow)
    @Query("DELETE FROM sync_operations WHERE `key` = :key") suspend fun delete(key: String)
    @Query("DELETE FROM sync_operations WHERE listingId = :listingId") suspend fun deleteFor(listingId: String)
}

@Database(version = 1, entities = [ListingRow::class, FavoriteRow::class, NegotiationRow::class, InquiryRow::class, ExternalOfferRow::class, RateRow::class, SyncOpRow::class])
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun listings(): ListingDao
    abstract fun trade(): TradeDao
    abstract fun prices(): PriceDao
    abstract fun sync(): SyncDao
}
