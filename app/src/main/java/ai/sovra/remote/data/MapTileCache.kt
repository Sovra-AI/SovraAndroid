package ai.sovra.remote.data

import ai.sovra.remote.BuildConfig
import ai.sovra.remote.protocol.MAP_MAX_ZOOM
import ai.sovra.remote.protocol.MAP_MIN_ZOOM
import ai.sovra.remote.protocol.TileCoord
import ai.sovra.remote.protocol.osmTileUrl
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * OpenStreetMap tile fetcher with an in-memory LRU cache and a 7-day disk cache.
 * Follows the OSM Tile Usage Policy: descriptive User-Agent, bounded concurrency,
 * no cache-busting headers, and PNG signature / size validation before decoding.
 */
class MapTileCache(context: Context) {
    private val cacheRoot = File(context.applicationContext.cacheDir, "map-tiles")
    private val memory = object : LruCache<TileCoord, Bitmap>(MEMORY_CACHE_MAX_TILES) {}
    private val networkPermits = Semaphore(MAX_CONCURRENT_FETCHES)
    private val inFlightMutex = Mutex()
    private val inFlight = mutableMapOf<TileCoord, CompletableDeferred<Bitmap?>>()
    private val diskMutex = Mutex()

    fun getMemoryCached(coord: TileCoord): Bitmap? = memory.get(coord)

    suspend fun load(coord: TileCoord): Bitmap? {
        if (!isValidCoord(coord)) return null
        memory.get(coord)?.let { return it }

        val (deferred, owner) = inFlightMutex.withLock {
            inFlight[coord]?.let { return@withLock it to false }
            val created = CompletableDeferred<Bitmap?>()
            inFlight[coord] = created
            created to true
        }
        if (!owner) return deferred.await()

        return try {
            val bitmap = withContext(Dispatchers.IO) { fetchWithDiskCache(coord) }
            if (bitmap != null) memory.put(coord, bitmap)
            deferred.complete(bitmap)
            bitmap
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            deferred.cancel(cancelled)
            throw cancelled
        } catch (_: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlightMutex.withLock {
                if (inFlight[coord] === deferred) inFlight.remove(coord)
            }
        }
    }

    private suspend fun fetchWithDiskCache(coord: TileCoord): Bitmap? {
        readFreshDiskTile(coord)?.let { return it }

        val bytes = networkPermits.withPermit {
            downloadTileBytes(coord)
        } ?: return null

        val bitmap = decodeValidatedPng(bytes) ?: return null
        writeDiskTile(coord, bytes)
        return bitmap
    }

    private fun tileFile(coord: TileCoord): File =
        File(cacheRoot, "${coord.z}/${coord.x}/${coord.y}.png")

    private fun readFreshDiskTile(coord: TileCoord): Bitmap? {
        val file = tileFile(coord)
        if (!file.isFile) return null
        val ageMs = System.currentTimeMillis() - file.lastModified()
        if (ageMs !in 0..DISK_CACHE_TTL_MS) return null
        val length = file.length()
        if (length <= PNG_MAGIC.size || length > MAX_TILE_BYTES) {
            runCatching { file.delete() }
            return null
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return decodeValidatedPng(bytes) ?: run {
            runCatching { file.delete() }
            null
        }
    }

    private fun downloadTileBytes(coord: TileCoord): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(osmTileUrl(coord)).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "image/png")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val contentLength = connection.contentLength
            if (contentLength > MAX_TILE_BYTES) return null
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream(minOf(contentLength.coerceAtLeast(4096), MAX_TILE_BYTES))
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_TILE_BYTES) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun decodeValidatedPng(bytes: ByteArray): Bitmap? {
        if (bytes.size <= PNG_MAGIC.size || bytes.size > MAX_TILE_BYTES) return null
        for (i in PNG_MAGIC.indices) {
            if (bytes[i] != PNG_MAGIC[i]) return null
        }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    private suspend fun writeDiskTile(coord: TileCoord, bytes: ByteArray) {
        diskMutex.withLock {
            runCatching {
                val target = tileFile(coord)
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    tmp.delete()
                }
                pruneIfNeeded()
            }
        }
    }

    private fun pruneIfNeeded() {
        if (!cacheRoot.isDirectory) return
        val files = cacheRoot.walkTopDown().filter { it.isFile && it.extension == "png" }.toList()
        if (files.size <= DISK_CACHE_MAX_TILES) return
        val toRemove = files.size - DISK_CACHE_MAX_TILES
        files.sortedBy { it.lastModified() }.take(toRemove).forEach { file ->
            runCatching { file.delete() }
        }
    }

    private fun isValidCoord(coord: TileCoord): Boolean {
        if (coord.z !in MAP_MIN_ZOOM..MAP_MAX_ZOOM) return false
        val limit = 1 shl coord.z
        return coord.x in 0 until limit && coord.y in 0 until limit
    }

    companion object {
        const val MEMORY_CACHE_MAX_TILES = 64
        const val DISK_CACHE_MAX_TILES = 400
        const val DISK_CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_TILE_BYTES = 512 * 1024
        const val MAX_CONCURRENT_FETCHES = 2
        const val TIMEOUT_MS = 10_000
        const val USER_AGENT = "SovraAndroid/${BuildConfig.VERSION_NAME} (+https://github.com/Sovra-AI/SovraAndroid)"

        private val PNG_MAGIC = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )

        @Volatile
        private var instance: MapTileCache? = null

        fun get(context: Context): MapTileCache =
            instance ?: synchronized(this) {
                instance ?: MapTileCache(context.applicationContext).also { instance = it }
            }
    }
}
