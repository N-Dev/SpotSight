package io.github.ndev.spotsight.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Hands pictures to other apps. */
object Share {
    private const val DAY = 86_400_000L

    /** Writes the bytes to the app's cache and returns a content:// address other apps can be given. */
    private fun stage(context: Context, name: String, bytes: ByteArray): Uri {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        // Tidy what was shared on earlier days.
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > DAY) it.delete() }
        val f = File(dir, name)
        f.writeBytes(bytes)
        return FileProvider.getUriForFile(context, "${context.packageName}.files", f)
    }

    fun send(context: Context, name: String, bytes: ByteArray, mime: String, title: String) {
        val uri = stage(context, name, bytes)
        val i = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(name, uri)
        context.startActivity(Intent.createChooser(i, title))
    }
}
