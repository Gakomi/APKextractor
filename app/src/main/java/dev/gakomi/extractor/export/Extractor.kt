package dev.gakomi.extractor.export

import dev.gakomi.extractor.data.InstalledApp
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.json.JSONArray

fun InstalledApp.filename(): String {
    val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]+"), "_")
        .trim(' ', '.', '_').take(36).trimEnd().ifBlank { "App" }
    return "${safe}_${id.takeLast(64)}_$code" + if (split) "_split-backup.zip" else ".apk"
}

interface Destination {
    fun write(): OutputStream
    fun read(): InputStream
    fun discard()
}

data class Progress(val stage: String, val fraction: Float)

class Extractor {
    // Hash the exact bytes sent to the provider, including the ZIP central directory.
    fun extract(app: InstalledApp, target: Destination, progress: (Progress) -> Unit) {
        try {
            val files = app.components
            if (files.isEmpty()) throw IOException("Android did not expose the base APK.")
            val sizes = files.map {
                if (!it.isFile || !it.canRead() || it.length() == 0L)
                    throw IOException("Cannot read ${it.name}. Android may restrict this APK.")
                it.length()
            }
            val total = sizes.sum()
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(128 * 1024)
            var copied = 0L
            fun copy(index: Int, out: OutputStream) {
                val before = copied
                files[index].inputStream().use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        copied += count
                        progress(Progress("Copying ${index + 1} of ${files.size}", copied.toFloat() / total))
                    }
                }
                if (copied - before != sizes[index]) throw IOException("APK changed during export. Refresh and retry.")
            }
            DigestOutputStream(target.write().buffered(), digest).use { output ->
                if (!app.split) copy(0, output)
                else ZipOutputStream(output).use { zip ->
                    zip.setLevel(0)
                    val splits = JSONArray()
                    files.forEachIndexed { index, file ->
                        val filename = if (index == 0) "base.apk" else
                            "split_${index}_${file.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"
                        if (index > 0) splits.put(filename)
                        zip.putNextEntry(ZipEntry(filename))
                        copy(index, zip)
                        zip.closeEntry()
                    }
                    val metadata = JSONObject()
                        .put("packageName", app.id).put("versionName", app.version ?: JSONObject.NULL)
                        .put("versionCode", app.code).put("baseApk", "base.apk")
                        .put("splitApks", splits)
                    zip.putNextEntry(ZipEntry("metadata.json"))
                    zip.write(metadata.toString(2).toByteArray())
                    zip.closeEntry()
                }
            }
            val expected = digest.digest()
            progress(Progress("Verifying SHA-256", 0f))
            target.read().use { stream ->
                var read = 0L
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    read += n
                    progress(Progress("Verifying SHA-256", (read.toFloat() / total).coerceAtMost(1f)))
                }
            }
            if (!expected.contentEquals(digest.digest()))
                throw IOException("Verification failed. Try another location with enough free space.")
        } catch (failure: Exception) {
            try {
                target.discard()
            } catch (cleanup: Exception) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }
}

data class Outcome(val app: InstalledApp, val error: Exception?)

suspend fun runBatch(
    apps: List<InstalledApp>, action: suspend (Int, InstalledApp) -> Unit
): List<Outcome> = apps.mapIndexed { index, app ->
    try {
        action(index, app)
        Outcome(app, null)
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (error: Exception) {
        Outcome(app, error)
    }
}
