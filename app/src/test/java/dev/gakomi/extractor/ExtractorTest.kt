package dev.gakomi.extractor

import dev.gakomi.extractor.data.*
import dev.gakomi.extractor.export.*
import java.io.*
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtractorTest {
    @get:Rule val folder = TemporaryFolder()
    private val base by lazy {
        folder.newFile("base.apk").apply { writeBytes(ByteArray(341_000) { (it * 17).toByte() }) }
    }
    private fun app(vararg splits: File) = mapApp(
        "  Useful App  ", "org.example.app", "3.2", 5_000_000_000L, true, 44,
        base.path, splits.map { it.path }.toTypedArray()
    )
    private open class Local(val file: File) : Destination {
        override fun write(): OutputStream = file.outputStream()
        override fun read(): InputStream = file.inputStream()
        override fun discard() { check(file.delete()) }
    }
    private fun target() = Local(folder.newFile())

    @Test fun signedDebugApkSurvivesExport() {
        val path = System.getProperty("extractor.test.apk")
        org.junit.Assume.assumeNotNull(path)
        val apk = File(requireNotNull(path))
        val dest = target()
        val installed = mapApp("APK Extractor", "dev.gakomi.extractor", "1.0", 1, false,
            0, apk.path, null)
        Extractor().extract(installed, dest) {}
        fun hash(file: File): ByteArray {
            val digest = MessageDigest.getInstance("SHA-256")
            java.security.DigestInputStream(file.inputStream(), digest).use {
                it.copyTo(OutputStream.nullOutputStream())
            }
            return digest.digest()
        }
        assertArrayEquals(hash(apk), hash(dest.file))
    }

    @Test fun mapsMetadataAndFallbacks() {
        val mapped = app()
        assertEquals("Useful App", mapped.name)
        assertEquals("v3.2 (5000000000)", mapped.versionText)
        assertTrue(mapped.system)
        assertFalse(mapped.split)
        assertEquals(listOf(base), mapped.components)
        val missing = mapApp(" ", "dev.app", null, 3, false, 1, null, null)
        assertEquals("dev.app", missing.name)
        assertEquals("Build 3", missing.versionText)
        assertTrue(missing.components.isEmpty())
    }

    @Test fun filenamesStayWithinOnePathComponent() {
        val dirty = app().copy(name = "../bad:*?\\\nname\u202e.")
        assertEquals("bad_name_org.example.app_5000000000.apk", dirty.filename())
        assertTrue(app(base).filename().endsWith("_split-backup.zip"))
        assertTrue(app().copy(name = "界".repeat(200)).filename().toByteArray().size < 255)
    }

    @Test fun singleApkHasIdenticalSha256AndReportsBothStages() {
        val dest = target()
        val updates = mutableListOf<Progress>()
        Extractor().extract(app(), dest) { updates.add(it) }
        fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        assertArrayEquals(hash(base), hash(dest.file))
        assertTrue(updates.any { it.stage.startsWith("Copying") && it.fraction < 1 })
        assertEquals(Progress("Verifying SHA-256", 1f), updates.last())
    }

    @Test fun splitArchiveContainsEveryOriginalAndMetadata() {
        val splits = listOf("arm64", "en", "hdpi").map {
            folder.newFile("config.$it.apk").apply { writeText(it) }
        }
        val installed = app(*splits.toTypedArray())
        val dest = target()
        Extractor().extract(installed, dest) {}
        ZipFile(dest.file).use { zip ->
            fun bytes(name: String) = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
            val metadata = JSONObject(String(bytes("metadata.json")))
            assertEquals(installed.id, metadata.getString("packageName"))
            assertEquals(installed.version, metadata.getString("versionName"))
            assertEquals(installed.code, metadata.getLong("versionCode"))
            assertArrayEquals(base.readBytes(), bytes(metadata.getString("baseApk")))
            val names = metadata.getJSONArray("splitApks")
            assertEquals(splits.size, names.length())
            splits.forEachIndexed { index, file ->
                assertArrayEquals(file.readBytes(), bytes(names.getString(index)))
            }
            assertEquals(splits.size + 2, zip.size())
        }
    }

    @Test fun corruptDestinationIsRejectedAndRemoved() {
        val dest = object : Local(folder.newFile()) {
            override fun read() = byteArrayOf(1, 2).inputStream()
        }
        val error = assertThrows(IOException::class.java) { Extractor().extract(app(), dest) {} }
        assertTrue(error.message!!.contains("Verification"))
        assertFalse(dest.file.exists())
    }

    @Test fun inaccessibleSplitFailsClosed() {
        val dest = target()
        assertThrows(IOException::class.java) {
            Extractor().extract(app(File(folder.root, "gone.apk")), dest) {}
        }
        assertFalse(dest.file.exists())
    }

    @Test fun providerWriteFailurePreservesCause() {
        val dest = object : Local(folder.newFile()) {
            override fun write(): OutputStream = throw SecurityException("denied")
        }
        assertThrows(SecurityException::class.java) { Extractor().extract(app(), dest) {} }
        assertFalse(dest.file.exists())
    }

    @Test fun batchContinuesInOrderAfterFailure() = runBlocking {
        val apps = List(3) { app().copy(id = "dev.app$it") }
        val order = mutableListOf<String>()
        val results = runBatch(apps) { i, item ->
            order += item.id
            if (i == 1) throw IOException("full")
            Extractor().extract(item, target()) {}
        }
        assertEquals(apps.map { it.id }, order)
        assertEquals(listOf(null, "full", null), results.map { it.error?.message })
    }

    @Test fun cancellationDeletesPartialAndStopsBatch() {
        val dest = target()
        var started = 0
        assertThrows(CancellationException::class.java) {
            runBlocking {
                runBatch(listOf(app(), app())) { _, item ->
                    started++
                    Extractor().extract(item, dest) { throw CancellationException() }
                }
            }
        }
        assertEquals(1, started)
        assertFalse(dest.file.exists())
    }
}
