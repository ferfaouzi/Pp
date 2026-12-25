package tn.tunisoum.app

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Captures sur appareil : dossier externe de l'application, sous screens/. */
object Screenshot {
    fun take(name: String) {
        val i = InstrumentationRegistry.getInstrumentation(); val dir = File(i.targetContext.getExternalFilesDir(null), "screens").apply { mkdirs() }
        i.uiAutomation.takeScreenshot()?.let { b -> File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
}
