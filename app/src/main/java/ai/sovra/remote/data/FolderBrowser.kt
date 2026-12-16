/*
 * Walking through the computer's folders. Holds no Android types, so it is tested against the
 * in-memory desktop. A folder that cannot be opened leaves the person where they were, with
 * the computer's own words for why.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.FolderListing
import ai.sovra.remote.protocol.Outcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class FoldersState(
    /** The last folder that could be read. */
    val listing: FolderListing? = null,
    val loading: Boolean = false,
    val problem: String? = null,
    /** The computer's Sovra cannot show its folders. */
    val tooOld: Boolean = false,
)

class FolderBrowser(private val read: suspend (String?) -> Outcome<FolderListing>) {
    private val _state = MutableStateFlow(FoldersState())
    val state: StateFlow<FoldersState> = _state

    private var wanted: String? = null
    private var asks = 0

    /** @param path one the computer gave, or null for its own starting place. */
    suspend fun open(path: String?) {
        wanted = path
        asks += 1
        val ask = asks
        _state.update { it.copy(loading = true, problem = null, tooOld = false) }
        val result = read(path)
        if (ask != asks) return // another folder was chosen meanwhile
        _state.update {
            when (result) {
                is Outcome.Ok -> FoldersState(result.value)
                // Once it has shown a folder, the same answer is about that one folder.
                is Outcome.Failed -> if (result.code == ErrorCode.InvalidRequest && it.listing == null) FoldersState(tooOld = true)
                else it.copy(loading = false, problem = result.message)
            }
        }
    }

    suspend fun retry() = open(wanted)
}
