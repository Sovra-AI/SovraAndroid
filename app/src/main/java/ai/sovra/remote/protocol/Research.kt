package ai.sovra.remote.protocol

import java.net.URI
import java.net.URISyntaxException

/** Only the computer's structured research records get buttons. Model-written Markdown stays text. */
data class ResearchSource(val title: String, val url: String, val host: String, val read: Boolean)

private val localNames = listOf("localhost", "local", "lan", "home.arpa", "internal", "intranet")
private val numericLabel = Regex("(?:[0-9]+|0x[0-9a-f]*)")

internal fun researchHost(url: String): String? {
    if (url.length > 2000 || url.toByteArray().size > 2000 ||
        url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    if (uri.scheme != "https" && uri.scheme != "http") return null
    if (uri.rawUserInfo != null || uri.port !in -1..65535) return null
    val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
    // Browsers also interpret short and hexadecimal number forms as IPv4.
    if ('.' !in host || ':' in host || numericLabel.matches(host.substringAfterLast('.'))) return null
    return host.takeUnless { localNames.any { name -> host == name || host.endsWith(".$name") } }
}

internal fun String.researchBoardId(): String? =
    if (startsWith("research-") && endsWith("-closing")) removeSuffix("-closing") + "-research" else null
