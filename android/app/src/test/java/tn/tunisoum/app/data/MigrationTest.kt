package tn.tunisoum.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tn.tunisoum.domain.*

/** Une base créée exactement comme par la version 1.0.0 doit s'ouvrir dans la nouvelle version sans rien perdre. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Crée une base vide telle que la version donnée l'écrivait, d'après le schéma archivé. */
    private fun create(name: String, version: Int): SQLiteDatabase {
        val schema = Json.parseToJsonElement(javaClass.getResource("/tn.tunisoum.app.data.AppDatabase/$version.json")!!.readText()).jsonObject["database"]!!.jsonObject
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile!!.mkdirs() }, null)
        schema["entities"]!!.jsonArray.map { it.jsonObject }.forEach { e -> val t = e["tableName"]!!.jsonPrimitive.content
            (listOf(e["createSql"]!!) + e["indices"]?.jsonArray.orEmpty().map { it.jsonObject["createSql"]!! }).forEach { db.execSQL(it.jsonPrimitive.content.replace("\${TABLE_NAME}", t)) } }
        schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
        return db
    }

    @Test fun version2DataSurvives() = runBlocking {
        val name = "migration2.db"; context.deleteDatabase(name); val old = create(name, 2)
        old.execSQL("INSERT INTO listings (id,kind,title,description,categoryId,subcategoryId,brand,model,reference,condition,priceMode,saleMode,priceMillimes,oldPriceMillimes,unit,tiers,quantity,governorate,city,delivery,warranty,defects,attributes,media,sellerId,sellerName,phone,whatsapp,status,isDemo,isMine,createdAt,updatedAt,views,wizardStep,sellerVerified,promoted,statusNote,onServer,seenAt) " +
            "VALUES ('a','SELL','Annonce 1.1.0','Texte','electricity','motors','','','','GOOD','FIXED','RETAIL',500000,NULL,'PIECE','[]',3,'sfax','',1,'','','{}','[]','s','Atelier','+21620123456','','DRAFT',0,1,5,7,0,0,0,0,'',0,0)")
        old.execSQL("INSERT INTO favorites VALUES ('a', 9, 500000)"); old.version = 2; old.close()
        val db = AppDatabase.build(context, name)
        db.listings().get("a")!!.let { assertEquals("Annonce 1.1.0", it.listing.title); assertEquals(1, it.listing.minQuantity); assertFalse("le numéro reste privé après la mise à jour", it.listing.showPhone); assertEquals(0L, it.base) }
        assertEquals(FavoriteState.LOCAL, db.listings().allFavorites().single().state); db.close()
    }

    @Test fun version1DataSurvives() = runBlocking {
        val name = "migration.db"; context.deleteDatabase(name)
        val old = create(name, 1)
        old.execSQL("INSERT INTO listings (id,kind,title,description,categoryId,subcategoryId,brand,model,reference,condition,priceMode,saleMode,priceMillimes,oldPriceMillimes,unit,tiers,quantity,governorate,city,delivery,warranty,defects,attributes,media,sellerId,sellerName,phone,whatsapp,status,isDemo,isMine,createdAt,updatedAt,views,wizardStep) " +
            "VALUES ('a','SELL','Moteur gardé','Texte','electricity','motors','B','M','R','GOOD','FIXED','BOTH',500000,NULL,'PIECE','[{\"minQty\":10,\"unitMillimes\":450000}]',3,'sfax','',1,'','','{\"power\":\"2,2 kW\"}','[{\"id\":\"p\",\"hd\":\"/x-hd.jpg\"}]','s','Atelier','+21620123456','','QUEUED',0,1,5,7,2,0)")
        old.execSQL("INSERT INTO favorites VALUES ('a', 9, 500000)"); old.execSQL("INSERT INTO sync_operations (`key`,listingId,version,attempts,lastError,createdAt) VALUES ('a:7','a',7,8,'RETRY',7)")
        old.execSQL("INSERT INTO negotiations (id,listingId,listingTitle,initialUnitMillimes,offers,status,expiresAt,updatedAt,iAm) VALUES ('n','a','Moteur gardé',500000,'[{\"by\":\"BUYER\",\"quantity\":2,\"unitMillimes\":400000,\"conditions\":\"\",\"at\":7}]','PENDING',99,7,'SELLER')")
        old.version = 1; old.close()

        val db = AppDatabase.build(context, name)
        db.listings().get("a")!!.let { assertEquals("Moteur gardé", it.listing.title); assertEquals(listOf(PriceTier(10, 450_000)), it.listing.tiers); assertEquals("/x-hd.jpg", it.listing.media.single().hd); assertEquals(ListingStatus.QUEUED, it.listing.status); assertFalse(it.onServer); assertEquals("", it.listing.statusNote) }
        assertEquals(1, db.listings().observeFavorites().first().size)
        db.sync().pending().single().let { assertEquals(SyncOpType.PUBLISH, it.type); assertFalse("les envois bloqués de la 1.0.0 repartent", it.rejected) }
        db.trade().negotiation("n")!!.let { assertFalse(it.remote); assertEquals(400_000L, it.negotiation.last.unitMillimes) }
        assertTrue(db.chat().pending().isEmpty()); db.close()
    }
}
