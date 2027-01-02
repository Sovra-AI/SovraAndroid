package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * What was typed in Chat and Code and not sent, of every session, for when Android closes the app. It stands above
 * all screens. Android can close the app while Settings, another tab or another session is open, and then there is
 * no page with these words.
 */
@Composable
internal fun KeepUnsentWords(store: RemoteStore) {
    rememberSaveable(store, saver = listSaver<RemoteStore, String>(
        save = { it.wordsToSave() },
        restore = { saved -> store.also { it.shows(saved) } },
    )) { store.also { it.shows() } }
}
