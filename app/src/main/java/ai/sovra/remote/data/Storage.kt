/*
 * On-device persistence. The phone's private key, a meeting that is not saved yet and words
 * written for Knowledge are encrypted with a key held in the Android Keystore and never leave this device (backup is off
 * in the manifest). Only public routing hints for the paired computer are saved; the pairing
 * invitation itself is never written anywhere.
 */
package ai.sovra.remote.data

import ai.sovra.remote.notify.Told
import ai.sovra.remote.notify.decodeTold
import ai.sovra.remote.notify.encodeTold
import ai.sovra.remote.protocol.PeerAddress
import ai.sovra.remote.protocol.holdsPairingLink
import ai.sovra.remote.protocol.parseAddress
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What reading the phone's key found. */
sealed interface SecretRead {
    data class Found(val secret: String) : SecretRead

    data object Missing : SecretRead

    /** Saved, but the Keystore would not open it just now. */
    data object Unavailable : SecretRead
}

/**
 * Whether a new key may be made. A key that is not there, yes. One that is there but cannot
 * be read, only while no computer is paired: a new key would be a new phone to a paired
 * computer, which would have to be paired again, so a passing Keystore failure must not cost that.
 */
fun mayCreatePhoneKey(read: SecretRead, paired: Boolean): Boolean = when (read) {
    is SecretRead.Found -> false
    SecretRead.Missing -> true
    SecretRead.Unavailable -> !paired
}

data class SavedDesktop(val address: PeerAddress, val name: String, val pairedAt: Long)

internal data class Computers(
    val all: List<SavedDesktop> = emptyList(),
    val active: String? = null,
    val selection: String? = null,
) {
    val selected get() = all.singleOrNull { it.address.device == active }

    fun select(desktop: SavedDesktop): Computers {
        val others = all.filterNot { it.address.device == desktop.address.device }
        val base = desktop.name
        var name = base
        var number = 2
        while (others.any { it.name.equals(name, ignoreCase = true) }) name = "$base (${number++})"
        // A moved address keeps its notifications. A switch invalidates pending taps.
        val same = active == desktop.address.device && selected?.pairedAt == desktop.pairedAt
        val token = if (same && selection != null) selection else java.util.UUID.randomUUID().toString()
        return Computers(listOf(desktop.copy(name = name)) + others, desktop.address.device, token)
    }

    fun removeSelected() = Computers(all.filterNot { it.address.device == active })

    fun encode(): String = buildJsonObject {
        active?.let { put("active", it) }
        selection?.let { put("selection", it) }
        put("computers", JsonArray(all.map { desktop ->
            buildJsonObject {
                put("address", desktop.address.toJson())
                put("name", desktop.name)
                put("pairedAt", desktop.pairedAt)
            }
        }))
    }.toString()

    companion object {
        fun decode(text: String): Computers {
            val root = Json.parseToJsonElement(text) as JsonObject
            val legacy = "computers" !in root
            val rows = if (legacy) listOf(root) else root["computers"] as JsonArray
            val all = rows.map {
                val saved = it as JsonObject
                SavedDesktop(
                    requireNotNull(parseAddress(saved["address"])),
                    (saved["name"] as JsonPrimitive).content,
                    (saved["pairedAt"] as JsonPrimitive).content.toLong(),
                )
            }
            require(all.distinctBy { it.address.device }.size == all.size)
            val active = if (legacy) all.single().address.device else (root["active"] as? JsonPrimitive)?.content
            val token = if (active == null) null else (root["selection"] as? JsonPrimitive)?.content ?: "initial"
            return Computers(all, active, token).also { require(active == null || it.selected != null) }
        }
    }
}

enum class Appearance { System, Dark, Light }

/** How the phone may reach the computer. */
enum class Reach { Internet, Local, Relay }

data class Preferences(
    val appearance: Appearance = Appearance.System,
    /** Refresh cadence while the remote screen is open (ms). The computer keeps an idle link 90 s. */
    val refreshMs: Long = 2000,
    /** Testing on one Wi-Fi only: no relays or Internet address lookup. */
    val localOnly: Boolean = false,
    /** Testing the off-network path: no direct sockets, everything through the encrypted relay. */
    val relayOnly: Boolean = false,
    /** Show the transport's own log and a Copy details button on the remote screen. */
    val developer: Boolean = false,
    /** Notifications were turned on: stay connected while the app is closed. Opt-in: it uses the battery. */
    val keepConnected: Boolean = false,
) {
    /** Same Wi-Fi only wins if old saved settings somehow have both. */
    val reach: Reach get() = when {
        localOnly -> Reach.Local
        relayOnly -> Reach.Relay
        else -> Reach.Internet
    }
}

/** Closes what only this phone may read, before it is written down. */
internal interface Seal {
    fun close(text: String): String

    /** Throws when it cannot be opened, or not just now. */
    fun open(sealed: String): String
}

/** With a key that never leaves the Android Keystore. */
private object KeystoreSeal : Seal {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "sovra.phone-secret.v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    override fun close(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    override fun open(sealed: String): String {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }
}

class Storage internal constructor(context: Context, private val seal: Seal) {
    constructor(context: Context) : this(context, KeystoreSeal)

    // The activity saves Chat and Code drafts for the selected computer with KeepUnsentWords.
    internal val drafts = mutableMapOf<String, MutableMap<String, String>>()
    /** After the first screen, the in-memory drafts take precedence over Android's saved state. */
    internal var hasShown = false
    internal val moreFields = mutableMapOf<String, MutableMap<String, String>>()
    internal val agentWriting = mutableMapOf<String, AgentDrafts>()
    internal val unsavedTasks = mutableMapOf<String, MutableMap<String, UnsavedTasks>>()
    // The same, and written down as well: a meeting is a page of words, not a line.
    private val meetings = mutableMapOf<String, KeptMeeting>()
    private val knowledge = mutableMapOf<String, Writing>()
    private val prefs = context.getSharedPreferences("sovra", Context.MODE_PRIVATE)

    /** What reading the phone's key found. "Not there" and "cannot be read right now" are different. */
    fun readPhoneSecret(): SecretRead {
        val sealed = prefs.getString(PHONE_SECRET, null) ?: return SecretRead.Missing
        return runCatching { seal.open(sealed) }.fold({ SecretRead.Found(it) }, { SecretRead.Unavailable })
    }

    fun loadPhoneSecret(): String? = (readPhoneSecret() as? SecretRead.Found)?.secret

    fun savePhoneSecret(secret: String) {
        prefs.edit().putString(PHONE_SECRET, seal.close(secret)).commit()
    }

    /** The meeting of [device] that is not saved, null without one or when it cannot be read. */
    internal fun loadMeeting(device: String): KeptMeeting? = meetings[device] ?: opened(MEETING + device, KeptMeeting::decode)

    /** Keeps the one meeting of [device] that is not saved; null forgets it. */
    internal fun saveMeeting(device: String, kept: KeptMeeting?) {
        if (kept == null) meetings.remove(device) else meetings[device] = kept
        writeClosed(MEETING + device, kept?.encode())
    }

    /** What was written for Knowledge on [device] and is not saved. */
    internal fun loadKnowledge(device: String): Writing = knowledge[device] ?: opened(KNOWLEDGE + device, ::decodeWriting).orEmpty()

    internal fun saveKnowledge(device: String, unsaved: Writing) {
        if (unsaved.isEmpty()) knowledge.remove(device) else knowledge[device] = unsaved
        // One piece with a pairing link in it must not cost the others.
        val kept = unsaved.filterValues { !holdsPairingLink(it.text) && !holdsPairingLink(it.of?.text.orEmpty()) }
        writeClosed(KNOWLEDGE + device, kept.takeIf { it.isNotEmpty() }?.let(::encodeWriting))
    }

    private fun <T : Any> opened(key: String, decode: (String) -> T?): T? {
        val sealed = prefs.getString(key, null) ?: return null
        // The Keystore may fail just now and not the next time: the words stay for that.
        val text = runCatching { seal.open(sealed) }.getOrNull() ?: return null
        return decode(text).also { if (it == null) prefs.edit().remove(key).apply() }
    }

    private fun writeClosed(key: String, text: String?) {
        // A pairing link is never written anywhere, closed or not. Nor does the version before it come back.
        if (text == null || holdsPairingLink(text)) {
            prefs.edit().remove(key).apply()
            return
        }
        // Without the Keystore it is there until the app is closed, and never lies open on the phone.
        val sealed = runCatching { seal.close(text) }.getOrNull() ?: return
        prefs.edit().putString(key, sealed).apply()
    }

    // One atomic record keeps the selected computer and its address together.
    private fun computers(): Computers? {
        val text = prefs.getString(DESKTOP, null) ?: return Computers()
        return runCatching { Computers.decode(text) }.getOrNull()
    }

    fun loadDesktop(): SavedDesktop? = computers()?.selected

    fun notificationSelection(): String? = computers()?.selection

    fun savedComputers(): List<SavedDesktop> = computers()?.all.orEmpty()

    fun hasPairings(): Boolean = computers()?.all?.isNotEmpty() ?: true

    /** A late Hello can never reselect a computer after a switch or disconnect. */
    internal fun refreshDesktop(saved: SavedDesktop, updated: SavedDesktop): SavedDesktop? {
        val current = computers() ?: return null
        if (current.selected != saved || saved.address.device != updated.address.device) return null
        val next = current.select(updated)
        if (next.selected == saved) return saved
        return if (write(next)) next.selected else null
    }

    fun saveDesktop(desktop: SavedDesktop): Boolean {
        val current = computers() ?: return false
        return write(current.select(desktop))
    }

    private fun write(next: Computers): Boolean {
        val previous = prefs.getString(DESKTOP, null)
        if (prefs.edit().putString(DESKTOP, next.encode()).commit()) return true
        // Even a failed commit changes SharedPreferences in memory. Keep the old
        // selection for notification taps and any subsequent disconnect.
        prefs.edit().putString(DESKTOP, previous).apply()
        return false
    }

    fun deleteDesktop(): Boolean {
        val current = computers() ?: return false
        val removed = write(current.removeSelected())
        if (removed) current.active?.let {
            drafts.remove(it)
            moreFields.remove(it)
            agentWriting.remove(it)
            unsavedTasks.remove(it)
            saveMeeting(it, null)
            saveKnowledge(it, emptyMap())
        }
        return removed
    }

    fun loadPreferences(): Preferences = Preferences(
        appearance = runCatching { Appearance.valueOf(prefs.getString(APPEARANCE, null)!!) }.getOrDefault(Appearance.System),
        localOnly = prefs.getBoolean(LOCAL_ONLY, false),
        relayOnly = prefs.getBoolean(RELAY_ONLY, false),
        developer = prefs.getBoolean(DEVELOPER, false),
        keepConnected = prefs.getBoolean(KEEP_CONNECTED, false),
    )

    fun savePreferences(preferences: Preferences) {
        prefs.edit()
            .putString(APPEARANCE, preferences.appearance.name)
            .putBoolean(LOCAL_ONLY, preferences.localOnly)
            .putBoolean(RELAY_ONLY, preferences.relayOnly)
            .putBoolean(DEVELOPER, preferences.developer)
            .putBoolean(KEEP_CONNECTED, preferences.keepConnected)
            .remove(SCREENSHOTS)
            .apply()
    }

    /** Which of the computer's notifications this phone has shown, so none is shown twice. Null: never looked. */
    fun loadTold(): Map<String, Told>? = decodeTold(prefs.getString(TOLD, null))

    fun saveTold(told: Map<String, Told>?) {
        prefs.edit().apply { if (told == null) remove(TOLD) else putString(TOLD, encodeTold(told)) }.commit()
    }

    /** What Sovra said last in an empty chat, so the next one starts on something else. */
    internal val hints by lazy { HintTurns(SaidHint.decode(prefs.getString(HINT, null))) { prefs.edit().putString(HINT, it.encode()).apply() } }

    fun loadOnboarded(): Boolean = prefs.getBoolean(ONBOARDED, false)

    fun saveOnboarded() {
        prefs.edit().putBoolean(ONBOARDED, true).apply()
    }

    private companion object {
        const val PHONE_SECRET = "sovra.phone-secret.v1"
        const val DESKTOP = "sovra.desktop.v1"
        /** The computer it belongs to follows. */
        const val MEETING = "sovra.meeting.v1."
        const val KNOWLEDGE = "sovra.knowledge.v1."
        const val APPEARANCE = "sovra.appearance"
        const val LOCAL_ONLY = "sovra.local-only"
        const val RELAY_ONLY = "sovra.relay-only"
        const val DEVELOPER = "sovra.developer"
        const val KEEP_CONNECTED = "sovra.keep-connected"
        const val TOLD = "sovra.told.v1"
        /** No longer used: the phone never shows pictures of the computer. Removed on save. */
        const val SCREENSHOTS = "sovra.screenshots"
        const val ONBOARDED = "sovra.onboarded"
        const val HINT = "sovra.hint.v1"
    }
}
