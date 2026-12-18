package ai.sovra.remote.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Opens something at most once at a time. The screen and the service that stays connected can
 * both ask for the connection at launch; two open ones would share this phone's key, and the
 * one nobody holds would keep taking the other's answers.
 */
class OnlyOne<T : Any>(private val open: suspend () -> T) {
    private val lock = Mutex()
    var current: T? = null
        private set

    suspend fun get(): T = lock.withLock { current ?: open().also { current = it } }

    /** Let go of it, for the caller to close. One that is still opening is waited for. */
    suspend fun take(): T? = lock.withLock { current.also { current = null } }
}
