package tn.tunisoum.app.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri

/** Ouvre une application externe. Renvoie false si aucune ne peut traiter la demande. Aucun appel ni envoi n'est automatique. */
object Contact {
    fun dial(c: Context, phone: String) = c.launch(Intent(Intent.ACTION_DIAL, "tel:$phone".toUri()))
    fun sms(c: Context, phone: String, body: String) = c.launch(Intent(Intent.ACTION_SENDTO, "smsto:$phone".toUri()).putExtra("sms_body", body))
    fun whatsapp(c: Context, phone: String, body: String) = c.launch(Intent(Intent.ACTION_VIEW, "https://wa.me/${phone.removePrefix("+")}?text=${Uri.encode(body)}".toUri()))
    fun web(c: Context, url: String) = c.launch(Intent(Intent.ACTION_VIEW, url.toUri()))

    fun share(c: Context, text: String, image: Uri? = null): Boolean {
        val i = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text)
        if (image != null) i.setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, image).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri("", image) }
        else i.setType("text/plain")
        return c.launch(Intent.createChooser(i, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    fun shareFile(c: Context, f: java.io.File): Boolean {
        val uri = androidx.core.content.FileProvider.getUriForFile(c, "${c.packageName}.files", f)
        return c.launch(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri("", uri) }, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun Context.launch(i: Intent): Boolean = try { startActivity(i); true } catch (e: ActivityNotFoundException) { false }
}
