package tn.tunisoum.app.data

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import tn.tunisoum.app.ui.components.ZoomState
import tn.tunisoum.app.ui.screens.dragCrop
import tn.tunisoum.app.ui.theme.ThemePreset
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class MediaAndThemeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val media = MediaRepository(context)

    /** Moitié gauche rouge, droite bleue, avec des traits fins pour être nette. */
    private fun photo(name: String, w: Int = 3000, h: Int = 2000, lines: Boolean = true): File {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint()
        p.color = Color.RED; c.drawRect(0f, 0f, w / 2f, h.toFloat(), p); p.color = Color.BLUE; c.drawRect(w / 2f, 0f, w.toFloat(), h.toFloat(), p)
        if (lines) { p.color = Color.WHITE; p.strokeWidth = 14f; for (y in 0..h step 90) c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), p) }
        return File(context.cacheDir, name).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
    }

    @Test fun importResizesRotatesAndDropsGps() = runBlocking {
        val f = photo("a.jpg"); ExifInterface(f).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); setLatLong(36.8, 10.18); saveAttributes() }
        assertNotNull(ExifInterface(f).latLong)
        val m = (media.importPhoto(Uri.fromFile(f), emptyList()) as ImportResult.Added).item
        val hd = BitmapFactory.decodeFile(m.hd); assertEquals(2048, hd.height); assertTrue(abs(hd.width - 1365) <= 1)
        assertEquals(1200, BitmapFactory.decodeFile(m.medium).height); assertEquals(400, BitmapFactory.decodeFile(m.thumb).height)
        assertTrue("après rotation, le rouge est en haut", Color.red(hd.getPixel(hd.width / 2, 40)) > 150 && Color.blue(hd.getPixel(hd.width / 2, hd.height - 40)) > 150)
        assertNull(ExifInterface(File(m.hd)).latLong)
        assertEquals(ImportResult.Duplicate, media.importPhoto(Uri.fromFile(f), listOf(m)))
        media.delete(m); assertFalse(File(m.hd).exists() || File(m.thumb).exists())
    }

    @Test fun smallPhotosAreNotEnlargedAndBrokenFilesAreRefused() = runBlocking {
        assertEquals(300, BitmapFactory.decodeFile((media.importPhoto(Uri.fromFile(photo("s.jpg", 300, 200)), emptyList()) as ImportResult.Added).item.hd).width)
        val bad = File(context.cacheDir, "bad.jpg").apply { writeText("pas une image") }
        assertEquals(ImportResult.Unreadable, media.importPhoto(Uri.fromFile(bad), emptyList()))
        assertEquals(ImportResult.Unreadable, media.importPhoto(Uri.fromFile(File(context.cacheDir, "absent.jpg")), emptyList()))
    }

    /** Flou obtenu par réductions puis agrandissements successifs, sur de vraies images de l'application. */
    private fun blurred(b: Bitmap): Bitmap { var r = b; repeat(5) { r = Bitmap.createScaledBitmap(r, r.width / 2, r.height / 2, true) }; repeat(5) { r = Bitmap.createScaledBitmap(r, r.width * 2, r.height * 2, true) }; return r }
    @Test fun blurAdvice() = listOf("tractor", "motor", "ssd").forEach { key ->
        val name = context.assets.list("demo")!!.first { it.startsWith(key) && it.endsWith(".webp") }
        val sharp = context.assets.open("demo/$name").use { BitmapFactory.decodeStream(it) }
        assertFalse("$name net", ImageAnalysis.isProbablyBlurry(sharp)); assertTrue("$name flou", ImageAnalysis.isProbablyBlurry(blurred(sharp)))
    }

    @Test fun editCropsAndRotatesWithoutStretching() {
        val b = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        MediaRepository.applyEdit(b, PhotoEdit(rotation = 90)).let { assertEquals(200 to 400, it.width to it.height); assertTrue(abs(Color.red(it.getPixel(50, 50)) - Color.red(Color.GRAY)) <= 1) }
        MediaRepository.applyEdit(b, PhotoEdit(crop = RectF(.25f, 0f, .75f, .5f))).let { assertEquals(200 to 100, it.width to it.height) }
        assertTrue(Color.red(MediaRepository.applyEdit(b, PhotoEdit(brightness = .2f)).getPixel(5, 5)) > 150)
        val c = dragCrop(RectF(0f, 0f, 1f, 1f), 0, 2f, .2f); assertEquals(.85f, c.left, .001f); assertEquals(.2f, c.top, .001f)
    }

    @Test fun zoomStaysInsideTheImage() {
        val size = IntSize(1000, 1000); val z = ZoomState().toggle(Offset(1000f, 1000f), size)
        assertEquals(2.5f, z.scale, 0f); assertEquals(-750f, z.offset.x, 1f); assertEquals(ZoomState(), z.toggle(Offset.Zero, size))
        assertEquals(ZoomState.MAX, z.transform(Offset(500f, 500f), Offset(9999f, 0f), 50f, size).scale, 0f); assertEquals(2000f, z.transform(Offset(500f, 500f), Offset(9999f, 0f), 50f, size).offset.x, 1f)
    }

    @Test fun everyThemeIsReadable() {
        fun ratio(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return maxOf(x, y) / minOf(x, y) }
        assertEquals(10, ThemePreset.entries.size)
        for (t in ThemePreset.entries) for (dark in listOf(false, true)) { val s: ColorScheme = t.scheme(dark)
            listOf("texte" to (s.onSurface to s.background), "texte carte" to (s.onSurface to s.surfaceContainer), "secondaire" to (s.onSurfaceVariant to s.surfaceContainer), "secondaire fond" to (s.onSurfaceVariant to s.background),
                "prix" to (s.primary to s.surfaceContainer), "bouton" to (s.onPrimary to s.primary), "accent" to (s.tertiary to s.surfaceContainer), "conteneur" to (s.onPrimaryContainer to s.primaryContainer), "prix conteneur" to (s.primary to s.primaryContainer),
                "alerte" to (s.onTertiaryContainer to s.tertiaryContainer), "erreur" to (s.error to s.background)).forEach { (n, p) -> val r = ratio(p.first, p.second); assertTrue("$t dark=$dark $n = $r", r >= 4.5f) }
        }
    }
}
