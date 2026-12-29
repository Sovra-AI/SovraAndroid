package ai.sovra.remote.protocol

/** Why the transport could not deliver a message. Mirrors the Rust `TransportError`. */
enum class TransportFailureKind { InvalidAddress, Unreachable, Protocol, Timeout, Closed }

class TransportFailure(val kind: TransportFailureKind, message: String) : Exception(message)

/** How traffic reaches the desktop: on the same network (or a punched hole), or through an encrypted Iroh relay. */
enum class Route { Direct, Relay, Unknown }

/** One authenticated QUIC connection to the desktop (one JSON message per stream). */
interface DesktopConnection {
    /** Desktop public key from the completed TLS handshake. */
    fun peer(): String
    /** The path in use right now; it can change while connected (relay first, then direct). */
    fun route(): Route = Route.Unknown
    /** Round-trip time estimate in milliseconds for the selected path, if known. */
    fun rttMs(): UInt? = null
    fun isClosed(): Boolean
    fun wasRevoked(): Boolean = false
    /** Maximum silence between pieces of the reply, including the first piece. */
    suspend fun request(json: String, replyWaitSeconds: UInt): String
    fun close()
}

/** The phone's endpoint, bound with its persistent identity key. */
interface PhoneTransport {
    fun deviceId(): String
    suspend fun connect(address: PeerAddress): DesktopConnection
    suspend fun networkChanged() {}
    fun relayConnected(): Boolean = true
    suspend fun close()
}
