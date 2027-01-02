@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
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
import kotlinx.coroutines.launch

private const val ALL = 0
private const val NEWEST = 0
private const val BEST = 1
private const val AZ = 2
/** Titres récents parmi lesquels sont cherchés les mieux notés. */
private const val POOL = 3000

private class Rows(val again: List<Resume>, val favs: List<Item>, val latest: List<Item>, val best: List<Item>)
private class BrowseData {
    var cats by mutableStateOf<List<Cat>>(emptyList())
    var cat by mutableStateOf<String?>(null)
    var genre by mutableStateOf<Genre?>(null)
    var sort by mutableIntStateOf(NEWEST)
    var folders by mutableStateOf(false)
    var rows by mutableStateOf<Rows?>(null)
    var pager by mutableStateOf<Pager?>(null)
    var rated by mutableStateOf<List<Pair<Item, Score?>>?>(null)
    var langs by mutableStateOf("")
    var tag = ""
    var rowsRev = -1
}

@Composable private fun cells() = GridCells.Adaptive(if (LocalTv.current) 112.dp else 150.dp)
@Composable private fun gap() = Arrangement.spacedBy(if (LocalTv.current) 14.dp else 16.dp)

@Composable
fun BrowseScreen(kind: Int) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val scope = rememberCoroutineScope()
    val d = kept("browse") { BrowseData() }
    val rev by Repo.rev.collectAsStateWithLifecycle()
    val user by Repo.userRev.collectAsStateWithLifecycle()
    val sync by Repo.syncing.collectAsStateWithLifecycle()
    val scores by Ratings.rev.collectAsStateWithLifecycle()
    val every = tr(R.string.all_languages)

    // Le tri par note n'est pas refait quand des notes arrivent : la grille bougerait sous la télécommande.
    LaunchedEffect(rev, d.cat, d.genre, d.sort) {
        val cats = Repo.io { cats(kind) }
        if (d.cat != null && cats.none { it.id == d.cat }) { d.cat = null; return@LaunchedEffect }
        d.cats = cats
        val all = Repo.io { allCats() }
        val groups = all.filter { !it.hidden }.map { Parse.group(it.cat.name) }.filter { it.isNotEmpty() }.distinct()
        d.langs = if (all.none { it.hidden }) every else groups.take(3).joinToString(" · ") + if (groups.size > 3) " +${groups.size - 3}" else ""
        if (all.none { it.hidden } && all.map { Parse.group(it.cat.name) }.distinct().size > 1 && Repo.askLanguages()) nav.push(Screen.Languages)
        val tag = "$rev/${d.cat}/${d.genre}/${d.sort}"
        if (d.tag == tag) return@LaunchedEffect
        val cat = d.cat
        val genre = d.genre
        if (genre == null) {
            val n = Repo.io { count(kind, cat) }
            d.rated = null; d.pager = Pager(n) { off, len -> Repo.io { page(kind, cat, off, len) } }
        } else {
            val ids = cats.filter { genre in Genres.of(it.name) }.map { it.id }
            if (ids.isEmpty()) { d.genre = null; return@LaunchedEffect }
            if (d.sort == BEST) {
                val l = Repo.io { pageIn(kind, ids, false, 0, POOL) }
                d.rated = Ratings.ranked(l); Ratings.fill(l)
            } else {
                val az = d.sort == AZ
                val n = Repo.io { countIn(kind, ids) }
                d.rated = null; d.pager = Pager(n) { off, len -> Repo.io { pageIn(kind, ids, az, off, len) } }
            }
        }
        d.tag = tag
    }
    LaunchedEffect(rev, user, scores / 20) {
        val wanted = if (kind == MOVIE) MOVIE else EPISODE
        val again = Repo.io { resumes() }.filter { it.play.kind == wanted }
        val (favs, latest) = Repo.io { favs(kind) to recent(kind, 24) }
        val pool = if (Ratings.key.isEmpty()) emptyList() else Repo.io { recent(kind, 600) }
        val best = settle(if (d.rowsRev == rev) d.rows?.best.orEmpty() else emptyList(), Ratings.best(pool, 24), 24)
        d.rowsRev = rev
        d.rows = Rows(again, favs, latest, best)
        if (tv && (entry.pending ?: entry.last) == "br:all" && again.size <= 8) entry.pending = if (again.isNotEmpty()) "br:0" else "c:all"
        Ratings.fill(pool)
    }
    val p = d.pager ?: return
    val genres = remember(d.cats) { d.cats.flatMap { Genres.of(it.name) }.toSet().sorted() }
    val home = d.genre == null && d.cat == null

    var asked by remember { mutableStateOf<Resume?>(null) }
    asked?.let { r ->
        DropDialog(r.play.title, { asked = null }) {
            asked = null
            scope.launch {
                Repo.drop(r.play)
                val rows = d.rows ?: return@launch
                val k = rows.again.indexOf(r)
                val left = rows.again - r
                d.rows = Rows(left, rows.favs, rows.latest, rows.best)
                entry.pending = if (left.isNotEmpty()) "br:${k.coerceIn(0, minOf(left.size, 8) - 1)}" else "c:all"
            }
        }
    }

    @Composable
    fun chips(content: LazyListScope.() -> Unit) =
        SafeRow(contentPadding = PaddingValues(horizontal = side(), vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    Column(Modifier.fillMaxSize().padding(top = topPad())) {
        chips {
            item("all") { Chip(tr(R.string.all), home, "c:all") { d.genre = null; d.cat = null; d.folders = false } }
            items(genres.size, { "g" + genres[it].name }) { k -> val g = genres[k]; Chip(tr(g.label), d.genre == g, "c:g${g.name}") { d.genre = g; d.cat = null; d.folders = false } }
            item("folders") { Chip(tr(R.string.categories), d.folders || d.cat != null, "c:folders") { d.folders = !d.folders } }
        }
        if (d.folders) chips {
            val c = d.cats
            items(c.size, { c[it].id }) { k -> Chip(c[k].label, d.cat == c[k].id, "c:${c[k].id}") { d.cat = c[k].id; d.genre = null } }
            item("pick") { Chip(tr(R.string.pick_categories), false, "c:pick") { nav.push(Screen.Filter) } }
        }
        chips {
            if (d.genre != null) {
                listOf(NEWEST to R.string.sort_new, BEST to R.string.sort_best, AZ to R.string.sort_az).forEach { (s, name) ->
                    if (s != BEST || Ratings.key.isNotEmpty()) item("s$s") { Chip(tr(name), d.sort == s, "c:s$s") { d.sort = s } }
                }
            }
            item("lang") { Chip(tr(R.string.languages_is, d.langs), false, "c:lang") { nav.push(Screen.Languages) } }
            item("find") { Chip(tr(R.string.find), false, "c:find") { nav.push(Screen.Search(kind)) } }
        }
        val rated = d.rated
        val count = rated?.size ?: p.count
        if (count == 0) Message(if (sync != null) tr(R.string.loading) else tr(R.string.nothing_here), sync ?: tr(R.string.browse_empty))
        else key(d.cat, d.genre, d.sort) {
            LazyVerticalGrid(cells(), Modifier.fillMaxSize(), rememberLazyGridState(), PaddingValues(side(), 10.dp, side(), 40.dp), horizontalArrangement = gap(), verticalArrangement = gap()) {
                val rows = d.rows
                if (home && rows != null) {
                    if (rows.again.isNotEmpty()) row("again", R.string.resume) {
                        val shown = rows.again.take(8)
                        itemsIndexed(shown, { _, r -> r.play.id }) { k, r -> ResumeCard(r, "br:$k", if (tv) 170.dp else 250.dp, {}, { asked = r }) { scope.launch { nav.push(resumeScreen(r)) } } }
                        if (rows.again.size > shown.size) item("all") { MoreCard(rows.again.size, "br:all", if (tv) 170.dp else 250.dp) { nav.push(Screen.Resumes(if (kind == MOVIE) MOVIE else EPISODE)) } }
                    }
                    listOf(Triple("favs", R.string.my_list, rows.favs), Triple("new", if (kind == MOVIE) R.string.recent_movies else R.string.recent_series, rows.latest),
                        Triple("best", if (kind == MOVIE) R.string.top_movies else R.string.top_series, rows.best)).forEach { (tag, title, l) ->
                        if (l.isNotEmpty()) row(tag, title) {
                            itemsIndexed(l, { _, i -> i.id }) { k, i -> Poster(i, "$tag:$k", Modifier.width(if (tv) 112.dp else 150.dp)) { nav.open(i) } }
                        }
                    }
                    item("every", { GridItemSpan(maxLineSpan) }) { T(tr(if (kind == MOVIE) R.string.every_movie else R.string.every_series), if (tv) 15.sp else 20.sp, weight = FontWeight.SemiBold) }
                }
                items(count, contentType = { 0 }) { k ->
                    val r = rated?.get(k)
                    val i = if (rated != null) r?.first else p.item(k)
                    Poster(i, "g:$k", Modifier.fillMaxWidth(), note = r?.second?.imdb.orEmpty()) { i?.let(nav::open) }
                }
            }
        }
    }
}

/** Une rangée horizontale sur toute la largeur de la grille. */
private fun LazyGridScope.row(tag: String, title: Int, content: LazyListScope.() -> Unit) = item(tag, { GridItemSpan(maxLineSpan) }) {
    Column {
        T(tr(title), if (LocalTv.current) 15.sp else 20.sp, weight = FontWeight.SemiBold, lines = 1)
        SafeRow(contentPadding = PaddingValues(4.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = content)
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
