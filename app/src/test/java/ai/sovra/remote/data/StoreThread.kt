package ai.sovra.remote.data

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.ExternalResource

/**
 * The app's own arrangement: everything a store does happens on one thread. [scope] ends with
 * the test, and a test that leaves work going after that fails itself. Without this the work
 * comes back when the thread is gone, and the next class to use `runTest` fails in its place.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class StoreThread : ExternalResource() {
    private val lifetime = SupervisorJob()
    private val thread = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val late = CopyOnWriteArrayList<Throwable>()

    @Volatile private var over = false

    val scope: CoroutineScope get() = CoroutineScope(lifetime + Dispatchers.Main.immediate)

    override fun before() = Dispatchers.setMain(object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (over) late += IllegalStateException("Still going after the test: $context")
            thread.dispatch(context, block)
        }
    })

    override fun after() {
        runBlocking { lifetime.cancelAndJoin() }
        over = true
        Thread.sleep(LATE_MS)
        Dispatchers.resetMain()
        thread.close()
        late.firstOrNull()?.let { throw it }
    }

    private companion object {
        /** Long enough for an answer of the test computer that was on its way. */
        const val LATE_MS = 100L
    }
}
