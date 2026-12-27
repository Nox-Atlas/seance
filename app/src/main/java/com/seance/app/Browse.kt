@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

private class BrowseData {
    var cats by mutableStateOf<List<Cat>?>(null)
    var cat by mutableStateOf<String?>(null)
    var pager by mutableStateOf<Pager?>(null)
    var tag = ""
}

@Composable private fun cells() = GridCells.Adaptive(if (LocalTv.current) 112.dp else 150.dp)
@Composable private fun gap() = Arrangement.spacedBy(if (LocalTv.current) 14.dp else 16.dp)

@Composable
fun BrowseScreen(kind: Int) {
    val nav = LocalNav.current
    val d = kept("browse") { BrowseData() }
    val rev by Repo.rev.collectAsStateWithLifecycle()
    val sync by Repo.syncing.collectAsStateWithLifecycle()
    LaunchedEffect(rev, d.cat) {
        val tag = "$rev/${d.cat}"
        if (d.tag == tag) return@LaunchedEffect
        if (d.cat != null && Repo.io { cats(kind) }.none { it.id == d.cat }) { d.cat = null; return@LaunchedEffect }
        val cat = d.cat
        val (c, n) = Repo.io { cats(kind) to count(kind, cat) }
        d.cats = c; d.pager = Pager(n) { off, len -> Repo.io { page(kind, cat, off, len) } }; d.tag = tag
    }
    val p = d.pager ?: return
    Column(Modifier.fillMaxSize().padding(top = topPad())) {
        LazyRow(Modifier.focusRestorer(), rememberLazyListState(), PaddingValues(horizontal = side(), vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item("all") { Chip(tr(R.string.all), d.cat == null, "c:all") { d.cat = null } }
            item("find") { Chip(tr(R.string.find), false, "c:find") { nav.push(Screen.Search(kind)) } }
            item("pick") { Chip(tr(R.string.pick_categories), false, "c:pick") { nav.push(Screen.Filter) } }
            val c = d.cats.orEmpty()
            items(c.size, { c[it].id }) { k -> Chip(c[k].label, d.cat == c[k].id, "c:${c[k].id}") { d.cat = c[k].id } }
        }
        if (p.count == 0) Message(if (sync != null) tr(R.string.loading) else tr(R.string.nothing_here), sync ?: tr(R.string.browse_empty))
        else key(d.cat) {
            LazyVerticalGrid(cells(), Modifier.fillMaxSize(), rememberLazyGridState(), PaddingValues(side(), 10.dp, side(), 40.dp), horizontalArrangement = gap(), verticalArrangement = gap()) {
                items(p.count, contentType = { 0 }) { k -> val i = p.item(k); Poster(i, "g:$k", Modifier.fillMaxWidth()) { i?.let(nav::open) } }
            }
        }
    }
}

private fun LazyGridScope.section(title: String, l: List<Item>, tag: String, open: (Item) -> Unit) {
    if (l.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }) { T(title, 18.sp, weight = FontWeight.SemiBold) }
    items(l.size, { "$tag${l[it].id}" }) { k ->
        if (l[k].kind == LIVE) ChannelTile(l[k], "$tag$k") { open(l[k]) } else Poster(l[k], "$tag$k", Modifier.fillMaxWidth()) { open(l[k]) }
    }
}

@Composable
fun ChannelTile(i: Item, key: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(modifier) {
    Art(i.icon, i.name, Modifier.fillMaxWidth().aspectRatio(16f / 9f).press(key, onClick = onClick), androidx.compose.ui.layout.ContentScale.Fit)
    T(i.name, 14.sp, lines = 1, modifier = Modifier.padding(top = 6.dp))
}

@Composable
fun MineScreen() {
    val nav = LocalNav.current
    val user by Repo.userRev.collectAsStateWithLifecycle()
    var l by kept("mine") { mutableStateOf<List<List<Item>>?>(null) }
    LaunchedEffect(user) { l = Repo.io { listOf(favs(LIVE), favs(MOVIE), favs(SERIES)) } }
    val v = l ?: return
    if (v.all { it.isEmpty() }) return Message(tr(R.string.list_empty), tr(R.string.list_empty_text))
    // Sur TV la grille commence sous le menu : superposée, la touche bas ne l'atteint pas.
    val under = if (LocalTv.current) topPad() else 0.dp
    LazyVerticalGrid(cells(), Modifier.fillMaxSize().padding(top = under), rememberLazyGridState(), PaddingValues(side(), topPad() - under + 6.dp, side(), 40.dp), horizontalArrangement = gap(), verticalArrangement = gap()) {
        section(tr(R.string.channels), v[0], "l", nav::open); section(tr(R.string.movies), v[1], "m", nav::open); section(tr(R.string.series), v[2], "s", nav::open)
    }
}

private const val MAX = 120

/** Recherche dans un seul rayon à la fois ; les boutons indiquent ce que les autres contiennent. */
@Composable
fun SearchScreen(first: Int, back: Boolean = false) {
    val nav = LocalNav.current
    val entry = LocalEntry.current
    val kb = LocalSoftwareKeyboardController.current
    val fm = LocalFocusManager.current
    val tv = LocalTv.current
    val fr = remember { FocusRequester() }
    var kind by kept("kind") { mutableIntStateOf(first) }
    var text by kept("text") { mutableStateOf("") }
    var res by kept("res") { mutableStateOf<Pair<String, Map<Int, List<Item>>>?>(null) }
    LaunchedEffect(text) {
        val t = text.trim()
        if (t.length < 2) { res = null; return@LaunchedEffect }
        if (res?.first == t) return@LaunchedEffect
        delay(250)
        res = t to Repo.io { listOf(LIVE, MOVIE, SERIES).associateWith { search(t, it, MAX).filterNot { c -> c.isTitle } } }
    }
    val l = res?.second?.get(kind).orEmpty()
    Column(Modifier.fillMaxSize().padding(top = topPad()).imePadding()) {
        val hint = when (kind) { LIVE -> R.string.find_live; SERIES -> R.string.find_series; else -> R.string.find_movie }
        Row(Modifier.padding(horizontal = side()), Arrangement.spacedBy(16.dp), androidx.compose.ui.Alignment.CenterVertically) {
            if (back) Back()
            Field(text, { text = it }, tr(hint), Modifier.focusRequester(fr).weight(1f), action = ImeAction.Search) { kb?.hide(); if (tv) { if (l.isNotEmpty()) entry.pending = "f$kind:0" else fm.moveFocus(FocusDirection.Down) } }
        }
        if (tv || back) LaunchedEffect(Unit) { if (text.isEmpty()) { withFrameNanos { }; runCatching { fr.requestFocus() } } }
        Row(Modifier.padding(horizontal = side()).padding(top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
            listOf(LIVE to R.string.live, MOVIE to R.string.movies, SERIES to R.string.series).forEach { (k, name) ->
                val n = res?.second?.get(k)?.size
                Chip(tr(name) + if (n == null) "" else if (n >= MAX) "  $MAX+" else "  $n", kind == k, "k:$k") { kind = k }
            }
        }
        val r = res
        when {
            r == null -> Message(tr(R.string.search_what), tr(R.string.search_help))
            l.isEmpty() -> Message(tr(R.string.no_results), tr(R.string.no_match, r.first))
            else -> key(kind, r.first) {
                LazyVerticalGrid(cells(), Modifier.fillMaxSize(), rememberLazyGridState(), PaddingValues(side(), 14.dp, side(), 40.dp), horizontalArrangement = gap(), verticalArrangement = gap()) {
                    items(l.size, { l[it].id }) { k ->
                        if (kind == LIVE) ChannelTile(l[k], "f$kind:$k") { nav.open(l[k]) } else Poster(l[k], "f$kind:$k", Modifier.fillMaxWidth()) { nav.open(l[k]) }
                    }
                }
            }
        }
    }
}

/** Champ de saisie dont on peut sortir avec les flèches de la télécommande. */
@Composable
fun Field(value: String, set: (String) -> Unit, label: String, modifier: Modifier = Modifier, type: KeyboardType = KeyboardType.Text, secret: Boolean = false, action: ImeAction = ImeAction.Next, onDone: () -> Unit = {}) {
    val fm = LocalFocusManager.current
    OutlinedTextField(
        value, set, singleLine = true, label = { androidx.compose.material3.Text(label) },
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, type, action),
        keyboardActions = KeyboardActions(onNext = { fm.moveFocus(FocusDirection.Down) }, onDone = { onDone() }, onSearch = { onDone() }, onGo = { onDone() }),
        modifier = modifier.onPreviewKeyEvent {
            val dir = when (it.key) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; else -> null }
            if (dir == null) false else { if (it.type == KeyEventType.KeyDown) fm.moveFocus(dir); true }
        },
    )
}
