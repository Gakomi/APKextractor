package dev.gakomi.extractor.export

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.OsConstants
import androidx.core.content.FileProvider
import dev.gakomi.extractor.data.InstalledApp
import java.io.File
import java.io.IOException
import java.util.UUID

class Storage(private val context: Context) {
    private val resolver = context.contentResolver
    private val cache = File(context.cacheDir, "exports")

    fun document(uri: Uri): Destination {
        require(uri.scheme == "content") { "Invalid location. Choose a document provider." }
        return object : Destination {
            override fun write() = resolver.openOutputStream(uri, "wt")
                ?: throw IOException("Cannot write to the selected document.")
            override fun read() = resolver.openInputStream(uri)
                ?: throw IOException("Cannot reopen this document for verification.")
            override fun discard() {
                val deleted = if (uri.authority == "${context.packageName}.files")
                    resolver.delete(uri, null, null) > 0 else DocumentsContract.deleteDocument(resolver, uri)
                if (!deleted)
                    throw IOException("Could not delete the incomplete document.")
            }
        }
    }

    fun inFolder(tree: Uri, app: InstalledApp): Destination {
        require(DocumentsContract.isTreeUri(tree)) { "Choose a writable folder." }
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val child = DocumentsContract.createDocument(resolver, folder, app.mime, app.filename())
            ?: throw IOException("Cannot create file. Check folder access and free space.")
        return document(child)
    }

    fun share(app: InstalledApp): Uri {
        cache.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }
            ?.forEach { it.deleteRecursively() }
        val dir = File(cache, UUID.randomUUID().toString())
        if (!dir.mkdirs()) throw IOException("Cannot create share cache. Check free space.")
        return FileProvider.getUriForFile(context, "${context.packageName}.files", File(dir, app.filename()))
    }
}

fun Exception.explain(): String {
    val message = when {
        this is PackageManager.NameNotFoundException -> "App removed or hidden by Android. Refresh the list."
        this is SecurityException -> "Access denied. Check app visibility or choose another folder."
        generateSequence<Throwable>(this) { it.cause }.any {
            (it is ErrnoException && it.errno == OsConstants.ENOSPC) ||
                it.message?.contains("ENOSPC") == true
        } -> "Not enough storage. Free up space or choose another location."
        this is java.io.FileNotFoundException -> "File unavailable. Refresh apps or choose another location. ${message.orEmpty()}"
        else -> localizedMessage ?: "Operation failed (${javaClass.simpleName})."
    }
    return message + if (suppressed.isNotEmpty()) " Check the destination for a partial file." else ""
}
