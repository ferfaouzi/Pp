package tn.tunisoum.app.data

import android.content.Context
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tn.tunisoum.domain.MediaItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

data class PhotoEdit(val rotation: Int = 0, val brightness: Float = 0f, val contrast: Float = 1f, val crop: RectF = RectF(0f, 0f, 1f, 1f)) {
    fun matrix() = ColorMatrix(floatArrayOf(
        contrast, 0f, 0f, 0f, offset, 0f, contrast, 0f, 0f, offset, 0f, 0f, contrast, 0f, offset, 0f, 0f, 0f, 1f, 0f))
    private val offset get() = brightness * 255f + (1f - contrast) * 127.5f
}

sealed interface ImportResult {
    data class Added(val item: MediaItem, val blurry: Boolean) : ImportResult
    data object Duplicate : ImportResult
    data object Unreadable : ImportResult
    data object TooLarge : ImportResult
}

/**
 * Photos redimensionnées en trois tailles. Le ré-encodage applique la rotation EXIF puis supprime
 * toutes les métadonnées, dont la position GPS.
 */
@Singleton
class MediaRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val dir get() = File(context.filesDir, "media").apply { mkdirs() }

    fun newCameraFile(): Pair<File, Uri> {
        val f = File(File(context.cacheDir, "camera").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        return f to FileProvider.getUriForFile(context, "${context.packageName}.files", f)
    }

    suspend fun importPhoto(uri: Uri, existing: List<MediaItem>): ImportResult = withContext(Dispatchers.IO) {
        val bmp = try { decode(uri, HD) } catch (e: IOException) { null } catch (e: SecurityException) { null } catch (e: IllegalArgumentException) { null } catch (e: OutOfMemoryError) { null }
            ?: return@withContext ImportResult.Unreadable
        val hash = ImageAnalysis.averageHash(bmp)
        if (existing.any { !it.video && java.lang.Long.bitCount(it.hash xor hash) <= 2 }) { bmp.recycle(); return@withContext ImportResult.Duplicate }
        val blurry = ImageAnalysis.isProbablyBlurry(bmp)
        ImportResult.Added(store(bmp, hash), blurry)
    }

    /** Crée une nouvelle image ; l'appelant supprime l'ancienne quand plus rien ne l'utilise. */
    suspend fun edit(item: MediaItem, edit: PhotoEdit): MediaItem = withContext(Dispatchers.IO) {
        val src = BitmapFactory.decodeFile(File(item.hd).path) ?: return@withContext item
        store(applyEdit(src, edit), item.hash)
    }

    suspend fun importVideo(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString(); val file = File(dir, "$id.mp4")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext ImportResult.Unreadable
            input.use { i -> file.outputStream().use { o ->
                val buf = ByteArray(1 shl 16); var total = 0L
                while (true) { val n = i.read(buf); if (n < 0) break; total += n
                    if (total > MAX_VIDEO_BYTES) { file.delete(); return@withContext ImportResult.TooLarge }
                    o.write(buf, 0, n) }
            } }
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(file.path)
                val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                val frame = r.getFrameAtTime(0) ?: run { file.delete(); return@withContext ImportResult.Unreadable }
                val thumb = File(dir, "$id-poster.jpg"); save(scaled(frame, MEDIUM), thumb, 82)
                ImportResult.Added(MediaItem(id, file.path, thumb.path, thumb.path, video = true, durationMs = duration), false)
            } finally { r.release() }
        } catch (e: IOException) { file.delete(); ImportResult.Unreadable } catch (e: RuntimeException) { file.delete(); ImportResult.Unreadable }
    }

    /** L'original de l'appareil photo peut contenir la position GPS : il ne survit pas à l'import. */
    fun discardCamera(uri: Uri) { if (uri.authority == "${context.packageName}.files") uri.lastPathSegment?.let { File(File(context.cacheDir, "camera"), it).delete() } }

    /** Efface les fichiers que plus aucune annonce, modification ou message n'utilise. Les fichiers récents peuvent être en cours d'ajout. */
    suspend fun cleanup(used: Set<String>, now: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        dir.listFiles().orEmpty().filter { it.path !in used && now - it.lastModified() > DAY_MS }.forEach { it.delete() }
        File(context.cacheDir, "camera").listFiles().orEmpty().filter { now - it.lastModified() > DAY_MS }.forEach { it.delete() }
    }
    fun missing(item: MediaItem) = item.hd.startsWith(dir.path) && !File(item.hd).exists()

    fun delete(item: MediaItem) = listOf(item.hd, item.medium, item.thumb).filter { it.startsWith(dir.path) }.forEach { File(it).delete() }

    fun shareUri(item: MediaItem): Uri? = item.medium.takeIf { it.startsWith(dir.path) }?.let { FileProvider.getUriForFile(context, "${context.packageName}.files", File(it)) }

    private fun store(bmp: Bitmap, hash: Long): MediaItem {
        val id = UUID.randomUUID().toString()
        fun write(size: Int, tag: String, q: Int) = File(dir, "$id-$tag.jpg").also { save(scaled(bmp, size), it, q) }.path
        return MediaItem(id, write(HD, "hd", 90), write(MEDIUM, "m", 84), write(THUMB, "t", 80), hash)
    }

    /** Copie WebP pour l'envoi : la qualité baisse par paliers, puis la taille, jusqu'à tenir sous la limite. L'original du téléphone ne change pas. */
    suspend fun forUpload(file: File, side: Int, quality: Int, maxBytes: Int): ByteArray? = withContext(Dispatchers.Default) {
        var bmp = BitmapFactory.decodeFile(file.path)?.let { scaled(it, side) } ?: return@withContext null
        while (true) {
            for (q in listOf(quality, 65, 50, 40).filter { it <= quality }.distinct()) webp(bmp, q).let { if (it.size <= maxBytes) return@withContext it }
            if (max(bmp.width, bmp.height) < 400) return@withContext null
            bmp = scaled(bmp, max(bmp.width, bmp.height) * 3 / 4)
        }
        @Suppress("UNREACHABLE_CODE") null
    }
    @Suppress("DEPRECATION") // WEBP_LOSSY n'existe que depuis Android 11.
    private fun webp(b: Bitmap, quality: Int): ByteArray = ByteArrayOutputStream().also { b.compress(if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP, quality, it) }.toByteArray()

    private fun save(b: Bitmap, f: File, quality: Int) = f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }

    private fun decode(uri: Uri, maxSide: Int): Bitmap? {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream renvoie toujours null avec inJustDecodeBounds : seules les dimensions comptent.
        (cr.openInputStream(uri) ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB) }
        val raw = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val exif = cr.openInputStream(uri)?.use { ExifInterface(it) }
        val m = Matrix()
        if (exif != null) { if (exif.isFlipped) m.postScale(-1f, 1f); m.postRotate(exif.rotationDegrees.toFloat()) }
        val upright = if (m.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        return onWhite(scaled(upright, maxSide))
    }

    /** Le JPEG n'a pas de transparence : un PNG détouré doit garder un fond blanc, pas noir. */
    private fun onWhite(b: Bitmap): Bitmap = if (!b.hasAlpha()) b else
        Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) } }

    companion object {
        const val MAX_PHOTOS = 15; private const val DAY_MS = 24L * 3600 * 1000
        const val MAX_VIDEO_BYTES = 40L * 1024 * 1024
        const val HD = 2048; const val MEDIUM = 1200; const val THUMB = 400

        fun scaled(b: Bitmap, maxSide: Int): Bitmap {
            val s = maxSide.toFloat() / max(b.width, b.height)
            return if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true)
        }

        /** Rotation, puis recadrage (coordonnées 0..1 de l'image tournée), puis lumière. Les proportions ne changent jamais. */
        fun applyEdit(src: Bitmap, e: PhotoEdit): Bitmap {
            val r = if (e.rotation % 360 == 0) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(e.rotation.toFloat()) }, true)
            val x = (e.crop.left * r.width).roundToInt().coerceIn(0, r.width - 1); val y = (e.crop.top * r.height).roundToInt().coerceIn(0, r.height - 1)
            val w = (e.crop.width() * r.width).roundToInt().coerceIn(1, r.width - x); val h = (e.crop.height() * r.height).roundToInt().coerceIn(1, r.height - y)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(r, -x.toFloat(), -y.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(e.matrix()) })
            return out
        }
    }
}

object ImageAnalysis {
    private fun gray(b: Bitmap, w: Int, h: Int): IntArray {
        val s = Bitmap.createScaledBitmap(b, w, h, true); val px = IntArray(w * h); s.getPixels(px, 0, w, 0, 0, w, h)
        return IntArray(px.size) { i -> val c = px[i]; (299 * (c shr 16 and 255) + 587 * (c shr 8 and 255) + 114 * (c and 255)) / 1000 }
    }

    fun averageHash(b: Bitmap): Long {
        val g = gray(b, 9, 8); var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) { h = h shl 1; if (g[y * 9 + x] > g[y * 9 + x + 1]) h = h or 1L }
        return h
    }

    /** Variance du laplacien sur une miniature. Seuil volontairement bas : c'est un conseil, jamais un blocage. */
    fun isProbablyBlurry(b: Bitmap): Boolean {
        val w = 320; val h = (b.height * 320f / b.width).roundToInt().coerceIn(80, 960); val g = gray(b, w, h)
        var sum = 0.0; var sq = 0.0; var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val v = (4 * g[y * w + x] - g[y * w + x - 1] - g[y * w + x + 1] - g[(y - 1) * w + x] - g[(y + 1) * w + x]).toDouble()
            sum += v; sq += v * v; n++
        }
        val mean = sum / n
        return sq / n - mean * mean < 12.0
    }
}
