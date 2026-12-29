/*
 * Owns one warm Iroh transport per Reach preference, shared across RemoteStore instances
 * so switching computers only replaces the DesktopConnection instead of cold-restarting
 * the PhoneEndpoint.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.PhoneTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TransportHost(private val factory: TransportFactory) {
    private val lock = Mutex()
    private var reach: Reach? = null

    @Volatile
    private var current: PhoneTransport? = null

    suspend fun acquire(requested: Reach): PhoneTransport = lock.withLock {
        val existing = current
        if (existing != null && reach == requested) return@withLock existing
        current = null
        reach = null
        if (existing != null) closeQuietly(existing)
        val created = factory(requested)
        current = created
        reach = requested
        created
    }

    fun relayConnected(): Boolean = current?.relayConnected() ?: true

    suspend fun networkChanged() {
        val transport = current ?: return
        try {
            transport.networkChanged()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best-effort refresh; later connection health checks decide whether to rebind.
        }
    }

    suspend fun invalidateIfUnhealthy(force: Boolean = false) {
        val stale = lock.withLock {
            val existing = current ?: return@withLock null
            if (!force && existing.relayConnected()) return@withLock null
            current = null
            reach = null
            existing
        }
        stale?.let { closeQuietly(it) }
    }

    suspend fun shutdown() {
        val stale = lock.withLock {
            val existing = current ?: return@withLock null
            current = null
            reach = null
            existing
        }
        stale?.let { closeQuietly(it) }
    }

    private suspend fun closeQuietly(transport: PhoneTransport) {
        try {
            transport.close()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }
}
