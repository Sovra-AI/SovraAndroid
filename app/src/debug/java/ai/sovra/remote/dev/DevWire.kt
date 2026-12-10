/*
 * Development control, wire side: what a request from the developer's computer must look like
 * before the app acts on it. Pure, so the rules are unit-tested. This whole package is in the
 * debug source set; a release build has none of it.
 *
 * One request per line, as a JSON object with the launch token; one reply per line. The same
 * wire as Sovra for iPhone.
 */
package ai.sovra.remote.dev

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

sealed interface DevRequest {
    data object Hello : DevRequest
    data object Inspect : DevRequest
    data object Screenshot : DevRequest
    data class Click(val target: String) : DevRequest
    data class Type(val text: String) : DevRequest
    /** Negative lines scroll down, the same as the desktop's development tools. */
    data class Scroll(val target: String?, val lines: Int) : DevRequest
}

class DevError(val code: String, override val message: String) : Exception(message)

object DevWire {
    /** A request is a few short fields; anything longer is not one of ours. */
    const val MAX_REQUEST_BYTES = 16 * 1024
    const val MAX_TEXT_LENGTH = 4000
    const val MAX_SCROLL_LINES = 200
    const val MIN_TOKEN_LENGTH = 24

    @Throws(DevError::class)
    fun parse(line: String, token: String): DevRequest {
        if (line.toByteArray().size > MAX_REQUEST_BYTES) throw DevError("too_large", "The request is too long.")
        val body = try {
            Json.parseToJsonElement(line) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: throw DevError("bad_request", "The request is not a JSON object.")
        val given = body.string("token")
        if (given == null || !sameToken(given, token)) throw DevError("unauthorized", "The token does not match this launch.")
        return when (body.string("op")) {
            "hello" -> DevRequest.Hello
            "inspect" -> DevRequest.Inspect
            "screenshot" -> DevRequest.Screenshot
            "click" -> {
                val target = body.string("target")
                if (target == null || !validTarget(target)) throw DevError("bad_request", "click needs a target from the latest inspection.")
                DevRequest.Click(target)
            }
            "type" -> {
                val text = body.string("text")
                if (text.isNullOrEmpty() || text.length > MAX_TEXT_LENGTH) {
                    throw DevError("bad_request", "type needs 1 to $MAX_TEXT_LENGTH characters of text.")
                }
                DevRequest.Type(text)
            }
            "scroll" -> {
                val lines = (body["lines"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
                if (lines == null || lines == 0 || kotlin.math.abs(lines) > MAX_SCROLL_LINES) {
                    throw DevError("bad_request", "scroll needs a non-zero number of lines, at most $MAX_SCROLL_LINES.")
                }
                val target = body.string("target")
                if (target != null && !validTarget(target)) throw DevError("bad_request", "scroll's target must come from the latest inspection.")
                DevRequest.Scroll(target, lines)
            }
            else -> throw DevError("bad_request", "Unknown operation.")
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** `g<generation>-<index>`, as inspection hands them out. */
    fun targetParts(target: String): Pair<Int, Int>? {
        if (!target.startsWith("g")) return null
        val parts = target.drop(1).split("-")
        if (parts.size != 2) return null
        val generation = parts[0].toIntOrNull() ?: return null
        val index = parts[1].toIntOrNull() ?: return null
        return if (generation > 0 && index >= 0) generation to index else null
    }

    fun targetId(generation: Int, index: Int): String = "g$generation-$index"

    private fun validTarget(target: String): Boolean = target.length <= 24 && targetParts(target) != null

    /** Compares every byte whatever the first difference, so timing says nothing about the token. */
    fun sameToken(given: String, expected: String): Boolean {
        val a = given.toByteArray()
        val b = expected.toByteArray()
        if (b.size < MIN_TOKEN_LENGTH) return false
        var difference = if (a.size == b.size) 0 else 1
        for (index in b.indices) {
            difference = difference or ((if (index < a.size) a[index].toInt() else 0) xor b[index].toInt())
        }
        return difference == 0
    }

    fun reply(fields: JsonObject): String = buildJsonObject {
        put("ok", true)
        fields.forEach { (key, value: JsonElement) -> put(key, value) }
    }.toString() + "\n"

    fun reply(error: DevError): String = buildJsonObject {
        put("ok", false)
        put("error", error.code)
        put("message", error.message)
    }.toString() + "\n"
}
