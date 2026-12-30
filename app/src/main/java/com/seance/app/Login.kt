package com.seance.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun LoginScreen(leave: (() -> Unit)? = null) {
    val entry = LocalEntry.current
    val tv = LocalTv.current
    val now = remember { Repo.account.value }
    var m3u by remember { mutableStateOf(now?.isM3u == true) }
    var server by remember { mutableStateOf(now?.server.orEmpty()) }
    var user by remember { mutableStateOf(now?.user.orEmpty()) }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf(now?.m3u.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var google by remember { mutableStateOf(false) }
    if (google) { CloudScreen { google = false }; return }
    LaunchedEffect(Unit) { entry.default(if (Cloud.ready && leave == null) "google" else "xt") }
    fun go() {
        if (busy) return
        if (if (m3u) link.isBlank() else server.isBlank() || user.isBlank() || pass.isBlank()) { error = tr(R.string.fill_all); return }
        busy = true; error = null
        Repo.scope.launch {
            error = Repo.login(server, user, pass, if (m3u) link else "")
            busy = false
            if (error == null) { Repo.sync(); if (Repo.account.value == now) leave?.invoke() }
        }
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(if (tv) 8.dp else 14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        T(if (leave == null) "Séance" else tr(R.string.change_account), if (tv) 30.sp else 44.sp, weight = FontWeight.ExtraBold)
        T(tr(if (leave == null) R.string.login_intro else R.string.change_text), if (tv) 13.sp else 16.sp, Sub)
        if (Cloud.ready && leave == null) {
            Btn(tr(R.string.restore_google), primary = true, key = "google") { google = true }
            T(tr(R.string.restore_hint), if (tv) 12.sp else 15.sp, Sub)
        }
        Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) { Chip("Xtream Codes", !m3u, "xt") { m3u = false }; Chip(tr(R.string.m3u_link), m3u, "m3") { m3u = true } }
        val w = Modifier.widthIn(max = 460.dp).fillMaxWidth()
        if (m3u) Field(link, { link = it }, tr(R.string.playlist_link), w, KeyboardType.Uri, action = ImeAction.Go) { go() }
        else {
            Field(server, { server = it }, tr(R.string.server_hint), w, KeyboardType.Uri)
            Field(user, { user = it }, tr(R.string.username), w)
            Field(pass, { pass = it }, tr(R.string.password), w, KeyboardType.Password, !show, ImeAction.Go) { go() }
        }
        if (error != null) T(error!!, 15.sp, androidx.compose.ui.graphics.Color(0xFFFF9A9D), modifier = Modifier.widthIn(max = 460.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (busy) tr(R.string.connecting) else tr(R.string.connect), primary = true, key = "go") { go() }
            if (leave != null) Btn(tr(R.string.cancel), key = "back") { leave() }
            if (!m3u) Btn(if (show) tr(R.string.hide) else tr(R.string.show_password), key = "show") { show = !show }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), Accent, 2.dp)
        }
    }
}

@Composable
fun SettingsScreen() {
    val nav = LocalNav.current
    val sync by Repo.syncing.collectAsStateWithLifecycle()
    val error by Repo.syncError.collectAsStateWithLifecycle()
    val rev by Repo.rev.collectAsStateWithLifecycle()
    val a by Repo.account.collectAsStateWithLifecycle()
    var n by remember { mutableStateOf(listOf(0, 0, 0)) }
    var ask by remember { mutableStateOf(false) }
    LaunchedEffect(rev) { n = Repo.io { listOf(LIVE, MOVIE, SERIES).map { count(it, null) } } }
    Column(Modifier.fillMaxSize().padding(horizontal = side()).padding(top = topPad() + 12.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        T(tr(R.string.settings), 28.sp, weight = FontWeight.ExtraBold)
        T(if (a?.isM3u == true) tr(R.string.connected_m3u) else tr(R.string.connected_xtream, a?.user.orEmpty()))
        T(tr(R.string.counts, Texts.count(n[0]), Texts.count(n[1]), Texts.count(n[2])), color = Sub)
        val last = remember(sync) { Repo.lastSync }
        T(sync ?: if (last == 0L) tr(R.string.never_updated) else tr(R.string.updated_on, Texts.day(last)), color = Sub)
        if (error != null) T(error!!, color = androidx.compose.ui.graphics.Color(0xFFFF9A9D))
        Btn(tr(R.string.change_account), key = "account") { nav.push(Screen.EditAccount) }
        Btn(tr(R.string.pick_countries), key = "pick") { nav.push(Screen.Filter) }
        Btn(tr(R.string.streaming_addons), key = "addons") { nav.push(Screen.Addons) }
        Btn(tr(R.string.device_sync), key = "cloud") { nav.push(Screen.CloudSync) }
        Btn(tr(R.string.update_catalogue), key = "sync") { Repo.sync() }
        RatingsKey()
        if (Texts.selectable) {
            val c = androidx.compose.ui.platform.LocalContext.current
            val cur = remember { Texts.chosen(c) }
            T(tr(R.string.language), 18.sp, weight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to tr(R.string.device_language), "en" to "English", "fr" to "Français", "ar" to "العربية").forEach { (tag, name) -> Chip(name, cur == tag, "lang:$tag") { if (cur != tag) { Repo.stamp("lang_at"); Texts.choose(c, tag); Cloud.changed(Settings.LANGUAGE) } } }
            }
        }
        if (!ask) Btn(tr(R.string.log_out), key = "out") { ask = true }
        else {
            T(tr(R.string.log_out_text))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Btn(tr(R.string.cancel), key = "no") { ask = false }; Btn(tr(R.string.log_out_confirm), primary = true, key = "yes") { Repo.logout() } }
        }
    }
}

@Composable
private fun RatingsKey() {
    var key by remember { mutableStateOf(Ratings.key) }
    var state by remember { mutableStateOf(if (Ratings.key.isEmpty()) "" else tr(R.string.omdb_on)) }
    var busy by remember { mutableStateOf(false) }
    fun save() {
        if (busy) return
        busy = true
        Repo.scope.launch { state = Ratings.setKey(key) ?: if (Ratings.key.isEmpty()) "" else tr(R.string.omdb_on); busy = false }
    }
    T(tr(R.string.omdb_title), 18.sp, weight = FontWeight.Bold)
    T(tr(R.string.omdb_help), color = Sub)
    Field(key, { key = it }, tr(R.string.omdb_key), Modifier.widthIn(max = 460.dp).fillMaxWidth(), action = ImeAction.Done) { save() }
    Btn(tr(R.string.save), key = "omdb") { save() }
    if (state.isNotEmpty()) T(state, color = Sub)
}
