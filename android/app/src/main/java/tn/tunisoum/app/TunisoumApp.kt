package tn.tunisoum.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import okio.Path.Companion.toOkioPath
import tn.tunisoum.app.data.Backend
import javax.inject.Inject

@HiltAndroidApp
class TunisoumApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var backend: Backend
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { backend.images })) }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("photos").toOkioPath()).maxSizeBytes(120L * 1024 * 1024).build() }.crossfade(true).build()
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
