@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.seance.app

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Shelf(val id: String, val title: String, val items: List<Item>)
/** Plateformes mises en avant sur l'accueil, dans l'ordre. */
private val PLATFORMS = listOf("Netflix" to Regex("netflix|نتفليكس|نتفلكس"), "MBC Shahid" to Regex("shahid|شاهد"), "Disney+" to Regex("disney|ديزني"))
private class HomeData {
    var shelves by mutableStateOf<List<Shelf>>(emptyList())
    var resumes by mutableStateOf<List<Again>>(emptyList())
    var hero by mutableStateOf<Item?>(null)
    var info by mutableStateOf<Info?>(null)
    var loaded by mutableStateOf(false)
    var rev = -1
    var ratedRev = -1
    var best = emptyMap<Int, List<Item>>()
    var soir = emptyList<Item>()
    var job: Job? = null
    /** La fiche du haut ne suit la sélection qu'une fois celle-ci posée. */
    fun aim(scope: CoroutineScope, find: suspend () -> Item?) {
        job?.cancel()
        job = scope.launch {
            delay(220)
            val i = find() ?: return@launch
            if (i == hero) return@launch
            info = null; hero = i
        }
    }
}

/** Amène la rangée ciblée toujours à la même hauteur, sans morceau de la précédente. */
class RowSnap(private val top: Float) : BringIntoViewSpec {
    @Deprecated("") override val scrollAnimationSpec: AnimationSpec<Float> = tween(200)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - top
}
/** Ne fait défiler une rangée que si l'affiche ciblée approche du bord. */
private class EdgeScroll(private val margin: Float) : BringIntoViewSpec {
    @Deprecated("") override val scrollAnimationSpec: AnimationSpec<Float> = tween(150)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when {
        offset < margin -> offset - margin
        offset + size > containerSize - margin -> offset + size - containerSize + margin
        else -> 0f
    }
}

@Composable
fun ShelfRow(gap: Dp, first: String?, content: LazyListScope.() -> Unit) {
    val tv = LocalTv.current
    val state = rememberLazyListState(prefetchStrategy = remember { LazyListPrefetchStrategy(if (tv) 9 else 6) })
    // Un nouvel élément en tête ramène la rangée au début, sinon il resterait caché à gauche.
    var head by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(first) }
    LaunchedEffect(first) { if (first != head) { head = first; state.scrollToItem(0) } }
    val row: @Composable () -> Unit = { SafeRow(state = state, contentPadding = PaddingValues(horizontal = side(), vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(gap), content = content) }
    if (tv) {
        val m = with(LocalDensity.current) { 40.dp.toPx() }
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(m) { EdgeScroll(m) }, content = row)
    } else row()
}

/** Ouvre la lecture d'une reprise, avec la suite des épisodes si elle est connue. */
suspend fun resumeScreen(r: Resume): Screen {
    if (r.play.kind == EPISODE) {
        val list = runCatching { Repo.io { get(SERIES, r.play.series) }?.let { Repo.plays(it, Repo.info(it)) } }.getOrNull().orEmpty()
        val k = list.indexOfFirst { it.id == r.play.id }
        if (k >= 0) return Screen.Watch(list, k)
    }
    return Screen.Watch(listOf(r.play), 0)
}

@Composable
fun HomeScreen() {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("home") { HomeData() }
    val rev by Repo.rev.collectAsStateWithLifecycle()
    val user by Repo.userRev.collectAsStateWithLifecycle()
    val sync by Repo.syncing.collectAsStateWithLifecycle()
    val error by Repo.syncError.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val state = rememberLazyListState()
    val scores by Ratings.rev.collectAsStateWithLifecycle()
    LaunchedEffect(rev, user, scores / 20) {
        val atTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
        d.resumes = again(Repo.io { resumes() }, Repo.seenEntries())
        val mine = Repo.io { favs(MOVIE) + favs(SERIES) }
        val live = listOf(Shelf("lf", tr(R.string.favourite_channels), Repo.io { favs(LIVE) })).filter { it.items.isNotEmpty() }
        if (d.rev != rev || d.shelves.isEmpty()) {
            val lang = java.util.Locale.getDefault().language.uppercase()
            if (d.hero?.let { h -> Repo.io { isHidden(h) } } == true) { d.hero = null; d.info = null }
            d.shelves = Repo.io {
                buildList {
                    val used = HashSet<String>()
                    PLATFORMS.forEachIndexed { k, (name, words) ->
                        for (kind in listOf(MOVIE, SERIES)) {
                            val c = Parse.platform(cats(kind), words, lang)
                            used += c.map { "$kind${it.id}" }
                            add(Shelf("plat$k-$kind", tr(if (kind == MOVIE) R.string.on_movies else R.string.on_series, name), recentIn(kind, c.map { it.id }, 60).distinctBy { Parse.fold(Parse.short(it.name)) }.take(24)))
                        }
                    }
                    add(Shelf("m", tr(R.string.recent_movies), recent(MOVIE, 24)))
                    add(Shelf("s", tr(R.string.recent_series), recent(SERIES, 24)))
                    val mc = cats(MOVIE).filter { "$MOVIE${it.id}" !in used }.take(8); val sc = cats(SERIES).filter { "$SERIES${it.id}" !in used }.take(6)
                    for (k in 0 until maxOf(mc.size, sc.size)) {
                        mc.getOrNull(k)?.let { add(Shelf("m" + it.id, it.label, page(MOVIE, it.id, 0, 20))) }
                        sc.getOrNull(k)?.let { add(Shelf("s" + it.id, tr(R.string.titled, tr(R.string.series), it.label), page(SERIES, it.id, 0, 20))) }
                    }
                }.filter { it.items.isNotEmpty() }
            }
            d.rev = rev
        }
        val (plat, others) = d.shelves.filter { it.id !in setOf("mine", "lf", "top$MOVIE", "top$SERIES", "soir") }.partition { it.id.startsWith("plat") }
        val (latest, rest) = others.partition { it.id == "m" || it.id == "s" }
        // Candidats aux « mieux notés » : les ajouts récents des plateformes, puis ceux du catalogue.
        val pool = if (Ratings.key.isEmpty()) emptyList() else listOf(MOVIE, SERIES).map { kind ->
            kind to Repo.io { PLATFORMS.flatMap { (_, words) -> recentIn(kind, Parse.platform(cats(kind), words, java.util.Locale.getDefault().language.uppercase()).map { it.id }, 80) } + recent(kind, 200) }.distinctBy { it.id }
        }
        // Les rangées notées ne sont remises à zéro que si le catalogue change.
        if (d.rev != d.ratedRev || pool.isEmpty()) { d.best = emptyMap(); d.soir = emptyList(); d.ratedRev = d.rev }
        d.best = pool.associate { (kind, l) -> kind to settle(d.best[kind].orEmpty(), Ratings.best(l, 24), 24) }
        val top = pool.map { (kind, _) -> Shelf("top$kind", tr(if (kind == MOVIE) R.string.top_movies else R.string.top_series), d.best.getValue(kind)) }.filter { it.items.size >= 4 }
        val rated = pool.flatMap { (_, l) -> Ratings.best(l, 120) }
        val shown = (top.flatMap { it.items } + mine + d.resumes.mapNotNull { a -> a.resume?.let { heroOf(it) } }).toSet()
        d.soir = settle(d.soir, tonight(rated, shown + d.soir, java.time.LocalDate.now().toEpochDay(), 16), 16)
        val soir = Shelf("soir", tr(R.string.soir_title), d.soir)
        d.shelves = (if (mine.isEmpty()) emptyList() else listOf(Shelf("mine", tr(R.string.my_list), mine))) + latest + top +
            listOf(soir).filter { it.items.size >= 4 } + live + plat + rest
        if (d.hero == null) d.hero = (plat.firstOrNull() ?: d.shelves.firstOrNull { it.id == "m" } ?: d.shelves.firstOrNull { it.items.first().kind != LIVE })?.items?.firstOrNull()
        d.loaded = true
        // Films et séries en alternance, pour que les deux rangées apparaissent ensemble.
        if (pool.isNotEmpty()) Ratings.fill(pool.map { it.second }.let { l -> (0 until (l.maxOfOrNull { it.size } ?: 0)).flatMap { k -> l.mapNotNull { it.getOrNull(k) } } })
        // Un rayon ajouté en tête resterait caché au-dessus de l'écran.
        if (atTop) state.requestScrollToItem(0)
        // La carte ciblée a pu disparaître : la sélection remonte en haut.
        val k = entry.pending ?: entry.last ?: return@LaunchedEffect
        val n = k.substringAfter(':').toIntOrNull() ?: return@LaunchedEffect
        val head = if (d.resumes.isNotEmpty()) "r:0" else d.shelves.firstOrNull()?.let { "${it.id}:0" }
        // La carte « Tout voir » disparaît quand tout tient de nouveau dans la rangée.
        if (tv && k == "r:all" && d.resumes.size == short(d.resumes).size && head != null) { state.scrollToItem(0); entry.pending = head }
        val left = when (val shelf = k.substringBefore(':')) { "r" -> short(d.resumes).size; "mine", "lf" -> d.shelves.firstOrNull { it.id == shelf }?.items?.size ?: 0; else -> return@LaunchedEffect }
        val first = if (d.resumes.isNotEmpty()) "r:0" else d.shelves.firstOrNull()?.let { "${it.id}:0" }
        if (tv && n >= left && first != null) { state.scrollToItem(0); entry.pending = first }
    }
    HeroLoader(d)

    if (d.loaded && d.shelves.isEmpty() && d.resumes.isEmpty()) {
        when {
            sync != null -> Message(tr(R.string.preparing), tr(R.string.preparing_text, sync!!))
            error != null -> Message(tr(R.string.catalogue_failed), error!!) { Btn(tr(R.string.retry), key = "retry", primary = true) { Repo.sync() } }
            else -> Message(tr(R.string.no_vod), tr(R.string.no_vod_text))
        }
        return
    }
    if (tv) LaunchedEffect(d.loaded) { if (d.loaded) entry.default(if (d.resumes.isNotEmpty()) "r:0" else "${d.shelves.first().id}:0") }

    var asked by remember { mutableStateOf<Again?>(null) }
    asked?.let { a ->
        DropDialog(a.resume?.play?.title ?: a.channel!!.name, { asked = null }) {
            asked = null
            val k = short(d.resumes).indexOfFirst { it.id == a.id }
            scope.launch {
                if (a.resume != null) Repo.drop(a.resume.play) else Repo.unseen(a.channel!!.id)
                d.resumes = d.resumes.filterNot { it.id == a.id }
                entry.pending = if (d.resumes.isNotEmpty()) "r:${k.coerceIn(0, short(d.resumes).lastIndex)}" else d.shelves.firstOrNull()?.let { "${it.id}:0" }
            }
        }
    }
    val shelves: @Composable (Modifier, @Composable (() -> Unit)?) -> Unit = { m, header ->
        LazyColumn(m, state, contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 26.dp)) {
            if (header != null) item("hero", "hero") { header() }
            if (d.resumes.isNotEmpty()) item("resume", "resume") {
                Column {
                    ShelfTitle(tr(R.string.resume))
                    val shown = short(d.resumes)
                    ShelfRow(14.dp, d.resumes.firstOrNull()?.id) {
                        itemsIndexed(shown, { _, a -> a.id }) { k, a ->
                            val w = if (tv) 170.dp else 250.dp
                            val long = { asked = a }
                            val r = a.resume
                            if (r != null) ResumeCard(r, "r:$k", w, { d.aim(scope) { heroOf(r) } }, long) { scope.launch { nav.push(resumeScreen(r)) } }
                            else ChannelCard(a.channel!!, "r:$k", w, long) { nav.open(a.channel) }
                        }
                        if (d.resumes.size > shown.size) item("all") { MoreCard(d.resumes.size, "r:all", if (tv) 170.dp else 250.dp) { nav.push(Screen.Resumes(null)) } }
                    }
                }
            }
            items(d.shelves.size, { d.shelves[it].id }, { "shelf" }) { n ->
                val s = d.shelves[n]
                Column {
                    ShelfTitle(s.title)
                    ShelfRow(if (tv) 12.dp else 14.dp, s.items.firstOrNull()?.id) {
                        itemsIndexed(s.items, { _, i -> "${i.kind}:${i.id}" }) { k, i ->
                            if (i.kind == LIVE) ChannelTile(i, "${s.id}:$k", Modifier.width(if (tv) 150.dp else 200.dp)) { nav.open(i) }
                            else Poster(i, "${s.id}:$k", Modifier.width(if (tv) 104.dp else 160.dp), if (tv) ({ d.aim(scope) { i } }) else null) { nav.open(i) }
                        }
                    }
                }
            }
        }
    }

    if (tv) Box(Modifier.fillMaxSize()) {
        TvHero(d)
        val snap = with(LocalDensity.current) { 34.dp.toPx() }
        CompositionLocalProvider(LocalBringIntoViewSpec provides remember(snap) { RowSnap(snap) }) {
            shelves(Modifier.fillMaxSize().padding(top = 262.dp), null)
        }
    } else shelves(Modifier.fillMaxSize()) {
        val h = d.hero ?: return@shelves
        Box(Modifier.fillMaxWidth().height(500.dp)) {
            Backdrop(d.info?.backdrop ?: h.backdrop, h.icon, Modifier.fillMaxSize())
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = side(), vertical = 12.dp).widthIn(max = 540.dp), Arrangement.spacedBy(14.dp)) {
                HeroText(h, d.info)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (h.kind == MOVIE) Btn(tr(R.string.play), Icons.Rounded.PlayArrow, true) { nav.push(Screen.Watch(Repo.plays(h, d.info ?: Info()), 0)) }
                    Btn(tr(R.string.open_page), Icons.Rounded.Info, h.kind != MOVIE) { nav.open(h) }
                    FavBtn(h)
                }
            }
        }
    }
}

@Composable
private fun HeroLoader(d: HomeData) = LaunchedEffect(d.hero) {
    val h = d.hero ?: return@LaunchedEffect
    if (d.info == null) d.info = runCatching { Repo.info(h) }.getOrNull()
}

@Composable
private fun TvHero(d: HomeData) {
    val h = d.hero ?: return
    Backdrop(d.info?.backdrop ?: h.backdrop, h.icon, Modifier.fillMaxWidth().height(360.dp))
    Column(Modifier.padding(start = side(), top = 72.dp).width(440.dp), Arrangement.spacedBy(7.dp)) { HeroText(h, d.info) }
}

private suspend fun heroOf(r: Resume) = Repo.io { if (r.play.kind == EPISODE) get(SERIES, r.play.series) else get(MOVIE, r.play.id) }

@Composable
fun FavBtn(i: Item, key: String? = null) {
    val scope = rememberCoroutineScope()
    var on by remember(i) { mutableStateOf(false) }
    LaunchedEffect(i) { on = Repo.io { isFav(i.kind, i.id) } }
    Btn(tr(R.string.my_list), if (on) Icons.Rounded.Check else Icons.Rounded.Add, key = key) { scope.launch { on = Repo.toggleFav(i) } }
}

@Composable
fun HeroText(i: Item, info: Info?) {
    val tv = LocalTv.current
    T(i.name, if (tv) 30.sp else 46.sp, weight = FontWeight.ExtraBold, lines = 2)
    // Le délai évite d'interroger OMDb pour chaque affiche survolée à la télécommande.
    val score by produceState<Score?>(null, i, info?.original) { value = null; kotlinx.coroutines.delay(700); value = Ratings.of(i, info?.year.orEmpty(), info?.original.orEmpty()) }
    val s = score?.takeIf { !it.empty }
    val meta = listOf(when (i.kind) { SERIES -> tr(R.string.one_series); LIVE -> tr(R.string.live); else -> tr(R.string.one_movie) }, info?.year ?: i.year, info?.duration.orEmpty(), info?.genre.orEmpty(), if (s != null) "" else (info?.rating ?: i.rating).let { if (it.isEmpty()) "" else "$it/10" }).filter { it.isNotEmpty() }
    T(meta.joinToString("  "), if (tv) 13.sp else 16.sp, weight = FontWeight.SemiBold, lines = 1)
    if (s != null) T(listOf(if (s.imdb.isEmpty()) "" else "IMDb ${s.imdb}/10", if (s.rt.isEmpty()) "" else "Rotten Tomatoes ${s.rt}").filter { it.isNotEmpty() }.joinToString("   "), if (tv) 13.sp else 16.sp, Accent, weight = FontWeight.Bold, lines = 1)
    val plot = info?.plot ?: i.plot
    if (plot.isNotEmpty()) T(plot, if (tv) 13.sp else 17.sp, lines = 3)
}

@Composable
fun ShelfTitle(t: String) = T(t, if (LocalTv.current) 15.sp else 20.sp, weight = FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(horizontal = side()))

@Composable
fun ResumeCard(r: Resume, key: String, w: Dp, onFocus: () -> Unit, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val tv = LocalTv.current
    val left = tr(R.string.time_left, Parse.minutes(((r.dur - r.pos) / 60_000).coerceAtLeast(1)))
    Column(Modifier.width(w)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).press(key, onFocus = if (tv) onFocus else null, onLong = onLong, onClick = onClick)) {
            Art(r.play.icon, r.play.title, Modifier.fillMaxSize())
            Bar(r.pos.toFloat() / r.dur, Modifier.align(Alignment.BottomCenter))
        }
        T(r.play.title, if (tv) 13.sp else 16.sp, weight = FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 8.dp))
        T(if (r.play.kind != MOVIE && r.play.sub.isNotEmpty()) tr(R.string.pair, r.play.label, left) else left.replaceFirstChar { it.uppercase() }, if (tv) 12.sp else 14.sp, Sub, lines = 1)
    }
}

@Composable
fun ChannelCard(i: Item, key: String, w: Dp, onLong: () -> Unit, onClick: () -> Unit) {
    val tv = LocalTv.current
    Column(Modifier.width(w)) {
        Art(i.icon, i.name, Modifier.fillMaxWidth().aspectRatio(16f / 9f).press(key, onLong = onLong, onClick = onClick), androidx.compose.ui.layout.ContentScale.Fit)
        T(i.name, if (tv) 13.sp else 16.sp, weight = FontWeight.SemiBold, lines = 1, modifier = Modifier.padding(top = 8.dp))
        T(tr(R.string.live), if (tv) 12.sp else 14.sp, Sub, lines = 1)
    }
}

@Composable
fun MoreCard(count: Int, key: String, w: Dp, onClick: () -> Unit) {
    Box(Modifier.width(w).aspectRatio(16f / 9f).press(key, onClick = onClick).background(Surf), Alignment.Center) {
        T(tr(R.string.see_all_n, count), if (LocalTv.current) 14.sp else 17.sp, weight = FontWeight.SemiBold)
    }
}

/** La liste complète derrière « Tout voir », avec le même appui long pour abandonner. */
@Composable
fun ResumesScreen(kind: Int?) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val user by Repo.userRev.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var list by kept("again") { mutableStateOf<List<Again>?>(null) }
    var asked by remember { mutableStateOf<Again?>(null) }
    LaunchedEffect(user) {
        list = if (kind == null) again(Repo.io { resumes() }, Repo.seenEntries())
            else Repo.io { resumes() }.filter { it.play.kind == kind }.map { Again(it.at, resume = it) }
    }
    val l = list ?: return
    if (l.isEmpty()) { LaunchedEffect(Unit) { nav.pop() }; return }
    if (tv) LaunchedEffect(Unit) { entry.default("ra:0") }
    asked?.let { a ->
        DropDialog(a.resume?.play?.title ?: a.channel!!.name, { asked = null }) {
            asked = null
            val k = l.indexOfFirst { it.id == a.id }
            scope.launch {
                if (a.resume != null) Repo.drop(a.resume.play) else Repo.unseen(a.channel!!.id)
                val left = l.filterNot { it.id == a.id }
                list = left
                if (left.isNotEmpty()) entry.pending = "ra:${k.coerceIn(0, left.lastIndex)}"
            }
        }
    }
    val w = if (tv) 170.dp else 220.dp
    val gap = Arrangement.spacedBy(if (tv) 14.dp else 16.dp)
    LazyVerticalGrid(GridCells.Adaptive(w), Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(side(), 24.dp, side(), 40.dp), horizontalArrangement = gap, verticalArrangement = gap) {
        item(span = { GridItemSpan(maxLineSpan) }) { T(tr(R.string.resume), if (tv) 20.sp else 26.sp, weight = FontWeight.Bold) }
        itemsIndexed(l, { _, a -> a.id }) { k, a ->
            val r = a.resume
            if (r != null) ResumeCard(r, "ra:$k", w, {}, { asked = a }) { scope.launch { nav.push(resumeScreen(r)) } }
            else ChannelCard(a.channel!!, "ra:$k", w, { asked = a }) { nav.open(a.channel) }
        }
    }
}

/** Confirmation avant de retirer une carte de « Reprendre » : « Annuler » est ciblé d'office. */
@Composable
fun DropDialog(name: String, close: () -> Unit, drop: () -> Unit) = androidx.compose.ui.window.Dialog(close) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(Modifier.background(Surf, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(24.dp), Arrangement.spacedBy(12.dp)) {
        T(tr(R.string.drop_title, name), 18.sp, weight = FontWeight.SemiBold)
        T(tr(R.string.drop_text), 14.sp, Sub)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Btn(tr(R.string.cancel), modifier = Modifier.focusRequester(focus), onClick = close)
            Btn(tr(R.string.drop_yes), primary = true, onClick = drop)
        }
    }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
}
