@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun DetailScreen(i: Item, meta: Meta? = null) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val user by Repo.userRev.collectAsStateWithLifecycle()
    var info by kept("info") { mutableStateOf<Info?>(null) }
    var full by kept("meta") { mutableStateOf<Meta?>(null) }
    var error by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    var season by kept("season") { mutableStateOf<Int?>(null) }
    var seen by kept("seen") { mutableStateOf<List<Resume>>(emptyList()) }
    LaunchedEffect(tries) { error = false; if (info == null) runCatching { if (meta == null) Repo.info(i) else { if (Addons.list.value == null) Addons.reload(); full = Addons.meta(meta); full!!.info() } }.onSuccess { info = it }.onFailure { error = true } }
    LaunchedEffect(user) { seen = Repo.io { if (meta != null) progressOf(meta.key) else if (i.kind == MOVIE) listOfNotNull(progress(MOVIE, i.id)) else progressOf(i.id) } }

    val n = info
    val plays = remember(n) { if (meta != null) full?.let(Proto::plays).orEmpty() else if (n != null || i.kind == MOVIE) Repo.plays(i, n ?: Info()) else emptyList() }
    val last = seen.firstOrNull()
    val done = last != null && last.pos >= last.dur * 95 / 100
    val lastIdx = plays.indexOfFirst { it.id == last?.play?.id }
    val next = when { lastIdx < 0 -> 0; done && lastIdx < plays.lastIndex -> lastIdx + 1; else -> lastIdx }
    val eps = n?.episodes.orEmpty()
    val seasons = remember(eps) { eps.map { it.season }.distinct() }
    val cur = season ?: eps.getOrNull(next)?.season
    fun start(k: Int) = nav.push(if (meta != null) Screen.Sources(plays, k) else Screen.Watch(plays, k))
    if (tv) LaunchedEffect(plays.isEmpty(), error, n != null) { if (plays.isNotEmpty()) entry.default("play") else if (error) entry.default("retry") else if (n != null) entry.default("fav") }

    Box(Modifier.fillMaxSize()) {
        Backdrop(n?.backdrop ?: i.backdrop, i.icon, Modifier.fillMaxWidth().fillMaxHeight(if (tv) .85f else .7f))
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(horizontal = side()).padding(top = if (tv) 70.dp else 16.dp, bottom = 10.dp).widthIn(max = if (tv) 480.dp else 620.dp), Arrangement.spacedBy(if (tv) 9.dp else 16.dp)) {
                    if (!tv) { Btn(tr(R.string.back), Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() }; Spacer(Modifier.height(70.dp)) }
                    HeroText(i, n)
                    if (n != null && n.cast.isNotEmpty()) T(tr(R.string.with_cast, n.cast), if (tv) 12.sp else 15.sp, Sub, lines = 2)
                    if (error) { T(if (meta != null) tr(R.string.no_page_addon) else tr(R.string.no_page), 15.sp, Sub); Btn(tr(R.string.retry), key = "retry") { tries++ } }
                    else if (n == null && (i.kind == SERIES || meta != null)) CircularProgressIndicator(color = Accent)
                    else if (i.kind == SERIES && eps.isEmpty()) T(tr(R.string.no_episodes), 15.sp, Sub)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (plays.isNotEmpty()) {
                            val resume = last != null && !done && last.pos > 30_000
                            val label = (if (resume) tr(R.string.resume) else tr(R.string.play)) + if (i.kind == SERIES && plays[next].sub.length < 12) " ${plays[next].label}" else ""
                            Btn(label, Icons.Rounded.PlayArrow, true, "play") { start(next) }
                            if (resume && i.kind == MOVIE && meta == null) Btn(tr(R.string.from_start), Ico.Replay, key = "restart") { Repo.saveProgress(plays[0], 0, last!!.dur); nav.push(Screen.Watch(plays, 0)) }
                        }
                        if (meta != null) MetaFavBtn(full ?: meta, "fav") else FavBtn(i, "fav")
                    }
                }
            }
            if (seasons.size > 1) item {
                SafePin { LazyRow(Modifier.focusRestorer(), contentPadding = PaddingValues(horizontal = side(), vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons.size) { k -> Chip(if (seasons[k] == 0) tr(R.string.specials) else tr(R.string.season_n, seasons[k]), seasons[k] == cur, "s:${seasons[k]}") { season = seasons[k] } }
                } }
            }
            val shown = eps.withIndex().filter { it.value.season == cur }
            items(shown.size, { shown[it].value.id }) { k ->
                val (idx, e) = shown[k]
                val p = seen.firstOrNull { it.play.id == e.id }
                Row(
                    Modifier.padding(horizontal = side()).fillMaxWidth().widthIn(max = 900.dp).press("e:${e.id}", 8.dp, 1.01f) { start(idx) }.padding(8.dp),
                    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(if (tv) 120.dp else 180.dp).aspectRatio(16f / 9f)) {
                        Art(e.icon.ifEmpty { i.icon }, "", Modifier.fillMaxSize())
                        if (p != null && p.dur > 0) Bar(p.pos.toFloat() / p.dur, Modifier.align(Alignment.BottomCenter))
                    }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        T("${e.num}. ${e.title}", if (tv) 14.sp else 17.sp, weight = FontWeight.SemiBold, lines = 1)
                        if (e.plot.isNotEmpty()) T(e.plot, if (tv) 12.sp else 15.sp, Sub, lines = 2)
                    }
                }
            }
        }
    }
}
