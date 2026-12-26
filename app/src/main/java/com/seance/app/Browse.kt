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
            item("all") { Chip("Tout", d.cat == null, "c:all") { d.cat = null } }
            item("pick") { Chip("Choisir les catégories", false, "c:pick") { nav.push(Screen.Filter) } }
            val c = d.cats.orEmpty()
            items(c.size, { c[it].id }) { k -> Chip(c[k].name, d.cat == c[k].id, "c:${c[k].id}") { d.cat = c[k].id } }
        }
        if (p.count == 0) Message(if (sync != null) "Chargement" else "Rien ici", sync ?: "Aucune catégorie n'est cochée, ou ton abonnement ne propose rien ici.")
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
    if (v.all { it.isEmpty() }) return Message("Ta liste est vide", "Ajoute un film ou une série avec le bouton Ma liste de sa fiche, une chaîne avec le cœur du direct.")
    // Sur TV la grille commence sous le menu : superposée, la touche bas ne l'atteint pas.
    val under = if (LocalTv.current) topPad() else 0.dp
    LazyVerticalGrid(cells(), Modifier.fillMaxSize().padding(top = under), rememberLazyGridState(), PaddingValues(side(), topPad() - under + 6.dp, side(), 40.dp), horizontalArrangement = gap(), verticalArrangement = gap()) {
        section("Chaînes", v[0], "l", nav::open); section("Films", v[1], "m", nav::open); section("Séries", v[2], "s", nav::open)
    }
}

@Composable
fun SearchScreen() {
    val nav = LocalNav.current
    val kb = LocalSoftwareKeyboardController.current
    val fm = LocalFocusManager.current
    val tv = LocalTv.current
    val fr = remember { FocusRequester() }
    var text by kept("text") { mutableStateOf("") }
    var res by kept("res") { mutableStateOf<Pair<String, List<List<Item>>>?>(null) }
    LaunchedEffect(text) {
        val t = text.trim()
        if (t.length < 2) { res = null; return@LaunchedEffect }
        if (res?.first == t) return@LaunchedEffect
        delay(250)
        res = t to Repo.io { listOf(search(t, LIVE, 60), search(t, MOVIE, 60), search(t, SERIES, 60)) }
    }
    Column(Modifier.fillMaxSize().padding(top = topPad()).imePadding()) {
        Field(text, { text = it }, "Chaîne, film ou série", Modifier.focusRequester(fr).padding(horizontal = side()).fillMaxWidth(), action = ImeAction.Search) { kb?.hide(); if (tv) fm.moveFocus(FocusDirection.Down) }
        if (tv) LaunchedEffect(Unit) { if (text.isEmpty()) { withFrameNanos { }; runCatching { fr.requestFocus() } } }
        val r = res
        when {
            r == null -> Message("Que veux-tu regarder ?", "Deux lettres suffisent. Les accents ne comptent pas.")
            r.second.all { it.isEmpty() } -> Message("Aucun résultat", "Rien ne correspond à « ${r.first} » dans ton catalogue.")
            else -> LazyVerticalGrid(cells(), Modifier.fillMaxSize(), rememberLazyGridState(), PaddingValues(side(), 14.dp, side(), 40.dp), horizontalArrangement = gap(), verticalArrangement = gap()) {
                listOf(Triple("Films", r.second[1], "m"), Triple("Séries", r.second[2], "s"), Triple("Chaînes", r.second[0], "l"))
                    .sortedBy { (_, l, _) -> if (l.firstOrNull()?.let { Parse.whole(it.name, r.first) } == true) 0 else 1 }
                    .forEach { (title, l, tag) -> section(title, l, tag, nav::open) }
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
