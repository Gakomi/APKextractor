package dev.gakomi.extractor.data

import java.io.File

data class InstalledApp(
    val name: String,
    val id: String,
    val version: String?,
    val code: Long,
    val system: Boolean,
    val updated: Long,
    val components: List<File>
) {
    val split get() = components.size > 1
    val type get() = if (split) "Split APK" else "Single APK"
    val mime get() = if (split) "application/zip" else "application/vnd.android.package-archive"
    val versionText get() = version?.let { "v$it ($code)" } ?: "Build $code"
    fun size(): Long? = components.sumOf { it.length().takeIf { n -> n > 0 } ?: return null }
        .takeIf { it > 0 }
}

fun mapApp(
    label: String?, id: String, version: String?, code: Long, system: Boolean,
    updated: Long, base: String?, splits: Array<String>?
) = InstalledApp(
    label?.trim()?.takeIf(String::isNotEmpty) ?: id, id,
    version?.takeIf(String::isNotBlank), code, system, updated,
    if (base.isNullOrBlank()) emptyList() else listOf(File(base)) + splits.orEmpty().map(::File)
)
