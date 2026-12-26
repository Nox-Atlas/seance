@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.seance.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val Warn = Color(0xFFFF9A9D)

private class Shelfy(val addon: Addon, val cat: Catalog, val id: String) {
    val title = "${Proto.typeName(cat.type)} : ${cat.name}"
    var items by mutableStateOf<List<Meta>?>(null)
    var failed by mutableStateOf(false)
}
private fun rows(l: List<Addon>, ok: (Catalog) -> Boolean) = l.filter { it.on }.flatMap { a -> a.catalogs.filter(ok).map { Shelfy(a, it, "${a.base}/${it.type}/${it.id}") } }.distinctBy { it.id }.take(40)
private class StreamData {
    var rows by mutableStateOf<List<Shelfy>>(emptyList())
    var src: List<Addon>? = null
    var resumes by mutableStateOf<List<Resume>>(emptyList())
    var mine by mutableStateOf<List<Meta>>(emptyList())
    var text by mutableStateOf("")
    var asked = ""
}

/** Affiche d'un contenu d'addon, titre dessous. */
@Composable
private fun MetaTile(m: Meta, key: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(modifier) {
    val tv = LocalTv.current
    Box(Modifier.fillMaxWidth().aspectRatio(if (m.wide) 16f / 9f else if (m.shape == "square") 1f else 2f / 3f).press(key, onClick = onClick)) { Art(m.poster, m.name, Modifier.fillMaxSize()) }
    T(m.name, if (tv) 12.sp else 14.sp, lines = 1, modifier = Modifier.padding(top = 6.dp))
}
@Composable private fun tile(m: Meta) = Modifier.width((if (LocalTv.current) 104.dp else 160.dp) * if (m.wide) 1.7f else 1f)

@Composable
private fun Back() { val nav = LocalNav.current; if (!LocalTv.current) Btn("Retour", Icons.AutoMirrored.Rounded.ArrowBack) { nav.pop() } }

@Composable
fun StreamingScreen() {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("streaming") { StreamData() }
    val addons by Addons.list.collectAsStateWithLifecycle()
    val user by Repo.userRev.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (Addons.list.value == null) Addons.reload(); Addons.refresh() }
    val ls = rememberLazyListState()
    LaunchedEffect(user) {
        d.resumes = Repo.io { resumes(true) }; d.mine = Addons.mine()
        // La carte ciblée a pu disparaître : la sélection remonte en haut.
        val k = entry.pending ?: entry.last ?: return@LaunchedEffect
        val n = k.substringAfter(':').toIntOrNull() ?: return@LaunchedEffect
        if (tv && (k.startsWith("sm:") && n >= d.mine.size || k.startsWith("sr:") && n >= d.resumes.size)) { ls.scrollToItem(0); entry.pending = "st:find" }
    }
    LaunchedEffect(addons) {
        val l = addons ?: return@LaunchedEffect
        if (d.src != l) { val old = d.rows.associateBy { it.id }; d.rows = rows(l) { it.browsable }.onEach { r -> r.items = old[r.id]?.items }; d.src = l }
        d.rows.filter { it.items == null }.forEach { r ->
            launch { r.failed = false; try { r.items = Addons.page(r.addon, r.cat) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { r.failed = true } }
        }
    }
    val l = addons ?: return
    if (tv) LaunchedEffect(l.isEmpty()) { entry.default(if (l.isEmpty()) "st:first" else "st:find") }
    if (l.isEmpty()) return Message("Aucun addon pour l'instant", "Ajoute le lien d'un addon Stremio : ses films et ses séries s'afficheront ici, à part de ton abonnement IPTV.") { Btn("Ajouter un addon", Icons.Rounded.Add, true, "st:first") { nav.push(Screen.Addons) } }
    val shown = d.rows.filter { !it.items.isNullOrEmpty() }
    val busy = d.rows.any { it.items == null && !it.failed }
    val content: @Composable () -> Unit = {
        LazyColumn(Modifier.fillMaxSize().padding(top = topPad()), ls, PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 14.dp else 24.dp)) {
            item("tools") {
                Row(Modifier.padding(horizontal = side(), vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Chip("Rechercher", false, "st:find") { nav.push(Screen.AddonSearch) }
                    Chip("Mes addons", false, "st:addons") { nav.push(Screen.Addons) }
                    if (busy) CircularProgressIndicator(Modifier.padding(start = 8.dp).size(20.dp), Accent, 2.dp)
                }
            }
            if (d.resumes.isNotEmpty()) item("resume") {
                Column { ShelfTitle("Reprendre"); ShelfRow(14.dp, d.resumes.first().play.id) { itemsIndexed(d.resumes, { _, r -> r.play.id }) { k, r -> ResumeCard(r, "sr:$k", if (tv) 170.dp else 250.dp, {}) { nav.push(Screen.StreamDetail(Addons.of(r))) } } } }
            }
            if (d.mine.isNotEmpty()) item("mine") {
                Column { ShelfTitle("Ma liste"); ShelfRow(12.dp, d.mine.first().key) { itemsIndexed(d.mine, { _, m -> m.key }) { k, m -> MetaTile(m, "sm:$k", tile(m)) { nav.push(Screen.StreamDetail(m)) } } } }
            }
            items(shown.size, { shown[it].id }) { n -> ShelfOf(shown[n], 20) }
            if (!busy && shown.isEmpty()) item("none") { T(if (d.rows.isEmpty()) "Tes addons actifs n'ont pas de catalogue : il n'y a donc rien à parcourir ni à rechercher. Ajoute aussi un addon de catalogue." else "Aucun catalogue n'a répondu. Vérifie la connexion, puis reviens sur cet onglet.", 15.sp, Sub, modifier = Modifier.padding(horizontal = side())) }
        }
    }
    if (tv) { val snap = with(LocalDensity.current) { 34.dp.toPx() }; CompositionLocalProvider(LocalBringIntoViewSpec provides remember(snap) { RowSnap(snap) }, content = content) } else content()
}

@Composable
private fun ShelfOf(r: Shelfy, max: Int, more: Boolean = true) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val l = r.items.orEmpty().take(max)
    Column {
        ShelfTitle(r.title)
        ShelfRow(12.dp, l.firstOrNull()?.key) {
            itemsIndexed(l, { _, m -> m.key }) { k, m -> MetaTile(m, "${r.id}#$k", tile(m)) { nav.push(Screen.StreamDetail(m)) } }
            if (more) item("more") {
                Box(Modifier.size(if (tv) 104.dp else 160.dp, if (tv) 156.dp else 240.dp).press("${r.id}#more") { nav.push(Screen.CatalogGrid(r.addon, r.cat)) }.background(Surf), Alignment.Center) { T("Tout voir", if (tv) 14.sp else 16.sp, weight = FontWeight.SemiBold) }
            }
        }
    }
}

private class GridData { var items by mutableStateOf<List<Meta>>(emptyList()); var skip = 0; var end by mutableStateOf(false); var genre by mutableStateOf<String?>(null); var tag: String? = null; var error by mutableStateOf(false) }

@Composable
fun CatalogScreen(a: Addon, c: Catalog) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val d = kept("grid") { GridData().apply { genre = c.firstGenre } }
    var tries by remember { mutableIntStateOf(0) }
    val state = rememberLazyGridState()
    LaunchedEffect(d.genre, tries) {
        val tag = d.genre.orEmpty()
        if (d.tag != tag) { d.items = emptyList(); d.skip = 0; d.end = false; d.tag = tag }
        d.error = false
        while (!d.end) {
            // Une page d'avance sur ce qui est affiché.
            snapshotFlow { d.items.isEmpty() || (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > d.items.size - 40 }.first { it }
            try {
                val l = Addons.page(a, c, d.genre, d.skip)
                val have = d.items.mapTo(HashSet()) { it.key }
                val add = l.filter { have.add(it.key) }
                d.items += add; d.skip += l.size
                if (add.isEmpty() || c.extra("skip") == null) d.end = true
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { d.error = d.items.isEmpty(); break }
        }
    }
    if (tv) LaunchedEffect(d.items.isEmpty(), d.error) { if (d.items.isNotEmpty()) entry.default("cg:0") else if (d.error) entry.default("cg:retry") }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 16.dp)) {
        Row(Modifier.padding(horizontal = side()), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Back(); T("${Proto.typeName(c.type)} : ${c.name}", if (tv) 20.sp else 26.sp, weight = FontWeight.ExtraBold, lines = 1) }
        if (c.genres.isNotEmpty()) LazyRow(Modifier.focusRestorer(), contentPadding = PaddingValues(horizontal = side(), vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (c.firstGenre == null) item("all") { Chip("Tout", d.genre == null, "cg:all") { d.genre = null } }
            items(c.genres.size) { k -> Chip(c.genres[k], d.genre == c.genres[k], "cg:g$k") { d.genre = c.genres[k] } }
        }
        when {
            d.error -> Message("Catalogue indisponible", "L'addon « ${a.name} » n'a pas répondu.") { Btn("Réessayer", key = "cg:retry", primary = true) { tries++ } }
            d.items.isEmpty() && !d.end -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
            d.items.isEmpty() -> Message("Rien ici", "L'addon ne propose rien pour ce choix.")
            else -> LazyVerticalGrid(GridCells.Adaptive(if (tv) 112.dp else 150.dp), Modifier.fillMaxSize(), state, PaddingValues(side(), 10.dp, side(), 40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(d.items.size, { d.items[it].key }) { k -> val m = d.items[k]; MetaTile(m, "cg:$k") { nav.push(Screen.StreamDetail(m)) } }
            }
        }
    }
}

@Composable
fun AddonSearchScreen() {
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val kb = LocalSoftwareKeyboardController.current
    val fm = LocalFocusManager.current
    val d = kept("find") { StreamData() }
    val addons by Addons.list.collectAsStateWithLifecycle()
    LaunchedEffect(d.text, addons) {
        val t = d.text.trim()
        if (t.length < 2) { d.rows = emptyList(); d.asked = ""; return@LaunchedEffect }
        if (t != d.asked) { delay(600); d.rows = rows(addons.orEmpty()) { it.searchable }; d.asked = t }
        d.rows.filter { it.items == null }.forEach { r -> launch { r.failed = false; try { r.items = Addons.page(r.addon, r.cat, search = t) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { r.failed = true } } }
    }
    val shown = d.rows.filter { !it.items.isNullOrEmpty() }
    val busy = d.rows.any { it.items == null && !it.failed }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(top = 16.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = side()), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Back()
            Field(d.text, { d.text = it }, "Film ou série dans tes addons", Modifier.weight(1f), action = ImeAction.Search) { kb?.hide(); if (tv) fm.moveFocus(FocusDirection.Down) }
        }
        when {
            d.asked.isEmpty() -> Message("Que veux-tu regarder ?", "La recherche interroge tous tes addons actifs.")
            shown.isEmpty() && busy -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
            shown.isEmpty() -> Message("Aucun résultat", if (d.rows.isEmpty()) "Aucun de tes addons actifs ne permet la recherche." else if (d.rows.all { it.failed }) "Tes addons n'ont pas répondu. Vérifie la connexion." else "Rien ne correspond à « ${d.asked} » dans tes addons.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { items(shown.size, { shown[it].id }) { ShelfOf(shown[it], 60, false) } }
        }
    }
}

@Composable
fun MetaFavBtn(m: Meta, key: String? = null) {
    val scope = rememberCoroutineScope()
    var on by remember(m.key) { mutableStateOf(false) }
    LaunchedEffect(m.key) { on = Addons.isMine(m) }
    Btn("Ma liste", if (on) Icons.Rounded.Check else Icons.Rounded.Add, key = key) { scope.launch { on = Addons.toggle(m) } }
}

private class SourceData { val list = mutableStateListOf<Stream>(); var done by mutableStateOf(false) }

/** Choix de la source d'un film ou d'un épisode. */
@Composable
fun SourcesScreen(plays: List<Play>, index: Int) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val c = LocalContext.current
    val p = plays[index]
    val d = kept("src") { SourceData() }
    var tries by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tries) { if (!d.done) { d.list.clear(); if (Addons.list.value == null) Addons.reload(); Addons.streams(p) { l -> Repo.scope.launch { d.list += l } }; withFrameNanos { }; d.done = true } }
    val ok = d.list.filter { !it.torrent }
    val torrents = d.list.count { it.torrent }
    if (tv) LaunchedEffect(ok.isEmpty(), d.done) { if (ok.isNotEmpty()) entry.default("so:0") else if (d.done) entry.default("so:none") }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(side(), 16.dp, side(), 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Back()
                T(p.title, if (tv) 22.sp else 30.sp, weight = FontWeight.ExtraBold, lines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(listOf(p.sub, "Choisis une source").filter { it.isNotEmpty() }.joinToString("  "), 15.sp, Sub)
                    if (!d.done) CircularProgressIndicator(Modifier.size(18.dp), Accent, 2.dp)
                }
                if (note != null) T(note!!, 15.sp, Warn)
            }
        }
        items(ok.size) { k ->
            val s = ok[k]
            Column(
                Modifier.fillMaxWidth().widthIn(max = 900.dp).press("so:$k", 8.dp, 1.01f) {
                    if (s.url.isNotEmpty()) nav.push(Screen.Watch(plays, index, s))
                    else runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.outside)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { note = "Aucune application de cet appareil ne sait ouvrir ce lien." }
                }.background(Surf).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp),
            ) {
                T(s.name.replace('\n', ' ').ifEmpty { s.addon }, if (tv) 14.sp else 17.sp, weight = FontWeight.SemiBold, lines = 1)
                if (s.about.isNotEmpty()) T(s.about, if (tv) 12.sp else 14.sp, Sub, lines = 4)
                T(s.addon + if (s.url.isEmpty()) ", s'ouvre dans une autre application" else "", 12.sp, Sub, lines = 1)
            }
        }
        if (d.done) item {
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
                if (torrents > 0) T(if (torrents == 1) "1 source torrent non affichée : Séance ne lit pas les torrents." else "$torrents sources torrent non affichées : Séance ne lit pas les torrents.", 14.sp, Sub)
                if (ok.isEmpty()) {
                    if (torrents == 0) T(if (Addons.hasStreams(p)) "Aucune source trouvée. Elle n'existe pas encore, ou un addon n'a pas répondu." else "Aucun de tes addons actifs ne fournit de lecture pour ce titre. Ajoute un addon de sources.", 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Btn("Réessayer", primary = true, key = "so:none") { d.done = false; tries++ }; Btn("Mes addons") { nav.push(Screen.Addons) } }
                }
            }
        }
    }
}

@Composable
fun AddonsScreen() {
    val tv = LocalTv.current
    val entry = LocalEntry.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val kb = LocalSoftwareKeyboardController.current
    val addons by Addons.list.collectAsStateWithLifecycle()
    val cloud by Cloud.state.collectAsStateWithLifecycle()
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { if (Addons.list.value == null) Addons.reload() }
    if (tv) LaunchedEffect(Unit) { entry.default("ad:add") }
    fun go() {
        if (busy || link.isBlank()) return
        busy = true; error = null; kb?.hide()
        scope.launch { error = Addons.add(link); busy = false; if (error == null) link = "" }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = side(), vertical = 16.dp), Arrangement.spacedBy(14.dp)) {
        Back()
        T("Addons de streaming", 28.sp, weight = FontWeight.ExtraBold)
        T(if (cloud.linked) "Un addon ajouté ici apparaît aussi sur tes autres appareils associés." else "Colle le lien d'un addon Stremio, celui qui finit par manifest.json.", color = Sub)
        Field(link, { link = it }, "Lien de l'addon", Modifier.widthIn(max = 700.dp).fillMaxWidth(), KeyboardType.Uri, action = ImeAction.Go) { go() }
        if (error != null) T(error!!, 15.sp, Warn)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (busy) "Vérification" else "Ajouter", Icons.Rounded.Add, true, "ad:add") { go() }
            if (!cloud.linked) Btn("Synchroniser mes appareils", key = "ad:cloud") { nav.push(Screen.CloudSync) }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), Accent, 2.dp)
        }
        addons.orEmpty().forEach { a ->
            key(a.base) {
                Column(Modifier.widthIn(max = 900.dp).fillMaxWidth().background(Surf).padding(16.dp), Arrangement.spacedBy(8.dp)) {
                    T(a.name, 18.sp, weight = FontWeight.Bold, lines = 1)
                    if (a.about.isNotEmpty()) T(a.about, 14.sp, Sub, lines = 2)
                    // Le chemin peut contenir une clé personnelle : seul le site est affiché.
                    T(a.base.substringAfter("://").substringBefore('/').substringAfter('@') + (if (a.p2p) ", utilise des torrents, que Séance ne lit pas" else "") + (if (a.catalogs.isEmpty() && a.resources.any { it.name == "stream" }) ". Sans catalogue : fournit seulement des sources aux titres d'autres addons." else ""), 13.sp, Sub, lines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (ask == a.base) { Chip("Annuler", false, "ad:no") { ask = null }; Chip(if (cloud.linked) "Supprimer partout" else "Supprimer", true, "ad:yes") { ask = null; entry.pending = "ad:add"; scope.launch { Addons.remove(a) } } }
                        else { Chip(if (a.on) "Activé" else "Désactivé", a.on, "ad:on:${a.base}") { scope.launch { Addons.enable(a, !a.on) } }; Chip("Supprimer", false, "ad:del:${a.base}") { ask = a.base; entry.pending = "ad:no" } }
                    }
                }
            }
        }
    }
}

@Composable
fun CloudScreen() {
    val s by Cloud.state.collectAsStateWithLifecycle()
    val entry = LocalEntry.current
    val tv = LocalTv.current
    val scope = rememberCoroutineScope()
    val window = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { Cloud.answer(it.data) }
    val c = LocalContext.current
    val accounts = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { Cloud.connect(it.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)) }
    LaunchedEffect(s.ask) { s.ask?.let { Cloud.shown(); window.launch(IntentSenderRequest.Builder(it.intentSender).build()) } }
    if (tv) LaunchedEffect(s.linked, s.code != null) { entry.pending = if (s.code != null) "cl:no" else if (s.linked) "cl:now" else "cl:go" }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = side(), vertical = 16.dp).widthIn(max = 760.dp), Arrangement.spacedBy(14.dp)) {
        Back()
        T("Synchronisation", 28.sp, weight = FontWeight.ExtraBold)
        T("Addons, listes, reprises, catégories masquées et intros suivent sur tous tes appareils associés au même compte Google. Séance range ces données dans le fichier seance-synchro.json de ton Drive et n'a accès à aucun autre fichier. Tes identifiants IPTV restent sur chaque appareil.", color = Sub)
        when {
            !Cloud.ready -> T("La synchronisation demande les services Google, absents ou trop anciens sur cet appareil. Le reste de Séance fonctionne normalement.", color = Warn)
            s.code != null -> {
                val k = s.code!!
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Qr(k.link, Modifier.size(190.dp))
                    Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                        T("Scanne ce QR code avec ton téléphone, puis vérifie que la page affiche ce code :")
                        T(k.code, 36.sp, weight = FontWeight.ExtraBold, lines = 1)
                        T("Sans QR code, ouvre ${k.url.removePrefix("https://").removePrefix("www.")} et saisis-le.", 14.sp, Sub)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!tv) Btn("Ouvrir la page Google", primary = true) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(k.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    Btn("Annuler", key = "cl:no") { Cloud.cancel() }
                    CircularProgressIndicator(Modifier.size(24.dp), Accent, 2.dp)
                }
            }
            s.linked -> {
                T(if (s.busy) "Synchronisation en cours" else if (s.last > 0) "Synchronisé à " + DateFormat.getTimeInstance(DateFormat.SHORT, Locale.FRANCE).format(Date(s.last)) else "Appareil associé")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Btn("Synchroniser maintenant", primary = true, key = "cl:now") { scope.launch { Cloud.sync() } }; Btn("Dissocier cet appareil", key = "cl:out") { Cloud.disconnect() } }
            }
            else -> Btn(if (s.busy) "Connexion à Google" else "Associer avec Google", primary = true, key = "cl:go") { if (!s.busy) { if (Cloud.services) accounts.launch(Cloud.chooser()) else Cloud.byCode() } }
        }
        if (s.error != null) T(s.error!!, color = Warn)
    }
}

/** Fond blanc et marge compris : sans eux, beaucoup de téléphones ne lisent pas le code. */
@Composable
private fun Qr(text: String, modifier: Modifier) {
    val m = remember(text) { com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 4)) }
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(androidx.compose.ui.graphics.Color.White)
        val c = kotlin.math.floor(size.width / m.width); val o = (size.width - c * m.width) / 2
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) drawRect(androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.geometry.Offset(o + x * c, o + y * c), androidx.compose.ui.geometry.Size(c, c))
    }
}
