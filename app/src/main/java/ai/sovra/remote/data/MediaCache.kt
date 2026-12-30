/*
 * LRU disk cache for inline chat media and locally streamed recordings.
 * Files live in `cacheDir/chat-media/` and are shared via FileProvider's `chat_media` root.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.ChatMediaItem
import ai.sovra.remote.protocol.ChatMediaSource
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.fail
import ai.sovra.remote.protocol.ok
import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CachedMedia(
    val file: File,
    val mime: String,
    val totalBytes: Long,
    val durationMs: Long? = null,
)

class MediaCache private constructor(private val root: File) {
    private val lock = Any()

    companion object {
        const val DIR_NAME = "chat-media"
        const val DEFAULT_MAX_BYTES = 128L * 1024L * 1024L
        const val DEFAULT_MAX_FILES = 200
        private val SAFE_EXT = Regex("^[a-z0-9]{1,8}$")

        @Volatile
        private var instance: MediaCache? = null

        fun get(context: Context): MediaCache {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: MediaCache(File(context.applicationContext.cacheDir, DIR_NAME)).also {
                    instance = it
                }
            }
        }

        internal fun cacheKey(
            deviceId: String?,
            source: ChatMediaSource,
            thumbnail: Boolean,
        ): String {
            val digest = MessageDigest.getInstance("SHA-256")
            fun feed(value: String?) {
                digest.update((value.orEmpty()).toByteArray(Charsets.UTF_8))
                digest.update(0)
            }
            feed(deviceId)
            feed(source.sourceKind)
            feed(source.scopeId)
            feed(source.itemId)
            feed(source.versionMs?.toString())
            feed(if (thumbnail) "thumb" else "full")
            return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
        }

        internal fun sanitizedExtension(ext: String): String {
            val clean = ext.trim().trimStart('.').lowercase(Locale.ROOT)
            return if (SAFE_EXT.matches(clean)) clean else "bin"
        }
    }

    fun fileFor(deviceId: String?, item: ChatMediaItem, thumbnail: Boolean = false): File {
        val key = cacheKey(deviceId, item.source, thumbnail)
        val ext = sanitizedExtension(item.safeExtension)
        return File(root, "$key.$ext")
    }

    fun peek(deviceId: String?, item: ChatMediaItem, thumbnail: Boolean = false): CachedMedia? {
        val target = fileFor(deviceId, item, thumbnail)
        return if (target.isFile && target.length() > 0L) {
            target.setLastModified(System.currentTimeMillis())
            CachedMedia(target, item.effectiveMime, target.length(), item.durationMs)
        } else null
    }

    suspend fun getOrFetch(
        store: RemoteStore,
        deviceId: String?,
        item: ChatMediaItem,
        thumbnail: Boolean = false,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): Outcome<CachedMedia> {
        peek(deviceId, item, thumbnail)?.let { return ok(it) }

        val target = fileFor(deviceId, item, thumbnail)
        val temp = withContext(Dispatchers.IO) {
            if (!root.exists() && !root.mkdirs()) {
                return@withContext null
            }
            File(root, "${target.name}.${UUID.randomUUID()}.part")
        } ?: return fail(ErrorCode.StorageUnavailable, "Could not prepare storage on your phone.")

        var stream: FileOutputStream? = null
        return try {
            val out = withContext(Dispatchers.IO) { FileOutputStream(temp) }
            stream = out
            val result = store.fetchMedia(
                source = item.source,
                thumbnail = thumbnail,
                onProgress = onProgress,
                writeChunk = { chunk -> out.write(chunk) },
            )
            withContext(Dispatchers.IO) {
                runCatching { out.flush() }
                runCatching { out.close() }
                stream = null
            }
            when (result) {
                is Outcome.Failed -> {
                    withContext(Dispatchers.IO) { temp.delete() }
                    result
                }
                is Outcome.Ok -> withContext(Dispatchers.IO) {
                    synchronized(lock) {
                        if (target.exists()) target.delete()
                        if (!temp.renameTo(target)) {
                            temp.copyTo(target, overwrite = true)
                            temp.delete()
                        }
                        target.setLastModified(System.currentTimeMillis())
                        evictIfNeededLocked(keep = target)
                    }
                    ok(
                        CachedMedia(
                            file = target,
                            mime = result.value.mime.ifBlank { item.effectiveMime },
                            totalBytes = target.length(),
                            durationMs = result.value.durationMs ?: item.durationMs,
                        ),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            withContext(Dispatchers.IO) {
                runCatching { stream?.close() }
                temp.delete()
            }
            throw cancelled
        } catch (_: IOException) {
            withContext(Dispatchers.IO) {
                runCatching { stream?.close() }
                temp.delete()
            }
            fail(ErrorCode.StorageUnavailable, "Could not save this file on your phone.")
        }
    }

    private fun evictIfNeededLocked(keep: File) {
        val entries = root.listFiles().orEmpty()
            .filter { it.isFile }
            .sortedBy { it.lastModified() }
        // Remove stale abandoned temp files older than 1 hour.
        val cutoff = System.currentTimeMillis() - 60L * 60L * 1000L
        val live = mutableListOf<File>()
        for (file in entries) {
            if (file.name.endsWith(".part") && file.lastModified() < cutoff) {
                file.delete()
            } else if (!file.name.endsWith(".part")) {
                live += file
            }
        }
        var totalBytes = live.sumOf { it.length() }
        var count = live.size
        for (file in live) {
            if (totalBytes <= DEFAULT_MAX_BYTES && count <= DEFAULT_MAX_FILES) break
            if (file == keep) continue
            val size = file.length()
            if (file.delete()) {
                totalBytes -= size
                count -= 1
            }
        }
    }
}
