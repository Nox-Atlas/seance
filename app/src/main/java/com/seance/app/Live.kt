@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val FAV = "#fav"
private val HM = SimpleDateFormat("HH:mm", Locale.ROOT)

private class LiveData {
    var cats by mutableStateOf<List<Cat>>(emptyList())
    var cat by mutableStateOf<String?>(null)
    var pager by mutableStateOf<Pager?>(null)
    var cur by mutableStateOf<Item?>(null)
    var idx by mutableIntStateOf(-1)
    var pick by mutableStateOf(false)
    var near by mutableStateOf<List<String>>(emptyList())
    /** Après un choix de catégorie, la sélection va sur sa première chaîne. */
    var jump = false
}

@Composable
fun LiveScreen(initial: Item?) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("live") { LiveData().apply { if (initial == null) cat = Repo.lastCat() } }
    val rev by Repo.rev.collectAsStateWithLifecycle()
    val user by Repo.userRev.collectAsStateWithLifecycle()
    val sync by Repo.syncing.collectAsStateWithLifecycle()
    val e = rememberEngine()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var osd by remember { mutableIntStateOf(0) }
    var osdOn by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var fav by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    val chips = rememberLazyListState()
    var from by remember { mutableStateOf<String?>(null) }
    val zapJob = remember { arrayOfNulls<Job>(1) }

    LaunchedEffect(rev, d.cat, if (d.cat == FAV) user else 0) {
        // Ouverte depuis l'accueil ou la recherche : on se place dans la catégorie de la chaîne pour zapper parmi ses voisines.
        if (initial != null && d.cur == null && initial.cat.isNotEmpty() && d.cat != initial.cat) { d.cat = initial.cat; return@LaunchedEffect }
        d.cats = Repo.io { cats(LIVE) }
        d.near = Repo.nearCats()
        if (d.cat != null && d.cat != FAV && d.cat != initial?.cat && d.cats.none { it.id == d.cat }) { d.cat = null; return@LaunchedEffect }
        val cat = d.cat
        d.pager = if (cat == FAV) Repo.io { favs(LIVE) }.let { l -> Pager(l.size) { o, n -> l.drop(o).take(n) } }
        else Pager(Repo.io { count(LIVE, cat) }) { o, n -> Repo.io { page(LIVE, cat, o, n) } }
        val at = d.cur ?: initial
        d.idx = if (at == null) -1 else if (cat == FAV) Repo.io { favs(LIVE) }.indexOfFirst { it.id == at.id } else if (cat == null || cat == at.cat) Repo.io { rank(at, cat) } else -1
        if (initial != null && d.cur == null) {
            d.cur = initial; nav.full = true
        }
        else if (d.jump) {
            d.jump = false
            val p = d.pager!!; var k = 0; while (k < minOf(p.count, 30) && p.fetch(k)?.isTitle == true) k++
            list.scrollToItem(0); chips.scrollToItem(0)
            entry.pending = if (p.count > 0) "ch:$k" else "c:cat"
        }
        else if (d.cur == null) { val p = d.pager!!; var k = 0; while (k < minOf(p.count, 30) && p.fetch(k)?.isTitle == true) k++; entry.default("ch:$k") }
    }
    LaunchedEffect(d.cur) {
        val c = d.cur ?: return@LaunchedEffect
        fav = Repo.io { isFav(LIVE, c.id) }
        delay(if (nav.full) 250 else 0) // Zap rapide : n'ouvre que la chaîne où l'on s'arrête
        e.open(Repo.liveUrls(c), true)
        delay(10_000)
        Repo.seen(c)
    }
    LaunchedEffect(osd, nav.full) { if (nav.full) { osdOn = true; delay(4000); osdOn = false } }
    fun zap(by: Int) {
        val p = d.pager ?: return
        if (p.count == 0) return
        zapJob[0]?.cancel()
        zapJob[0] = scope.launch {
            var n = 0
            do {
                d.idx = if (d.idx < 0) 0 else (d.idx + by + p.count) % p.count
                val c = p.fetch(d.idx) ?: break
                if (!c.isTitle) { d.cur = c; break }
            } while (++n < 50)
            osd++
        }
    }
    fun choose(id: String?) {
        d.pick = false
        if (id != null && id != FAV) Repo.useCat(id)
        if (id == d.cat) entry.pending = "c:cat" else { d.jump = true; d.cat = id }
    }
    fun leaveFull() {
        nav.full = false
        val k = d.idx.coerceAtLeast(0)
        entry.pending = "ch:$k"
        scope.launch { list.scrollToItem((k - 2).coerceAtLeast(0)) }
    }
    BackHandler(d.pick && !nav.full) { d.pick = false; entry.pending = "c:cat" }
    BackHandler(nav.full) { if (menu) menu = false else leaveFull() }
    DisposableEffect(Unit) { onDispose { nav.full = false } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 700.dp
        val top = topPad()
        val listW = if (tv) 330.dp else 400.dp
        val pw = if (wide) min(maxWidth - listW - side(), (maxHeight - top - (if (tv) 130.dp else 190.dp)) * 16f / 9f) else maxWidth
        val ph = pw * 9f / 16f
        val p = d.pager
        val ahead = keyAhead(); val behind = keyBehind()
        if (!nav.full && p != null && !d.pick) {
            Column(Modifier.padding(top = if (wide) top else top + ph).then(if (wide) Modifier.width(listW) else Modifier.fillMaxWidth()).fillMaxHeight()) {
                LazyRow(Modifier.focusRestorer(), chips, contentPadding = PaddingValues(start = if (tv) side() else 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val name = when (d.cat) { null -> tr(R.string.every_channel); FAV -> tr(R.string.favourites); else -> d.cats.firstOrNull { it.id == d.cat }?.label.orEmpty() }
                    item("cat") { Chip("$name  ▾", true, "c:cat") { d.pick = true } }
                    item("find") { Chip(tr(R.string.find), false, "c:find") { nav.push(Screen.Search(LIVE)) } }
                    if (d.cat != FAV) item("fav") { Chip(tr(R.string.favourites), false, "c:fav") { choose(FAV) } }
                    val used = d.near.filter { it != d.cat }.mapNotNull { u -> d.cats.firstOrNull { it.id == u } }.take(6)
                    items(used.size, { "u" + used[it].id }) { k -> Chip(used[k].label, false, "c:u$k") { choose(used[k].id) } }
                }
                if (p.count == 0) T(sync ?: if (d.cat == FAV) tr(R.string.fav_empty) else tr(R.string.no_channels), 15.sp, Sub, modifier = Modifier.padding(24.dp))
                LazyColumn(Modifier.fillMaxSize().onPreviewKeyEvent { k ->
                    // Le cœur n'est pas à hauteur de la ligne : sans cela, la touche droite part vers le menu.
                    if (!tv || k.key != ahead) false else { if (k.type == KeyEventType.KeyDown && d.cur != null) { from = entry.last; entry.pending = "fav" }; true }
                }, list, PaddingValues(start = if (tv) side() - 8.dp else 12.dp, end = 12.dp, top = 6.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(p.count, contentType = { 0 }) { k ->
                        val c = p.item(k)
                        if (c?.isTitle == true) { T(c.titleText(), if (tv) 13.sp else 16.sp, Sub, FontWeight.Bold, 1, Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp)); return@items }
                        ChannelRow(c, c != null && c.id == d.cur?.id, "ch:$k") {
                            if (c != null) { d.idx = k; if (c.id == d.cur?.id) { osd++; nav.full = true } else d.cur = c }
                        }
                    }
                }
            }
            if (wide) Column(Modifier.offset(listW, top + ph + 14.dp).width(pw).onPreviewKeyEvent { k ->
                if (!tv || k.key != behind || from == null || p == null || p.count == 0) false else { if (k.type == KeyEventType.KeyDown) entry.pending = "ch:${(from!!.substringAfter(':').toIntOrNull() ?: 0).coerceAtMost(p.count - 1)}"; true }
            }, Arrangement.spacedBy(6.dp)) { d.cur?.let { NowPanel(it, fav) { scope.launch { fav = Repo.toggleFav(it) } } } }
        }
        val screen = if (nav.full) Modifier.fillMaxSize() else Modifier.offset(if (wide) listW else 0.dp, top).size(pw, ph).clip(RoundedCornerShape(if (wide) 12.dp else 0.dp))
        val fr = remember { FocusRequester() }
        LaunchedEffect(nav.full, menu, e.error) { if (tv && nav.full && !menu && e.error == null) { withFrameNanos { }; runCatching { fr.requestFocus() } } }
        Box(
            screen.background(Color.Black)
                .then(if (!nav.full) Modifier else Modifier.focusRequester(fr).onPreviewKeyEvent { k ->
                    if (menu) return@onPreviewKeyEvent false
                    val z = when (k.key) { Key.DirectionUp, Key.ChannelUp -> 1; Key.DirectionDown, Key.ChannelDown -> -1; else -> 0 }
                    when {
                        z != 0 -> { if (k.type == KeyEventType.KeyDown) zap(z); true }
                        e.error != null -> false
                        k.key == Key.DirectionCenter || k.key == Key.Enter -> { if (k.type == KeyEventType.KeyDown) armed = true else if (armed) { armed = false; leaveFull() }; true }
                        k.key == Key.DirectionRight || k.key == Key.DirectionLeft -> { if (k.type == KeyEventType.KeyDown) osd++; true }
                        k.key == Key.Menu -> { if (k.type == KeyEventType.KeyDown) menu = true; true }
                        else -> false
                    }
                }.focusable())
                .pointerInput(Unit) { detectTapGestures { if (d.cur != null) { if (!nav.full) nav.full = true else if (osdOn) osdOn = false else osd++ } } },
        ) {
            if (d.cur == null) T(tr(R.string.pick_channel), 16.sp, Sub, modifier = Modifier.align(Alignment.Center))
            else {
                Surface(e, Modifier.fillMaxSize())
                if (e.error != null) { if (nav.full) Failure(e.error!!, { e.retry() }) { leaveFull() } else Box(Modifier.fillMaxSize().background(Bg).padding(20.dp), Alignment.Center) { T(e.error!!, 15.sp) } }
                else if (e.loading) CircularProgressIndicator(Modifier.align(Alignment.Center), Accent)
            }
            if (nav.full && (osdOn || e.loading) && !menu) d.cur?.let { c ->
                if (!tv) Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween) {
                    RoundBtn(Icons.AutoMirrored.Rounded.ArrowBack, tr(R.string.back_to_list)) { leaveFull() }
                    RoundBtn(Ico.Subtitles, tr(R.string.audio_subtitles)) { menu = true }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xCC141112)).padding(side(), 18.dp), Arrangement.spacedBy(6.dp)) { NowPanel(c, fav, null); if (!e.loading && e.quality.isNotEmpty()) T(e.quality, if (tv) 12.sp else 14.sp, Sub, lines = 1) }
            }
            if (menu) TrackMenu(e) { menu = false }
        }
        if (d.pick && !nav.full) CatPicker(d.cats, d.near, d.cat, wide, { nav.push(Screen.Filter) }, ::choose)
    }
}

/** Programme d'une chaîne ; attend que le défilement se pose avant d'interroger le serveur. */
@Composable
private fun programme(c: Item?, wait: Long): List<Prog> {
    var l by remember(c?.id) { mutableStateOf(c?.let { Repo.cachedEpg(it) }.orEmpty()) }
    LaunchedEffect(c?.id) { if (c != null) { delay(wait); while (true) { l = Repo.epg(c); delay(((l.firstOrNull()?.end ?: 0) - System.currentTimeMillis()).coerceIn(60_000, 3_600_000)) } } }
    return l
}
private fun Prog.done() = ((System.currentTimeMillis() - start).toFloat() / (end - start).coerceAtLeast(1)).coerceIn(0f, 1f)

@Composable
private fun ChannelRow(c: Item?, on: Boolean, key: String, onClick: () -> Unit) {
    val tv = LocalTv.current
    val now = programme(c, 700).firstOrNull()?.takeIf { it.start <= System.currentTimeMillis() }
    Row(Modifier.fillMaxWidth().height(if (tv) 58.dp else 78.dp).press(key, 10.dp, 1.02f, onClick = onClick).background(if (on) Surf else Color.Transparent).padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Art(c?.icon.orEmpty(), "", Modifier.fillMaxHeight().aspectRatio(16f / 10f).clip(RoundedCornerShape(6.dp)), ContentScale.Fit)
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            T(c?.name.orEmpty(), if (tv) 14.sp else 16.sp, weight = FontWeight.SemiBold, lines = 1)
            if (now != null) { T(now.title, if (tv) 12.sp else 14.sp, Sub, lines = 1); Bar(now.done()) }
        }
    }
}

@Composable
private fun NowPanel(c: Item, fav: Boolean, onFav: (() -> Unit)?) {
    val tv = LocalTv.current
    val l = programme(c, 200)
    val now = l.firstOrNull()?.takeIf { it.start <= System.currentTimeMillis() }
    val next = l.filter { it.start > System.currentTimeMillis() }.take(if (onFav == null) 1 else if (tv) 2 else 5)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            T(now?.title ?: c.name, if (tv) 19.sp else 26.sp, weight = FontWeight.Bold, lines = 1)
            T(if (now != null) tr(R.string.from_to, c.name, HM.format(Date(now.start)), HM.format(Date(now.end))) else if (next.isEmpty()) tr(R.string.no_programme) else tr(R.string.up_next), if (tv) 12.sp else 15.sp, Sub, lines = 1)
        }
        if (onFav != null) RoundBtn(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) tr(R.string.fav_remove) else tr(R.string.fav_add), "fav", onFav)
    }
    if (now != null) { Bar(now.done()); if (now.desc.isNotEmpty() && onFav != null) T(now.desc, if (tv) 12.sp else 15.sp, lines = 2) }
    next.forEach { n -> T("${HM.format(Date(n.start))}  ${n.title}", if (tv) 12.sp else 15.sp, Sub, lines = 1) }
}
