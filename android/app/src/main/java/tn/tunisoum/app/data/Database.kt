package tn.tunisoum.app.data

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import tn.tunisoum.domain.*
import java.math.BigDecimal

@Entity(tableName = "listings", primaryKeys = ["id"], indices = [Index("status"), Index("categoryId"), Index("createdAt")])
data class ListingRow(@Embedded val listing: Listing,
    /** Le serveur connaît cette annonce : la supprimer ou la mettre en pause doit lui être dit. */
    val onServer: Boolean = false,
    /** Dernière fois que le serveur l'a montrée ; sert à vider le cache. */
    val seenAt: Long = 0,
    /** Dernière version que le serveur a confirmée : la prochaine modification dit sur quoi elle s'appuie. */
    val base: Long = 0,
    /** Versions déjà envoyées sans réponse : si le serveur en a gardé une, ce n'est pas un conflit avec un autre téléphone. */
    val sent: String = "")

/** Modification en cours d'une annonce déjà publiée. L'annonce visible ne change qu'à la confirmation. */
@Entity(tableName = "listing_edits", primaryKeys = ["id"])
data class ListingEditRow(@Embedded val listing: Listing,
    /** Version du serveur au moment où la modification a commencé. */
    val base: Long = 0)

/** Photo locale déjà reçue par le serveur : elle n'est pas renvoyée. */
@Entity(tableName = "uploads")
data class UploadRow(@PrimaryKey val localId: String, val remoteId: String)

/** LOCAL : seulement sur ce téléphone. ADD et REMOVE attendent le serveur. SYNCED : le compte l'a aussi. */
enum class FavoriteState { LOCAL, ADD, REMOVE, SYNCED }
@Entity(tableName = "favorites")
data class FavoriteRow(@PrimaryKey val listingId: String, val addedAt: Long, val priceWhenAdded: Long?, val state: FavoriteState = FavoriteState.LOCAL)

/** Annonces ouvertes récemment, sur ce téléphone seulement. */
@Entity(tableName = "viewed_listings")
data class ViewedRow(@PrimaryKey val listingId: String, val viewedAt: Long)

@Entity(tableName = "notifications")
data class NotificationRow(@PrimaryKey val id: Long, val type: EventType, val ref: String, val title: String, val at: Long, val read: Boolean)

@Entity(tableName = "negotiations", primaryKeys = ["id"], indices = [Index("listingId")])
data class NegotiationRow(@Embedded val negotiation: Negotiation,
    /** Vrai : les deux personnes négocient par le serveur. Faux : carnet personnel tenu sur ce téléphone. */
    val remote: Boolean = false, val peerId: String = "", val peerName: String = "", val orderId: String? = null)

@Entity(tableName = "orders")
data class OrderRow(@PrimaryKey val id: String, val updatedAt: Long, @ColumnInfo(name = "json") val order: Order)

@Entity(tableName = "conversations")
data class ConversationRow(@PrimaryKey val id: String, val lastAt: Long, @ColumnInfo(name = "json") val conversation: Conversation,
    /** Tous les messages jusqu'à ce numéro sont dans le téléphone. */
    val syncedTo: Long = 0)

enum class MessageState { SENT, PENDING, FAILED }
/** Un message écrit hors connexion attend ici ; son identifiant évite tout doublon s'il est envoyé deux fois. */
@Entity(tableName = "messages", indices = [Index("conversationId")])
data class MessageRow(@PrimaryKey val id: String, val conversationId: String, val seq: Long, val mine: Boolean, val body: String, val mediaId: String?, val localPhoto: String?, val at: Long, val state: MessageState, val error: String = "") {
    companion object { const val UNSENT = Long.MAX_VALUE }
}

enum class InquiryKind { CONSULTATION, TRANSPORT, QUOTE, CALLBACK, ANSWER, MESSAGE }

/** Demande préparée dans l'application puis confiée à WhatsApp, SMS… L'envoi réel n'est pas vérifiable ici. */
@Entity(tableName = "inquiries")
data class InquiryRow(@PrimaryKey val id: String, val listingId: String, val listingTitle: String, val kind: InquiryKind, val message: String, val createdAt: Long)

@Entity(tableName = "external_price_records", primaryKeys = ["id"])
data class ExternalOfferRow(@Embedded val offer: Offer)

@Entity(tableName = "exchange_rates")
data class RateRow(@PrimaryKey val code: String, val perBase: BigDecimal, val base: String, val publishedAt: Long, val source: String)

@Entity(tableName = "sync_operations")
data class SyncOpRow(@PrimaryKey val key: String, val listingId: String, val version: Long, val attempts: Int = 0, val lastError: String? = null, val createdAt: Long,
    val type: SyncOpType = SyncOpType.PUBLISH,
    /** Refusée : elle attend une correction ou un nouvel essai demandé par l'utilisateur. */
    val rejected: Boolean = false)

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
    @TypeConverter fun order(v: Order): String = json.encodeToString(v)
    @TypeConverter fun toOrder(v: String): Order = json.decodeFromString(v)
    @TypeConverter fun conversation(v: Conversation): String = json.encodeToString(v)
    @TypeConverter fun toConversation(v: String): Conversation = json.decodeFromString(v)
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
    @Query("SELECT * FROM listings") suspend fun all(): List<ListingRow>
    @Query("SELECT * FROM listings WHERE isMine = 1") suspend fun mine(): List<ListingRow>
    @Upsert suspend fun upsertAll(rows: List<ListingRow>)
    @Query("DELETE FROM listings WHERE isDemo = 1") suspend fun deleteDemo()
    @Query("UPDATE listings SET status = :status, statusNote = :note WHERE id = :id") suspend fun setStatus(id: String, status: ListingStatus, note: String = "")
    /** Annonces d'autres personnes, gardées pour la lecture hors connexion. Les favoris ne sont jamais vidés. */
    @Query("DELETE FROM listings WHERE isMine = 0 AND isDemo = 0 AND id NOT IN (SELECT listingId FROM favorites) AND id NOT IN (SELECT listingId FROM viewed_listings) AND (seenAt < :before OR id NOT IN (SELECT id FROM listings WHERE isMine = 0 AND isDemo = 0 ORDER BY seenAt DESC LIMIT :keep))")
    suspend fun trimCache(before: Long, keep: Int)
    @Query("DELETE FROM listings WHERE isMine = 0 AND isDemo = 0 AND sellerId = :seller") suspend fun deleteSeller(seller: String)
    @Query("DELETE FROM listings WHERE isMine = 1 AND onServer = 1") suspend fun deleteMineOnServer()

    @Query("SELECT * FROM listing_edits") suspend fun edits(): List<ListingEditRow>
    @Query("SELECT * FROM listing_edits WHERE id = :id") suspend fun edit(id: String): ListingEditRow?
    @Upsert suspend fun saveEdit(row: ListingEditRow)
    @Query("DELETE FROM listing_edits WHERE id = :id") suspend fun deleteEdit(id: String)

    @Query("SELECT * FROM favorites WHERE state != 'REMOVE'") fun observeFavorites(): Flow<List<FavoriteRow>>
    @Query("SELECT * FROM favorites WHERE listingId = :id") suspend fun favorite(id: String): FavoriteRow?
    @Upsert suspend fun addFavorite(row: FavoriteRow)
    @Query("DELETE FROM favorites WHERE listingId = :id") suspend fun removeFavorite(id: String)
    @Query("SELECT * FROM favorites") suspend fun allFavorites(): List<FavoriteRow>
    @Query("SELECT * FROM viewed_listings ORDER BY viewedAt DESC LIMIT 20") fun observeViewed(): Flow<List<ViewedRow>>
    @Upsert suspend fun viewed(row: ViewedRow)
    @Query("DELETE FROM viewed_listings WHERE listingId NOT IN (SELECT listingId FROM viewed_listings ORDER BY viewedAt DESC LIMIT 100)") suspend fun trimViewed()
    @Query("DELETE FROM viewed_listings") suspend fun clearViewed()

    @Query("SELECT * FROM notifications ORDER BY id DESC LIMIT 200") fun observeNotifications(): Flow<List<NotificationRow>>
    @Upsert suspend fun saveNotifications(rows: List<NotificationRow>)
    @Query("UPDATE notifications SET read = 1 WHERE id <= :upto") suspend fun readNotifications(upto: Long)
    @Query("DELETE FROM notifications") suspend fun clearNotifications()
}

@Dao
interface TradeDao {
    @Query("SELECT * FROM negotiations ORDER BY updatedAt DESC") fun observeNegotiations(): Flow<List<NegotiationRow>>
    @Query("SELECT * FROM negotiations WHERE id = :id") fun observeNegotiation(id: String): Flow<NegotiationRow?>
    @Query("SELECT * FROM negotiations WHERE id = :id") suspend fun negotiation(id: String): NegotiationRow?
    @Upsert suspend fun upsert(row: NegotiationRow)
    @Upsert suspend fun upsertNegotiations(rows: List<NegotiationRow>)
    @Query("DELETE FROM negotiations WHERE remote = 1") suspend fun clearRemoteNegotiations()
    @Transaction suspend fun replaceRemote(rows: List<NegotiationRow>) { clearRemoteNegotiations(); upsertNegotiations(rows) }

    @Query("SELECT * FROM orders ORDER BY updatedAt DESC") fun observeOrders(): Flow<List<OrderRow>>
    @Query("SELECT * FROM orders WHERE id = :id") fun observeOrder(id: String): Flow<OrderRow?>
    @Upsert suspend fun upsertOrders(rows: List<OrderRow>)
    @Query("DELETE FROM orders") suspend fun clearOrders()
    @Transaction suspend fun replaceOrders(rows: List<OrderRow>) { clearOrders(); upsertOrders(rows) }
    @Query("DELETE FROM negotiations WHERE id = :id") suspend fun deleteNegotiation(id: String)
    @Query("SELECT * FROM inquiries ORDER BY createdAt DESC") fun observeInquiries(): Flow<List<InquiryRow>>
    @Insert suspend fun insert(row: InquiryRow)
    @Query("DELETE FROM inquiries WHERE id = :id") suspend fun deleteInquiry(id: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations ORDER BY lastAt DESC") fun observeAll(): Flow<List<ConversationRow>>
    @Query("SELECT * FROM conversations WHERE id = :id") fun observe(id: String): Flow<ConversationRow?>
    @Query("SELECT * FROM conversations WHERE id = :id") suspend fun get(id: String): ConversationRow?
    @Query("SELECT id FROM conversations") suspend fun ids(): List<String>
    @Upsert suspend fun upsert(row: ConversationRow)
    @Query("UPDATE conversations SET syncedTo = :seq WHERE id = :id AND syncedTo < :seq") suspend fun setSynced(id: String, seq: Long)
    @Transaction suspend fun merge(list: List<Conversation>) = list.forEach { upsert(ConversationRow(it.id, it.lastAt, it, get(it.id)?.syncedTo ?: 0)) }
    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY seq, at") fun observeMessages(id: String): Flow<List<MessageRow>>
    @Query("SELECT * FROM messages WHERE state = 'PENDING' ORDER BY at") suspend fun pending(): List<MessageRow>
    @Query("SELECT COUNT(*) FROM messages WHERE state = 'PENDING'") fun observePending(): Flow<Int>
    @Query("SELECT * FROM messages WHERE id = :id") suspend fun message(id: String): MessageRow?
    @Query("SELECT localPhoto FROM messages WHERE localPhoto IS NOT NULL") suspend fun localPhotos(): List<String>
    @Upsert suspend fun upsertMessages(rows: List<MessageRow>)
    @Query("DELETE FROM messages WHERE id = :id") suspend fun deleteMessage(id: String)
    @Query("DELETE FROM messages") suspend fun clearMessages()
    @Query("DELETE FROM conversations") suspend fun clearConversations()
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
    @Query("SELECT * FROM sync_operations") fun observe(): Flow<List<SyncOpRow>>
    @Query("SELECT * FROM sync_operations WHERE listingId = :listingId") suspend fun of(listingId: String): List<SyncOpRow>
    @Query("UPDATE sync_operations SET rejected = 0, lastError = NULL, attempts = 0 WHERE listingId = :listingId") suspend fun retry(listingId: String)
    @Query("SELECT * FROM uploads") suspend fun uploads(): List<UploadRow>
    @Query("SELECT remoteId FROM uploads WHERE localId = :id") suspend fun uploaded(id: String): String?
    @Upsert suspend fun saveUpload(row: UploadRow)
    @Query("DELETE FROM uploads WHERE localId IN (:ids)") suspend fun forgetUploads(ids: List<String>)
    @Query("DELETE FROM uploads") suspend fun clearUploads()
    @Upsert suspend fun upsert(op: SyncOpRow)
    @Query("DELETE FROM sync_operations WHERE `key` = :key") suspend fun delete(key: String)
    @Query("DELETE FROM sync_operations WHERE listingId = :listingId") suspend fun deleteFor(listingId: String)
}

@Database(version = 3, entities = [ViewedRow::class, NotificationRow::class, ListingRow::class, ListingEditRow::class, UploadRow::class, OrderRow::class, ConversationRow::class, MessageRow::class, FavoriteRow::class, NegotiationRow::class, InquiryRow::class, ExternalOfferRow::class, RateRow::class, SyncOpRow::class])
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun listings(): ListingDao
    abstract fun trade(): TradeDao
    abstract fun prices(): PriceDao
    abstract fun sync(): SyncDao
    abstract fun chat(): ChatDao

    companion object {
        private val LISTING_V2 = listOf("sellerVerified INTEGER NOT NULL DEFAULT 0", "promoted INTEGER NOT NULL DEFAULT 0", "statusNote TEXT NOT NULL DEFAULT ''")
        /** 1.0.0 vers 1.1.0 : tout ce que l'utilisateur a saisi est conservé. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                (LISTING_V2 + listOf("onServer INTEGER NOT NULL DEFAULT 0", "seenAt INTEGER NOT NULL DEFAULT 0")).forEach { db.execSQL("ALTER TABLE listings ADD COLUMN $it") }
                listOf("remote INTEGER NOT NULL DEFAULT 0", "peerId TEXT NOT NULL DEFAULT ''", "peerName TEXT NOT NULL DEFAULT ''", "orderId TEXT").forEach { db.execSQL("ALTER TABLE negotiations ADD COLUMN $it") }
                listOf("type TEXT NOT NULL DEFAULT 'PUBLISH'", "rejected INTEGER NOT NULL DEFAULT 0").forEach { db.execSQL("ALTER TABLE sync_operations ADD COLUMN $it") }
                CREATE_V2.forEach(db::execSQL)
            }
        }
        /** 1.1.0 vers 1.2.0. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val listing = listOf("delegation TEXT NOT NULL DEFAULT ''", "minQuantity INTEGER NOT NULL DEFAULT 1", "expiresAt INTEGER NOT NULL DEFAULT 0", "showPhone INTEGER NOT NULL DEFAULT 0", "base INTEGER NOT NULL DEFAULT 0")
                listing.forEach { db.execSQL("ALTER TABLE listings ADD COLUMN $it"); db.execSQL("ALTER TABLE listing_edits ADD COLUMN $it") }
                db.execSQL("ALTER TABLE listings ADD COLUMN sent TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE favorites ADD COLUMN state TEXT NOT NULL DEFAULT 'LOCAL'")
                // Aucun serveur public n'existait en 1.1.0 : ces annonces n'ont été vues par personne, elles repartent comme neuves.
                db.execSQL("UPDATE listings SET onServer = 0 WHERE isMine = 1"); db.execSQL("DELETE FROM uploads"); db.execSQL("DELETE FROM listings WHERE isMine = 0 AND isDemo = 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `viewed_listings` (`listingId` TEXT NOT NULL, `viewedAt` INTEGER NOT NULL, PRIMARY KEY(`listingId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `notifications` (`id` INTEGER NOT NULL, `type` TEXT NOT NULL, `ref` TEXT NOT NULL, `title` TEXT NOT NULL, `at` INTEGER NOT NULL, `read` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            }
        }
        // Copié de schemas/2.json ; un test ouvre une base 1.0.0 et vérifie que Room accepte le résultat.
        private val CREATE_V2 = listOf<String>(
            "CREATE TABLE IF NOT EXISTS `listing_edits` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `subcategoryId` TEXT NOT NULL, `brand` TEXT NOT NULL, `model` TEXT NOT NULL, `reference` TEXT NOT NULL, `condition` TEXT, `priceMode` TEXT NOT NULL, `saleMode` TEXT NOT NULL, `priceMillimes` INTEGER, `oldPriceMillimes` INTEGER, `unit` TEXT NOT NULL, `tiers` TEXT NOT NULL, `quantity` INTEGER, `governorate` TEXT NOT NULL, `city` TEXT NOT NULL, `delivery` INTEGER NOT NULL, `warranty` TEXT NOT NULL, `defects` TEXT NOT NULL, `attributes` TEXT NOT NULL, `media` TEXT NOT NULL, `sellerId` TEXT NOT NULL, `sellerName` TEXT NOT NULL, `phone` TEXT NOT NULL, `whatsapp` TEXT NOT NULL, `status` TEXT NOT NULL, `isDemo` INTEGER NOT NULL, `isMine` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `views` INTEGER NOT NULL, `wizardStep` INTEGER NOT NULL, `sellerVerified` INTEGER NOT NULL, `promoted` INTEGER NOT NULL, `statusNote` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `uploads` (`localId` TEXT NOT NULL, `remoteId` TEXT NOT NULL, PRIMARY KEY(`localId`))",
            "CREATE TABLE IF NOT EXISTS `orders` (`id` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `conversations` (`id` TEXT NOT NULL, `lastAt` INTEGER NOT NULL, `json` TEXT NOT NULL, `syncedTo` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `messages` (`id` TEXT NOT NULL, `conversationId` TEXT NOT NULL, `seq` INTEGER NOT NULL, `mine` INTEGER NOT NULL, `body` TEXT NOT NULL, `mediaId` TEXT, `localPhoto` TEXT, `at` INTEGER NOT NULL, `state` TEXT NOT NULL, `error` TEXT NOT NULL, PRIMARY KEY(`id`))",
            "CREATE INDEX IF NOT EXISTS `index_messages_conversationId` ON `messages` (`conversationId`)",
        )
        fun build(c: android.content.Context, name: String = "tunisoum.db") = Room.databaseBuilder(c, AppDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
    }
}
