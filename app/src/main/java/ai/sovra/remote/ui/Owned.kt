/*
 * What a page keeps that belongs to somebody: the boxes of a part for a session, how far a step was read. The
 * message, the answers and the folders are in `store.drafts`, where those of another session stay too.
 */
package ai.sovra.remote.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable

/**
 * `rememberSaveable(owner)` starts anew for another [owner] only while the page stands. When the page comes back,
 * it hands out what is saved in its place, whoever has that place by then. Here that must be the same owner.
 */
@Composable
internal fun <T> rememberOwned(owner: String?, first: () -> T): MutableState<T> =
    rememberSaveable(owner, saver = ownedBy(owner, { it.value }, { mutableStateOf(it) })) { mutableStateOf(first()) }

/** Who owns what is typed in the box of that [label] while [session] is open. Its `target` would change with every connection. */
internal fun boxOf(session: String?, label: String?) = "$session|$label"

/** Saves the owner beside the value. What belongs to another one is not brought back. */
internal fun <S, V> ownedBy(owner: String?, save: (S) -> V, restore: (V) -> S) = Saver<S, ArrayList<Any?>>(
    save = { arrayListOf(owner, save(it)) },
    restore = { (whose, value) ->
        @Suppress("UNCHECKED_CAST")
        if (whose == owner) restore(value as V) else null
    },
)
