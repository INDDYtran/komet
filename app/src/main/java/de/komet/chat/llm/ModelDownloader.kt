package de.komet.chat.llm

import android.content.Context
import de.komet.chat.util.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed interface DownloadState {
    data class Progress(val bytes: Long, val total: Long) : DownloadState
    data object Verifying : DownloadState
    data object Done : DownloadState
    data class Failed(val message: String) : DownloadState
}

/**
 * Streams a `.litertlm` bundle from Hugging Face into app-private storage.
 * Resumable, and refuses to finish until size and SHA-256 match the published file.
 */
class ModelDownloader(context: Context) {

    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun fileFor(model: LocalModel): File = File(dir, model.fileName)

    fun isInstalled(model: LocalModel): Boolean {
        val file = fileFor(model)
        return file.exists() && file.length() == model.approxBytes
    }

    fun freeBytes(): Long = dir.usableSpace

    fun hasRoomFor(model: LocalModel): Boolean = freeBytes() > model.approxBytes + 250L * 1024 * 1024

    fun installedBytes(model: LocalModel): Long = fileFor(model).let { if (it.exists()) it.length() else 0L }

    fun delete(model: LocalModel) {
        fileFor(model).delete()
        partFile(model).delete()
        Diag.log("Modell", "${model.label} gelöscht")
    }

    /**
     * Re-hashes an installed bundle. [isInstalled] only compares the file size, which is
     * cheap but blind against a corrupted or half-overwritten file — this is the slow,
     * honest check behind the "Prüfen" button in the market.
     */
    suspend fun verify(model: LocalModel, onProgress: (Float) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            val file = fileFor(model)
            if (!file.isFile) return@withContext false
            val total = file.length().coerceAtLeast(1L)
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(512 * 1024)
                var done = 0L
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read <= 0) break
                    md.update(buffer, 0, read)
                    done += read
                    onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            }
            val digest = md.digest().joinToString("") { "%02x".format(it) }
            val ok = digest.equals(model.sha256, ignoreCase = true)
            if (ok) {
                Diag.log("Modell", "${model.label}: Prüfsumme stimmt")
            } else {
                Diag.error("Modell", "${model.label}: Prüfsumme falsch ($digest)")
            }
            ok
        }

    private fun partFile(model: LocalModel) = File(dir, model.fileName + ".part")

    fun download(model: LocalModel): Flow<DownloadState> = flow {
        val target = fileFor(model)
        if (isInstalled(model)) {
            Diag.log("Download", "${model.label} bereits vorhanden")
            emit(DownloadState.Done)
            return@flow
        }
        if (!hasRoomFor(model)) {
            val free = freeBytes() / (1024 * 1024)
            emit(DownloadState.Failed("Zu wenig Speicher: ${free} MB frei, ${model.approxBytes / (1024 * 1024)} MB nötig."))
            return@flow
        }

        val part = partFile(model)
        var existing = if (part.exists()) part.length() else 0L
        if (existing >= model.approxBytes) {
            part.delete()
            existing = 0L
        }

        val request = Request.Builder().url(model.url).apply {
            if (existing > 0) header("Range", "bytes=$existing-")
        }.build()
        Diag.log("Download", "${model.label} start, ab $existing Bytes")

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    emit(DownloadState.Failed("HTTP ${response.code} beim Download"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(DownloadState.Failed("Leere Antwort vom Server"))
                    return@flow
                }
                if (response.code == 200) existing = 0L
                val total = model.approxBytes.coerceAtLeast(
                    if (body.contentLength() > 0) body.contentLength() + existing else model.approxBytes,
                )
                var written = existing
                var lastEmit = 0L
                body.byteStream().use { input ->
                    java.io.FileOutputStream(part, existing > 0).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 250) {
                                lastEmit = now
                                emit(DownloadState.Progress(written, total))
                            }
                        }
                        output.flush()
                    }
                }

                if (written != model.approxBytes) {
                    Diag.error("Download", "Größe passt nicht: $written statt ${model.approxBytes}")
                    emit(DownloadState.Failed("Datei unvollständig ($written Bytes), bitte erneut laden."))
                    return@flow
                }
                if (!part.renameTo(target)) {
                    emit(DownloadState.Failed("Datei konnte nicht abgelegt werden"))
                    return@flow
                }

                emit(DownloadState.Verifying)
                val digest = sha256(target)
                if (!digest.equals(model.sha256, ignoreCase = true)) {
                    target.delete()
                    Diag.error("Download", "SHA-256 falsch: $digest")
                    emit(DownloadState.Failed("Prüfsumme stimmt nicht – Download beschädigt."))
                    return@flow
                }
                Diag.log("Download", "${model.label} fertig und geprüft")
                emit(DownloadState.Done)
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            Diag.error("Download", "abgebrochen", t)
            emit(DownloadState.Failed(t.message ?: "Download abgebrochen"))
        }
    }.flowOn(Dispatchers.IO)

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(512 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
