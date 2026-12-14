package ai.sovra.remote.ui

import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class WebsiteResultTest {
    @Test
    fun openingAWebsiteServesItsPageAndCompanionScriptAtTheBrowserAddress() = runBlocking {
        val page = """{"files":{"index.html":"<button>Count</button><script src='js/add%20one.js'></script>","js/add one.js":"document.querySelector('button').onclick=()=>document.body.textContent=1"}}"""
        val address = CompletableDeferred<String>()
        val server = launch(Dispatchers.IO) { serveWebsite(page, true) { address.complete(it) } }
        try {
            val url = URI(address.await())
            fun get(path: String): Pair<Int, String> {
                val connection = url.resolve(path).toURL().openConnection() as HttpURLConnection
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                return try {
                    val code = connection.responseCode
                    code to if (code == 200) connection.inputStream.bufferedReader().use { it.readText() } else ""
                } finally { connection.disconnect() }
            }
            assertEquals(200 to "<button>Count</button><script src='js/add%20one.js'></script>", get("index.html"))
            assertEquals(200 to "document.querySelector('button').onclick=()=>document.body.textContent=1", get("js/add%20one.js"))
            assertEquals(404 to "", get("/index.html"))
        } finally { server.cancelAndJoin() }
    }
}
