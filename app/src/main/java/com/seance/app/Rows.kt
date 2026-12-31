@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.seance.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.unit.dp

/**
 * Rangée qui se souvient de la carte ciblée. Toute rangée de l'app doit passer par ici : focusRestorer retient la carte
 * elle-même, puis la libère une seconde fois quand elle a disparu entre-temps, ce qui ferme l'app.
 */
@Composable
fun SafeRow(
    modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, content: LazyListScope.() -> Unit,
) = LazyRow(modifier.focusRestorer(), state, contentPadding, horizontalArrangement = horizontalArrangement) { SafeItems(this).content() }

private class SafeItems(private val list: LazyListScope) : LazyListScope {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) =
        list.item(key, contentType) { SafePin { content() } }
    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) =
        list.items(count, key, contentType) { i -> SafePin { itemContent(i) } }
    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) = item(key, contentType, content)
}

/** Une carte retirée est déjà libérée par la liste : la libération suivante est ignorée. */
@Composable
private fun SafePin(content: @Composable () -> Unit) {
    val up = LocalPinnableContainer.current
    CompositionLocalProvider(LocalPinnableContainer provides remember(up) {
        up?.let {
            object : PinnableContainer {
                override fun pin(): PinnableContainer.PinnedHandle {
                    val h = it.pin()
                    var held = true
                    return PinnableContainer.PinnedHandle { if (held) { held = false; runCatching { h.release() } } }
                }
            }
        }
    }, content = content)
}
