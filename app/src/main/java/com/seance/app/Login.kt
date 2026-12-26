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
fun LoginScreen() {
    val entry = LocalEntry.current
    val tv = LocalTv.current
    var m3u by remember { mutableStateOf(false) }
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { entry.default("xt") }
    fun go() {
        if (busy) return
        if (if (m3u) link.isBlank() else server.isBlank() || user.isBlank() || pass.isBlank()) { error = "Remplis tous les champs."; return }
        busy = true; error = null
        Repo.scope.launch {
            error = Repo.login(server, user, pass, if (m3u) link else "")
            busy = false
            if (error == null) Repo.sync()
        }
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(if (tv) 8.dp else 14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        T("Séance", if (tv) 30.sp else 44.sp, weight = FontWeight.ExtraBold)
        T("Connecte ton abonnement. Tes identifiants restent chiffrés sur cet appareil.", if (tv) 13.sp else 16.sp, Sub)
        Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(8.dp)) { Chip("Xtream Codes", !m3u, "xt") { m3u = false }; Chip("Lien M3U", m3u, "m3") { m3u = true } }
        val w = Modifier.widthIn(max = 460.dp).fillMaxWidth()
        if (m3u) Field(link, { link = it }, "Lien de la liste", w, KeyboardType.Uri, action = ImeAction.Go) { go() }
        else {
            Field(server, { server = it }, "Serveur (http://adresse:port)", w, KeyboardType.Uri)
            Field(user, { user = it }, "Identifiant", w)
            Field(pass, { pass = it }, "Mot de passe", w, KeyboardType.Password, !show, ImeAction.Go) { go() }
        }
        if (error != null) T(error!!, 15.sp, androidx.compose.ui.graphics.Color(0xFFFF9A9D), modifier = Modifier.widthIn(max = 460.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (busy) "Connexion en cours" else "Se connecter", primary = true, key = "go") { go() }
            if (!m3u) Btn(if (show) "Masquer" else "Afficher le mot de passe", key = "show") { show = !show }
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
        T("Réglages", 28.sp, weight = FontWeight.ExtraBold)
        T(if (a?.isM3u == true) "Connexion par lien M3U" else "Connexion Xtream Codes, identifiant ${a?.user.orEmpty()}")
        T("%,d chaînes, %,d films, %,d séries".format(java.util.Locale.FRANCE, n[0], n[1], n[2]), color = Sub)
        val last = remember(sync) { Repo.lastSync }
        T(sync ?: if (last == 0L) "Catalogue jamais mis à jour en entier" else "Catalogue mis à jour le " + DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, java.util.Locale.FRANCE).format(Date(last)), color = Sub)
        if (error != null) T(error!!, color = androidx.compose.ui.graphics.Color(0xFFFF9A9D))
        Btn("Choisir les pays et catégories", key = "pick") { nav.push(Screen.Filter) }
        Btn("Addons de streaming", key = "addons") { nav.push(Screen.Addons) }
        Btn("Synchronisation entre appareils", key = "cloud") { nav.push(Screen.CloudSync) }
        Btn("Mettre à jour le catalogue", key = "sync") { Repo.sync() }
        if (!ask) Btn("Se déconnecter", key = "out") { ask = true }
        else {
            T("Se déconnecter efface de cet appareil le catalogue, tes listes, tes reprises et tes addons, et le dissocie de Google.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Btn("Annuler", key = "no") { ask = false }; Btn("Se déconnecter et effacer", primary = true, key = "yes") { Repo.logout() } }
        }
    }
}
