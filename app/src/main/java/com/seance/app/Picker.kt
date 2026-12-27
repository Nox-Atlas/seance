@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.seance.app

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val ORDER = listOf(R.string.th_general, R.string.th_sport, R.string.th_news, R.string.th_cinema, R.string.th_kids, R.string.th_doc, R.string.th_music, R.string.th_faith)

/** Pays ou langue, avec ses catégories rangées par thème. */
class Zone(val code: String?, val name: String, val parts: List<Pair<String, List<Cat>>>)

/** Récentes d'abord, puis les pays déjà utilisés et celui de la langue de l'app, puis les autres par ordre alphabétique. */
fun zones(cats: List<Cat>, used: List<String>, lang: String = ""): List<Zone> {
    val recent = used.mapNotNull { u -> cats.firstOrNull { it.id == u } }
    val top = (recent.map { Parse.group(it.name) } + lang).distinct().filter { it.isNotEmpty() }
    val sort = java.text.Collator.getInstance()
    val all = cats.groupBy { Parse.group(it.name) }.map { (g, l) ->
        val t = l.groupBy { Parse.theme(it.name) }
        Zone(g, Parse.groupName(g), ORDER.mapNotNull { k -> t[k]?.let { tr(k) to it } })
    }
    fun rank(z: Zone) = top.indexOf(z.code).let { if (it >= 0) it else if (z.code == "") Int.MAX_VALUE else top.size }
    val head = Zone(null, tr(R.string.recent_cats), listOf("" to listOf(Cat("", tr(R.string.every_channel)), Cat(FAV, tr(R.string.favourites))) + recent))
    return listOf(head) + all.sortedWith { a, b -> rank(a).compareTo(rank(b)).let { if (it != 0) it else sort.compare(a.name, b.name) } }
}

/** Choix d'une catégorie du direct en deux temps : le pays, puis la catégorie. */
@Composable
fun CatPicker(cats: List<Cat>, near: List<String>, cur: String?, wide: Boolean, hide: () -> Unit, pick: (String?) -> Unit) {
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val l = remember(cats, near) { zones(cats, near, java.util.Locale.getDefault().language.uppercase()) }
    val here = remember(l) { cats.firstOrNull { it.id == cur }?.let { c -> l.indexOfFirst { it.code == Parse.group(c.name) } } ?: 0 }
    var sel by remember(l) { mutableIntStateOf(here) }
    val left = rememberLazyListState((here - 3).coerceAtLeast(0))
    LaunchedEffect(Unit) { entry.pending = "pg:$here" }
    val ahead = keyAhead(); val behind = keyBehind()
    Row(Modifier.fillMaxSize().background(Bg).pointerInput(Unit) { detectTapGestures { } }.padding(top = topPad()).padding(horizontal = if (wide) side() else 12.dp), Arrangement.spacedBy(if (wide) 20.dp else 10.dp)) {
        LazyColumn(Modifier.width(if (tv) 210.dp else if (wide) 240.dp else 130.dp).fillMaxHeight().onPreviewKeyEvent { k ->
            if (!tv || k.key != ahead) false else { if (k.type == KeyEventType.KeyDown) entry.pending = "pc:$sel:0"; true }
        }, left, PaddingValues(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(l.size) { k ->
                Box(Modifier.fillMaxWidth().height(if (tv) 38.dp else 52.dp).press("pg:$k", 8.dp, 1.01f, onFocus = if (tv) ({ sel = k }) else null) { if (tv) entry.pending = "pc:$k:0" else sel = k }
                    .background(if (k == sel) Surf else Color.Transparent).padding(horizontal = 12.dp), Alignment.CenterStart) {
                    T(l[k].name, if (tv) 14.sp else 17.sp, if (k == sel) Color.White else Sub, FontWeight.SemiBold, 1)
                }
            }
            item { Box(Modifier.padding(top = 10.dp)) { Chip(tr(R.string.pick_categories), false, "pg:hide", hide) } }
        }
        val z = l.getOrNull(sel) ?: return@Row
        val cols = if (tv) 3 else if (wide) 2 else 1
        key(sel) {
            // Une rangée : son titre de thème, ou le rang de sa première catégorie et ses cases.
            val rows = remember(z, cols) { buildList<Triple<String, Int, List<Cat>>> { var n = 0; z.parts.forEach { (t, c) -> if (z.parts.size > 1) add(Triple(t, -1, emptyList())); c.chunked(cols).forEach { add(Triple("", n, it)); n += it.size } } } }
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), rememberLazyListState(), PaddingValues(top = 6.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(rows.size) { n ->
                    val (title, first, c) = rows[n]
                    if (first < 0) T(title, if (tv) 13.sp else 16.sp, Sub, FontWeight.Bold, 1, Modifier.padding(top = 8.dp))
                    else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        c.forEachIndexed { x, it ->
                            val on = it.id == (cur ?: "")
                            Box(Modifier.weight(1f).onPreviewKeyEvent { k ->
                                if (!tv || x > 0 || k.key != behind) false else { if (k.type == KeyEventType.KeyDown) entry.pending = "pg:$sel"; true }
                            }) {
                                Box(Modifier.fillMaxWidth().height(if (tv) 40.dp else 56.dp).press("pc:$sel:${first + x}", 8.dp, 1.02f) { pick(it.id.ifEmpty { null }) }.background(if (on) Accent else Surf).padding(horizontal = 12.dp), Alignment.CenterStart) {
                                    T(if (z.code == null) it.label else Parse.short(it.label), if (tv) 13.sp else 16.sp, weight = FontWeight.SemiBold, lines = 1)
                                }
                            }
                        }
                        repeat(cols - c.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
