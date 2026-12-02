package de.komet.chat.util

import android.content.Context
import java.io.File

/**
 * A message stores its attachments as newline-separated absolute paths in one column,
 * so 1–3 images fit without a room migration per attachment. Legacy rows hold a single
 * path and keep working.
 */
object ImageStore {

    private const val SEPARATOR = "\n"

    fun encode(paths: List<String>): String? {
        val clean = paths.map { it.trim() }.filter { it.isNotEmpty() }
        return if (clean.isEmpty()) null else clean.joinToString(SEPARATOR)
    }

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun dir(context: Context): File = File(context.filesDir, "images").apply { mkdirs() }

    fun deleteFiles(paths: List<String>) {
        paths.forEach { path -> runCatching { File(path).takeIf { it.exists() }?.delete() } }
    }

    /**
     * Removes images that no message points at any more — deleted chats, failed sends,
     * cleared histories. Returns the number of deleted files.
     */
    fun sweep(context: Context, referenced: Set<String>): Int {
        val keep = referenced.map { File(it).absolutePath }.toSet()
        var removed = 0
        dir(context).listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in keep) {
                if (file.delete()) removed++
            }
        }
        if (removed > 0) Diag.log("Bilder", "$removed verwaiste Anhänge gelöscht")
        return removed
    }

    fun totalBytes(context: Context): Long =
        dir(context).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
}
