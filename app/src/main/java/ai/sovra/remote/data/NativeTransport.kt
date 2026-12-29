/*
 * Adapter from the Rust transport (`rust/`, Iroh over QUIC, uniffi bindings) to the
 * app's `PhoneTransport`. Creates the phone's persistent identity on first use.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.DesktopConnection
import ai.sovra.remote.protocol.PeerAddress
import ai.sovra.remote.protocol.PhoneTransport
import ai.sovra.remote.protocol.Route
import ai.sovra.remote.protocol.TransportFailure
import ai.sovra.remote.protocol.TransportFailureKind
import uniffi.sovra_remote_ffi.PhoneEndpoint
import uniffi.sovra_remote_ffi.TransportException
import uniffi.sovra_remote_ffi.generatePhoneSecret
import uniffi.sovra_remote_ffi.phoneDeviceId
import uniffi.sovra_remote_ffi.startDeveloperLog
import uniffi.sovra_remote_ffi.developerLog as nativeDeveloperLog
import uniffi.sovra_remote_ffi.DesktopConnection as NativeConnection

private fun translate(error: Throwable): TransportFailure = when (error) {
    is TransportException.InvalidAddress -> TransportFailure(TransportFailureKind.InvalidAddress, error.reason)
    is TransportException.Unreachable -> TransportFailure(TransportFailureKind.Unreachable, error.reason)
    is TransportException.Protocol -> TransportFailure(TransportFailureKind.Protocol, error.reason)
    is TransportException.Timeout -> TransportFailure(TransportFailureKind.Timeout, "Your computer took too long to answer.")
    is TransportException.Closed -> TransportFailure(TransportFailureKind.Closed, "The connection closed.")
    else -> TransportFailure(TransportFailureKind.Unreachable, "Your computer is not reachable right now.")
}

/** The phone's long-term key, created once from OS randomness and kept encrypted on this device. */
fun phoneSecret(storage: Storage): String {
    val read = storage.readPhoneSecret()
    if (read is SecretRead.Found) return read.secret
    check(mayCreatePhoneKey(read, paired = storage.hasPairings())) {
        "This phone’s key cannot be read right now. Restart the phone and try again. If that does not help, choose Disconnect in Settings and pair again."
    }
    val created = generatePhoneSecret()
    storage.savePhoneSecret(created)
    // Re-read so a failed save never leaves us using a key we cannot recover.
    check(storage.loadPhoneSecret() == created) { "Could not save this phone’s identity." }
    return created
}

fun phoneId(storage: Storage): String? = storage.loadPhoneSecret()?.let { runCatching { phoneDeviceId(it) }.getOrNull() }

private class Connection(private val inner: NativeConnection) : DesktopConnection {
    override fun peer() = inner.peer()
    override fun route() = when (inner.route()) {
        "direct" -> Route.Direct
        "relay" -> Route.Relay
        else -> Route.Unknown
    }
    override fun rttMs(): UInt? = inner.rttMs()
    override fun wasRevoked() = inner.wasRevoked()
    override fun isClosed() = inner.isClosed()
    override suspend fun request(json: String, replyWaitSeconds: UInt): String = try {
        inner.requestWithWait(json, replyWaitSeconds)
    } catch (error: TransportException) {
        throw translate(error)
    }
    override fun close() = inner.disconnect()
}

/** The transport's recent log lines (iroh's relay, DNS and path events), oldest first. */
fun developerLog(): List<String> = nativeDeveloperLog()

suspend fun createNativeTransport(storage: Storage, reach: Reach): PhoneTransport {
    // Always kept, in memory only, so a failure can be explained without Developer mode first.
    startDeveloperLog()
    val secret = phoneSecret(storage)
    val endpoint = try {
        if (reach == Reach.Relay) PhoneEndpoint.bindRelayOnly(secret) else PhoneEndpoint.bind(secret, reach == Reach.Local)
    } catch (error: TransportException) {
        throw translate(error)
    }
    return object : PhoneTransport {
        override fun deviceId() = endpoint.deviceId()
        override suspend fun connect(address: PeerAddress): DesktopConnection = try {
            Connection(endpoint.connect(address.toJson().toString()))
        } catch (error: TransportException) {
            throw translate(error)
        }
        override suspend fun networkChanged() = endpoint.networkChanged()
        override fun relayConnected(): Boolean = endpoint.relayConnected()
        override suspend fun close() {
            endpoint.shutdown()
            // Free the Rust object as well.
            endpoint.close()
        }
    }
}
