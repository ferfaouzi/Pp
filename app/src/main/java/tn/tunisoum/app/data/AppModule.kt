package tn.tunisoum.app.data

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import tn.tunisoum.app.BuildConfig
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    val json = Json { ignoreUnknownKeys = true }
    fun retrofit(baseUrl: String): Retrofit = Retrofit.Builder().baseUrl(baseUrl)
        .client(OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build())
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()

    @Provides fun clock(): Clock = Clock.systemUTC()
    @Provides @Singleton fun database(@ApplicationContext c: Context): AppDatabase = Room.databaseBuilder(c, AppDatabase::class.java, "tunisoum.db").build()
    @Provides fun listingDao(db: AppDatabase) = db.listings()
    @Provides fun tradeDao(db: AppDatabase) = db.trade()
    @Provides fun priceDao(db: AppDatabase) = db.prices()
    @Provides fun syncDao(db: AppDatabase) = db.sync()
    @Provides @Singleton fun ratesApi(): RatesApi = retrofit(RatesApi.BASE_URL).create(RatesApi::class.java)
    @Provides @Singleton fun gateway(): RemoteGateway =
        HttpGateway(BuildConfig.API_BASE_URL.takeIf { it.startsWith("https://") }?.let { retrofit(it.trimEnd('/') + "/").create(ListingApi::class.java) })
}
