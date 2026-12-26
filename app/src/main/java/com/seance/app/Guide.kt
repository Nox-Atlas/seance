@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val FAV = "#fav"
private const val HALF = 30 * 60_000L
private const val HOUR = 2 * HALF
private const val SPAN = 5 * HALF
private fun floor(t: Long) = t - Math.floorMod(t, HALF)
private fun hm(t: Long) = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(t))
private fun tonight(now: Long): Long = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 30); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

private class GuideData {
    var cats by mutableStateOf<List<Cat>?>(null)
    var cat by mutableStateOf<String?>(null)
    var rows by mutableStateOf<List<Item>?>(null)
    val progs = mutableStateMapOf<String, List<Prog>>()
    var t0 by mutableLongStateOf(0)
    var at by mutableLongStateOf(0)
    var row by mutableIntStateOf(0)
    var error by mutableStateOf<String?>(null)
    var tag = ""
    var rev = -1
    var back = false
    var gen by mutableIntStateOf(0)
    fun list(i: Item?) = i?.let { progs[it.epg.lowercase()] }.orEmpty()
    fun cur() = list(rows?.getOrNull(row)).firstOrNull { at >= it.start && at < it.end }
}

/** Grille du programme : chaînes en lignes, heures en colonnes. */
@Composable
fun GuideScreen() {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("guide") { GuideData() }
    val rev by Repo.rev.collectAsStateWithLifecycle()
    var tries by remember { mutableIntStateOf(0) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val min = floor(now)
    if (d.t0 < min) { d.t0 = min; if (d.at < now) d.at = now }

    LaunchedEffect(rev, tries) {
        if (d.rev == rev && d.cats != null) return@LaunchedEffect
        d.error = Repo.loadGuide()
        if (d.error != null) return@LaunchedEffect
        val c = Repo.io { guideCats() }
        val fav = Repo.io { guideRows(null) }
        d.cats = c; d.progs.clear(); d.gen++; d.tag = ""; d.rev = rev
        if (d.cat == null || d.cat != FAV && c.none { it.id == d.cat })
            d.cat = if (fav.isNotEmpty()) FAV else Repo.seenChannels().firstOrNull { s -> c.any { it.id == s.cat } }?.cat ?: c.firstOrNull()?.id ?: FAV
    }
    LaunchedEffect(d.cat, d.cats) {
        val cat = d.cat ?: return@LaunchedEffect
        if (d.cats == null || d.tag == cat) return@LaunchedEffect
        d.rows = Repo.io { guideRows(cat.takeIf { it != FAV }) }
        if (d.tag.isNotEmpty() || d.row >= d.rows!!.size) d.row = 0
        d.tag = cat
        if (d.rows!!.isNotEmpty()) entry.default("grid")
    }

    fun show(t: Long) { d.t0 = maxOf(floor(t), min); d.at = maxOf(t, now) }
    fun watch(i: Item) { d.back = true; nav.push(Screen.Root(Tab.Live, i)) }

    Column(Modifier.fillMaxSize().padding(top = topPad())) {
        val rows = d.rows
        if (d.error != null) { Message(tr(R.string.guide_failed), d.error!!) { Btn(tr(R.string.retry), key = "retry", primary = true) { tries++ } }; return@Column }
        if (d.cats == null || rows == null) { Message(tr(R.string.guide_loading), tr(R.string.guide_loading_text)) { CircularProgressIndicator(color = Accent) }; return@Column }
        val chips = rememberLazyListState()
        // La catégorie affichée reste visible dans la rangée, et la touche haut y ramène.
        LaunchedEffect(d.cats) { val k = d.cats!!.indexOfFirst { it.id == d.cat }; if (k >= 0) chips.scrollToItem(k + 2) }
        LazyRow(Modifier.focusRestorer(), chips, contentPadding = PaddingValues(horizontal = side(), vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Chip(tr(R.string.now), d.t0 == min, "g:now") { show(now) } }
            if (now < tonight(now)) item { Chip(tr(R.string.tonight), d.t0 == tonight(now), "g:eve") { show(tonight(now)) } }
            item { Spacer(Modifier.width(14.dp)) }
            item { Chip(tr(R.string.favourites), d.cat == FAV, "g:fav") { d.cat = FAV } }
            val c = d.cats!!
            items(c.size, { c[it].id }) { k -> Chip(c[k].label, d.cat == c[k].id, "g:${c[k].id}") { d.cat = c[k].id } }
        }
        if (rows.isEmpty()) {
            Message(tr(R.string.guide_empty), if (d.cats!!.isEmpty()) tr(R.string.guide_empty_all) else tr(R.string.guide_empty_fav))
            return@Column
        }
        val ch = rows.getOrNull(d.row)
        val p = d.cur()
        Row(Modifier.fillMaxWidth().height(if (tv) 84.dp else 104.dp).padding(horizontal = side(), vertical = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                T(p?.title ?: ch?.name.orEmpty(), if (tv) 18.sp else 22.sp, weight = FontWeight.Bold, lines = 1)
                T(if (p != null) tr(R.string.from_to, ch?.name.orEmpty(), hm(p.start), hm(p.end)) else tr(R.string.no_programme_at, hm(d.at)), if (tv) 12.sp else 15.sp, Sub, lines = 1)
                if (p != null && p.desc.isNotEmpty()) T(p.desc, if (tv) 12.sp else 15.sp, lines = 2)
            }
            if (!tv && ch != null) Btn(tr(R.string.watch), Icons.Rounded.PlayArrow, true) { watch(ch) }
        }
        val chW = if (tv) 170.dp else 200.dp
        val rowH = if (tv) 46.dp else 64.dp
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = side())) {
            val gridW = maxWidth - chW
            fun x(t: Long) = gridW * ((t - d.t0).toFloat() / SPAN)
            val pxMs = with(LocalDensity.current) { gridW.toPx() } / SPAN
            val state = rememberLazyListState()
            val fr = remember { FocusRequester() }
            var hot by remember { mutableStateOf(false) }
            val armed = remember { booleanArrayOf(false) }
            val visible = ((maxHeight - 26.dp) / rowH).toInt().coerceAtLeast(1)
            if (tv) {
                LaunchedEffect(entry.pending) { if (entry.pending == "grid") { withFrameNanos { }; runCatching { fr.requestFocus() } } }
                // Au retour d'une chaîne, le système replace la sélection dans le menu juste après l'affichage.
                LaunchedEffect(Unit) { if (d.back) { d.back = false; entry.pending = "grid"; var ok = 0; repeat(10) { delay(80); if (hot) { if (++ok == 3) return@LaunchedEffect } else { ok = 0; runCatching { fr.requestFocus() } } } } }
                LaunchedEffect(d.row, rows) { val f = state.firstVisibleItemIndex; if (d.row < f) state.scrollToItem(d.row) else if (d.row >= f + visible) state.scrollToItem(d.row - visible + 1) else if (state.firstVisibleItemScrollOffset > 0) state.scrollToItem(f) }
            } else LaunchedEffect(d.cat) { if (d.row == 0) state.scrollToItem(0) }

            val ahead = keyAhead(); val behind = keyBehind()
            // En arabe, le temps avance vers la gauche.
            val way = if (ahead == Key.DirectionLeft) -1 else 1
            fun side(by: Int) {
                val l = d.list(rows.getOrNull(d.row))
                val c = d.cur()
                val to = if (by > 0) l.firstOrNull { it.start >= (c?.end ?: (d.at + 1)) }?.start ?: (d.at + HALF)
                else l.lastOrNull { it.end <= (c?.start ?: d.at) }?.start ?: (d.at - HALF)
                val last = l.lastOrNull()?.end ?: (now + 24 * HOUR)
                if (by > 0 && to >= last) return
                d.at = maxOf(to, now)
                if (d.at < d.t0) d.t0 = maxOf(floor(d.at), min)
                else if (d.at >= d.t0 + SPAN - HALF) d.t0 = maxOf(floor(d.at) - HALF, min)
            }
            Box(
                Modifier.fillMaxSize().clipToBounds()
                    .then(if (!tv) Modifier.pointerInput(pxMs, way) { detectHorizontalDragGestures { c, dx -> c.consume(); d.t0 = (d.t0 - (way * dx / pxMs).toLong()).coerceIn(floor(System.currentTimeMillis()), System.currentTimeMillis() + 30 * HOUR) } }
                    else Modifier.focusRequester(fr).onFocusChanged { hot = it.isFocused; if (it.isFocused) entry.focused("grid") }.onKeyEvent { k ->
                        val down = k.type == KeyEventType.KeyDown
                        when (k.key) {
                            ahead -> { if (down) side(1); true }
                            behind -> { if (down) side(-1); true }
                            Key.DirectionDown -> { if (down && d.row < rows.lastIndex) d.row++; true }
                            Key.DirectionUp -> { if (down) { if (d.row > 0) d.row-- else entry.pending = if (d.cat == FAV) "g:fav" else "g:${d.cat}" }; true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (down) armed[0] = true else if (armed[0]) { armed[0] = false; rows.getOrNull(d.row)?.let(::watch) }; true }
                            else -> false
                        }
                    }.focusable()),
            ) {
                Column {
                    Box(Modifier.padding(start = chW).height(26.dp).fillMaxWidth().clipToBounds()) {
                        var t = floor(d.t0)
                        while (t < d.t0 + SPAN) { T(hm(t), if (tv) 12.sp else 14.sp, Sub, lines = 1, modifier = Modifier.offset(x(t) + 6.dp)); t += HALF }
                    }
                    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(bottom = if (tv) 0.dp else 32.dp)) {
                        items(rows.size, { rows[it].id }) { k ->
                            val i = rows[k]
                            val id = i.epg.lowercase()
                            LaunchedEffect(id, d.gen) { if (id !in d.progs) d.progs[id] = Repo.io { programme(id, System.currentTimeMillis()) } }
                            Row(Modifier.height(rowH).padding(vertical = 2.dp)) {
                                Row(Modifier.width(chW).fillMaxHeight().padding(end = 8.dp).pointerInput(i.id) { detectTapGestures { watch(i) } }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                    Art(i.icon, "", Modifier.fillMaxHeight().aspectRatio(1.3f).clip(RoundedCornerShape(5.dp)), ContentScale.Fit)
                                    T(i.name, if (tv) 12.sp else 14.sp, if (k == d.row) Color.White else Sub, FontWeight.SemiBold, 2)
                                }
                                Box(Modifier.width(gridW).fillMaxHeight().clipToBounds()) {
                                    for (g in d.list(i)) {
                                        if (g.end <= d.t0 || g.start >= d.t0 + SPAN) continue
                                        val a = maxOf(g.start, d.t0)
                                        val w = x(minOf(g.end, d.t0 + SPAN)) - x(a)
                                        val on = k == d.row && d.at >= g.start && d.at < g.end && (hot || !tv)
                                        Box(
                                            Modifier.offset(x(a)).width(w).fillMaxHeight().padding(end = 3.dp).clip(RoundedCornerShape(6.dp))
                                                .background(if (on) Color.White else if (g.start <= now) Color(0xFF3A3233) else Surf)
                                                .then(if (tv) Modifier else Modifier.pointerInput(g, k, rows) { detectTapGestures { if (d.row == k && d.at >= g.start && d.at < g.end) watch(i) else { d.row = k; d.at = maxOf(g.start, System.currentTimeMillis()) } } })
                                                .padding(horizontal = 8.dp),
                                            Alignment.CenterStart,
                                        ) { if (w > 34.dp) T(g.title, if (tv) 12.sp else 14.sp, if (on) Bg else Color.White, FontWeight.SemiBold, if (tv) 2 else 2) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (now in d.t0..(d.t0 + SPAN)) Box(Modifier.offset(chW + x(now)).padding(top = 22.dp).width(2.dp).fillMaxHeight().background(Accent))
            }
        }
    }
}
