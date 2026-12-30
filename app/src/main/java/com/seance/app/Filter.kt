@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private class Group(val name: String, val cats: List<FilterCat>)
private class FilterData {
    var groups by mutableStateOf<List<Group>>(emptyList())
    var hidden by mutableStateOf<Set<Pair<Int, String>>>(emptySet())
    var sel by mutableIntStateOf(0)
    var dirty = false
}

/** Choix des pays et catégories visibles dans toute l'application. */
@Composable
fun FilterScreen() {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("filter") { FilterData() }
    LaunchedEffect(Unit) {
        val all = Repo.io { allCats() }
        d.hidden = all.filter { it.hidden }.map { it.kind to it.cat.id }.toSet()
        val c = java.text.Collator.getInstance()
        d.groups = all.groupBy { Parse.group(it.cat.name) }.map { (g, l) -> g to Group(Parse.groupName(g), l) }
            .sortedWith { a, b -> if (a.first.isEmpty() != b.first.isEmpty()) (if (a.first.isEmpty()) 1 else -1) else c.compare(a.second.name, b.second.name) }.map { it.second }
        if (d.groups.isNotEmpty()) entry.default("f:0")
    }
    DisposableEffect(Unit) { onDispose { if (d.dirty) { d.dirty = false; Repo.filterDone() } } }
    fun set(l: List<FilterCat>, hide: Boolean) {
        val k = l.map { it.kind to it.cat.id }
        d.hidden = if (hide) d.hidden + k else d.hidden - k.toSet()
        d.dirty = true
        Repo.hide(k, hide)
    }
    fun shown(g: Group) = g.cats.count { (it.kind to it.cat.id) !in d.hidden }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = side()).padding(top = if (tv) 24.dp else 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!tv) RoundBtn(Icons.AutoMirrored.Rounded.ArrowBack, tr(R.string.back)) { nav.pop() }
            Column(Modifier.weight(1f)) {
                T(tr(R.string.countries), if (tv) 22.sp else 26.sp, weight = FontWeight.ExtraBold, lines = 1)
                T(tr(R.string.filter_help), if (tv) 12.sp else 15.sp, Sub, lines = 2)
            }
            Btn(tr(R.string.tick_all), key = "all") { set(d.groups.flatMap { it.cats }, false) }
            Btn(tr(R.string.untick_all), key = "none") { set(d.groups.flatMap { it.cats }, true) }
        }
        val g = d.groups.getOrNull(d.sel)
        val ahead = keyAhead(); val behind = keyBehind()
        Row(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp)) {
            LazyColumn(
                Modifier.width(if (tv) 300.dp else 330.dp).fillMaxHeight().onPreviewKeyEvent { k ->
                    if (!tv || k.key != ahead || g == null) false
                    else { if (k.type == KeyEventType.KeyDown) entry.pending = g.cats.first().key(); true }
                },
                rememberLazyListState(), PaddingValues(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(d.groups.size) { k ->
                    val x = d.groups[k]
                    val n = shown(x)
                    Line(x.name, if (n == x.cats.size || n == 0) "${x.cats.size}" else tr(R.string.n_of, n, x.cats.size), if (n == 0) 0 else if (n == x.cats.size) 2 else 1, "f:$k", k == d.sel, { d.sel = k }, { set(x.cats, n > 0) })
                }
            }
            if (g != null) key(d.sel) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight().onPreviewKeyEvent { k ->
                        if (!tv || k.key != behind) false else { if (k.type == KeyEventType.KeyDown) entry.pending = "f:${d.sel}"; true }
                    },
                    rememberLazyListState(), PaddingValues(top = 6.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for ((kind, title) in listOf(LIVE to tr(R.string.live), MOVIE to tr(R.string.movies), SERIES to tr(R.string.series))) {
                        val l = g.cats.filter { it.kind == kind }
                        if (l.isEmpty()) continue
                        item { T(title, if (tv) 13.sp else 16.sp, Sub, FontWeight.Bold, 1, Modifier.padding(start = 10.dp, top = 8.dp, bottom = 2.dp)) }
                        items(l, { it.key() }) { c ->
                            val on = (c.kind to c.cat.id) !in d.hidden
                            Line(c.cat.label, "", if (on) 2 else 0, c.key(), false, null) { set(listOf(c), on) }
                        }
                    }
                }
            }
        }
    }
}

/** Choix simple des langues : tout un pays ou une langue est montré ou masqué d'un coup. */
@Composable
fun LanguagesScreen() {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("languages") { FilterData() }
    LaunchedEffect(Unit) {
        val all = Repo.io { allCats() }
        d.hidden = all.filter { it.hidden }.map { it.kind to it.cat.id }.toSet()
        // Les plus fournies d'abord, les catégories sans pays à la fin.
        d.groups = all.groupBy { Parse.group(it.cat.name) }.toList().sortedWith(compareBy<Pair<String, List<FilterCat>>> { it.first.isEmpty() }.thenByDescending { it.second.size })
            .map { (g, l) -> Group(Parse.groupName(g), l) }
        if (d.groups.isNotEmpty()) entry.default("l:0")
    }
    DisposableEffect(Unit) { onDispose { if (d.dirty) { d.dirty = false; Repo.filterDone() } } }
    fun set(l: List<FilterCat>, hide: Boolean) {
        val k = l.map { it.kind to it.cat.id }
        d.hidden = if (hide) d.hidden + k else d.hidden - k.toSet()
        d.dirty = true
        Repo.hide(k, hide)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = side()).padding(top = if (tv) 24.dp else 16.dp), Arrangement.spacedBy(10.dp)) {
        T(tr(R.string.languages_title), if (tv) 24.sp else 28.sp, weight = FontWeight.ExtraBold)
        T(tr(R.string.languages_text), if (tv) 13.sp else 15.sp, Sub)
        LazyVerticalGrid(GridCells.Adaptive(if (tv) 260.dp else 220.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(4.dp)) {
            items(d.groups.size) { k ->
                val g = d.groups[k]
                val on = g.cats.any { (it.kind to it.cat.id) !in d.hidden }
                // La dernière langue reste cochée : sans elle l'appli serait vide.
                val last = on && d.groups.count { o -> o.cats.any { (it.kind to it.cat.id) !in d.hidden } } == 1
                Line(g.name, "", if (on) 2 else 0, "l:$k", true, null) { if (!last) set(g.cats, on) }
            }
        }
        Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
            Btn(tr(R.string.carry_on), primary = true, key = "l:ok") { nav.pop() }
            Btn(tr(R.string.show_all), key = "l:all") { set(d.groups.flatMap { it.cats }.filter { (it.kind to it.cat.id) in d.hidden }, false) }
        }
    }
}

private fun FilterCat.key() = "k:$kind:${cat.id}"

/** Ligne à cocher. Avec [select], le doigt sur la ligne la sélectionne et la case seule coche ; à la télécommande, OK coche. */
@Composable
private fun Line(text: String, info: String, state: Int, key: String, on: Boolean, select: (() -> Unit)?, toggle: () -> Unit) {
    val tv = LocalTv.current
    Row(
        Modifier.fillMaxWidth().height(if (tv) 38.dp else 52.dp).press(key, 8.dp, 1.01f, if (tv) select else null) { if (tv || select == null) toggle() else select() }
            .background(if (on) Surf else Color.Transparent).padding(horizontal = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val s = if (tv) 20.dp else 26.dp
        val shape = RoundedCornerShape(5.dp)
        val box: @Composable () -> Unit = {
            Box(Modifier.size(s).clip(shape).background(if (state > 0) Accent else Color.Transparent).border(2.dp, if (state > 0) Accent else Sub, shape), Alignment.Center) {
                if (state == 2) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(s * .8f))
                if (state == 1) Box(Modifier.size(s * .5f, 3.dp).background(Color.White))
            }
        }
        if (!tv && select != null) Box(Modifier.size(44.dp).press(null, 22.dp, 1f, onClick = toggle), Alignment.Center) { box() } else box()
        T(text, if (tv) 14.sp else 17.sp, if (state == 0) Sub else Color.White, FontWeight.SemiBold, 1, Modifier.weight(1f))
        if (info.isNotEmpty()) T(info, if (tv) 12.sp else 14.sp, Sub, lines = 1)
    }
}
