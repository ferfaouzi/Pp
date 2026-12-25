package tn.tunisoum.app.data

import android.content.Context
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
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    val json = Json { ignoreUnknownKeys = true }
    fun retrofit(baseUrl: String, client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()): Retrofit = Retrofit.Builder().baseUrl(baseUrl).client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()

    @Provides fun clock(): Clock = Clock.systemUTC()
    @Provides @Singleton fun database(@ApplicationContext c: Context): AppDatabase = AppDatabase.build(c)
    @Provides fun listingDao(db: AppDatabase) = db.listings()
    @Provides fun tradeDao(db: AppDatabase) = db.trade()
    @Provides fun priceDao(db: AppDatabase) = db.prices()
    @Provides fun syncDao(db: AppDatabase) = db.sync()
    @Provides fun chatDao(db: AppDatabase) = db.chat()
    @Provides fun secretBox(): SecretBox = KeystoreBox()
    @Provides @Singleton fun ratesApi(): RatesApi = retrofit(RatesApi.BASE_URL).create(RatesApi::class.java)
}
