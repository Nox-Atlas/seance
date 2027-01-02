package com.seance.app

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Bundle
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath

class SeanceApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() { super.onCreate(); Repo.init(this) }
    override fun newImageLoader(context: coil3.PlatformContext): ImageLoader {
        val tv = isTv(this)
        return ImageLoader.Builder(this)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Repo.http })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(this, if (tv) .15 else .25).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img").toOkioPath()).maxSizeBytes(250L shl 20).build() }
            .crossfade(!tv)
            .apply { if (tv) decoderCoroutineContext(kotlinx.coroutines.Dispatchers.IO.limitedParallelism(2)) }.build()
    }
}

fun isTv(c: android.content.Context) = c.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
    (c.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

enum class Tab(@androidx.annotation.StringRes val label: Int, val icon: ImageVector? = null) {
    Home(R.string.tab_home), Live(R.string.live), Guide(R.string.tab_guide), Movies(R.string.movies), Series(R.string.series), Streaming(R.string.tab_streaming), Mine(R.string.my_list),
    Search(R.string.search, Icons.Rounded.Search), Settings(R.string.settings, Icons.Rounded.Settings)
}

sealed interface Screen {
    data class Root(val tab: Tab, val channel: Item? = null) : Screen
    data object Filter : Screen
    data object Languages : Screen
    data class Detail(val item: Item) : Screen
    data class Watch(val list: List<Play>, val index: Int, val pick: Stream? = null) : Screen
    data class StreamDetail(val meta: Meta) : Screen
    data class Sources(val list: List<Play>, val index: Int) : Screen
    data class CatalogGrid(val addon: Addon, val cat: Catalog) : Screen
    data class Search(val kind: Int) : Screen
    /** Toutes les reprises : [kind] limite aux films ou aux épisodes, null pour celles de l'accueil. */
    data class Resumes(val kind: Int?) : Screen
    data object AddonSearch : Screen
    data object Addons : Screen
    data object CloudSync : Screen
    data object EditAccount : Screen
}

class Nav {
    private var n = 0
    val stack = mutableStateListOf(Entry(Screen.Root(Tab.Home), 0))
    /** Lecteur du direct en plein écran : masque le menu. */
    var full by mutableStateOf(false)
    /** La loupe cherche d'abord dans le dernier onglet ouvert. */
    var kind = MOVIE
    fun push(s: Screen) { stack += Entry(s, ++n) }
    fun pop() {
        if (stack.size < 2) return
        stack.removeAt(stack.lastIndex)
        stack.last().let { it.pending = it.last }
    }
    fun tab(t: Tab, channel: Item? = null) {
        full = false
        when (t) { Tab.Live -> kind = LIVE; Tab.Movies -> kind = MOVIE; Tab.Series -> kind = SERIES; else -> {} }
        val cur = stack.last().screen
        if (cur is Screen.Root && cur.tab == t && channel == null) return
        // L'accueil reste au fond de la pile : Retour y ramène.
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (t != Tab.Home) stack += Entry(Screen.Root(t, channel), ++n)
    }
    /** Ouvre une reprise du lanceur au-dessus de l'accueil ; clé inconnue : l'accueil. */
    suspend fun resume(asked: String) {
        if (asked == "direct") { tab(Tab.Live); return }
        val page = asked.startsWith("fiche:")
        val e = Repo.io { Share.find(Repo.shared(), asked.removePrefix("fiche:")) }
        val r = e?.resume
        val item = if (page && r != null && r.play.kind != ADDON) Repo.io { if (r.play.kind == EPISODE) get(SERIES, r.play.series) else get(MOVIE, r.play.id) } else null
        val s = when {
            r == null -> null
            item != null -> Screen.Detail(item)
            r.play.kind == ADDON -> Screen.StreamDetail(Addons.of(r))
            // La liste des épisodes peut tarder : passé ce délai, l'épisode part seul.
            else -> Repo.scope.async { resumeScreen(r) }.let { withTimeoutOrNull(6000) { it.await() } } ?: Screen.Watch(listOf(r.play), 0)
        }
        tab(Tab.Home)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        stack.last().let { it.pending = it.last }
        if (s != null) push(s) else e?.channel?.let(::open)
    }
    fun open(i: Item) { if (i.kind == LIVE) tab(Tab.Live, i) else push(Screen.Detail(i)) }
}
val LocalNav = staticCompositionLocalOf<Nav> { error("sans navigation") }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))
        val tv = isTv(this)
        Repo.checkLanguage()
        if (savedInstanceState == null) ask(intent)
        setContent {
            MaterialTheme(darkColorScheme(primary = Accent, background = Bg, surface = Surf, onPrimary = Color.White)) {
                CompositionLocalProvider(LocalTv provides tv) { Root(tv && !spoken, asked, { asked = null }, ::immersive) }
            }
        }
    }
    private var spoken by mutableStateOf(false)
    /** Reprise demandée par le lanceur, en attente d'ouverture. */
    private var asked by mutableStateOf<String?>(null)
    private fun ask(i: Intent?) { Share.asked(i)?.let { if (Repo.account.value != null) asked = it } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); ask(intent) }
    override fun onStart() { super.onStart(); Repo.enrich(); Repo.syncIfOld(); Repo.warmGuide(); Cloud.start() }
    override fun onStop() { super.onStop(); Cloud.stop() }
    override fun onResume() {
        super.onResume()
        spoken = getSystemService(AccessibilityManager::class.java).getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN or AccessibilityServiceInfo.FEEDBACK_BRAILLE).isNotEmpty()
    }

    private fun immersive(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) { c.hide(WindowInsetsCompat.Type.systemBars()); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        else { c.show(WindowInsetsCompat.Type.systemBars()); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

@Composable
private fun Root(light: Boolean, asked: String?, done: () -> Unit, immersive: (Boolean) -> Unit) {
    val account by Repo.account.collectAsStateWithLifecycle()
    // Un simple outil de touches (Button Mapper) fait recalculer la description de tout l'écran à chaque trame :
    // elle n'est fournie sur TV que si un lecteur d'écran est actif.
    Box(Modifier.fillMaxSize().background(Bg).then(if (light && account != null) Modifier.clearAndSetSemantics { } else Modifier)) {
        if (account == null) {
            val e = remember { Entry(Screen.Root(Tab.Settings), -1) }
            CompositionLocalProvider(LocalEntry provides e) { LoginScreen() }
            return@Box
        }
        val nav = remember(account) { Nav() }
        val holder = rememberSaveableStateHolder()
        if (asked != null) {
            // Rien n'est affiché avant la vidéo : l'accueil chargerait ses rayons pour rien.
            LaunchedEffect(asked) { nav.resume(asked); done() }
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
            return@Box
        }
        val top = nav.stack.last()
        val s = top.screen
        val playing = s is Screen.Watch || nav.full
        LaunchedEffect(playing) { immersive(playing) }
        BackHandler(nav.stack.size > 1 && !nav.full) { nav.pop() }
        CompositionLocalProvider(LocalNav provides nav, LocalEntry provides top) {
            holder.SaveableStateProvider(top.id) {
                when (s) {
                    is Screen.Root -> when (s.tab) {
                        Tab.Home -> HomeScreen()
                        Tab.Live -> LiveScreen(s.channel)
                        Tab.Guide -> GuideScreen()
                        Tab.Movies -> BrowseScreen(MOVIE)
                        Tab.Series -> BrowseScreen(SERIES)
                        Tab.Streaming -> StreamingScreen()
                        Tab.Mine -> MineScreen()
                        Tab.Search -> SearchScreen(nav.kind)
                        Tab.Settings -> SettingsScreen()
                    }
                    is Screen.Filter -> FilterScreen()
                    is Screen.Languages -> LanguagesScreen()
                    is Screen.Detail -> DetailScreen(s.item)
                    is Screen.Watch -> WatchScreen(s.list, s.index, s.pick)
                    is Screen.StreamDetail -> DetailScreen(s.meta.item(), s.meta)
                    is Screen.Sources -> SourcesScreen(s.list, s.index)
                    is Screen.CatalogGrid -> CatalogScreen(s.addon, s.cat)
                    is Screen.Search -> SearchScreen(s.kind, true)
                    is Screen.Resumes -> ResumesScreen(s.kind)
                    is Screen.AddonSearch -> AddonSearchScreen()
                    is Screen.Addons -> AddonsScreen()
                    is Screen.CloudSync -> CloudScreen()
                    is Screen.EditAccount -> LoginScreen { nav.pop() }
                }
            }
            if (s is Screen.Root && !nav.full) TopBar(s.tab)
        }
    }
}

@Composable fun barHeight() = if (LocalTv.current) 56.dp else 72.dp
@Composable fun side() = if (LocalTv.current) 40.dp else 32.dp
/** Espace à laisser sous le menu, barre système comprise. */
@Composable fun topPad() = barHeight() + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

@Composable
private fun TopBar(cur: Tab) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val sync by Repo.syncing.collectAsStateWithLifecycle()
    // De droite à gauche, Android choisit au démarrage l'élément le plus à gauche, donc Réglages au lieu d'Accueil.
    val entry = LocalEntry.current
    remember(entry) { if (tv && cur == Tab.Home && Texts.rtl) entry.default("tab:0") }
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Bg.copy(alpha = .92f), Bg.copy(alpha = 0f)))).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(barHeight()).padding(horizontal = side() - 10.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Séance", if (tv) 18.sp else 24.sp, weight = FontWeight.ExtraBold, lines = 1, modifier = Modifier.padding(start = 10.dp, end = if (tv) 18.dp else 22.dp))
            LazyRow(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                items(Tab.entries.size) { k ->
                    val t = Tab.entries[k]
                    Column(Modifier.press("tab:$k", 8.dp, 1f) { nav.tab(t) }.height(if (tv) 36.dp else 48.dp).padding(horizontal = 12.dp).width(IntrinsicSize.Max), Arrangement.Center, Alignment.CenterHorizontally) {
                        if (t.icon != null) Icon(t.icon, tr(t.label), tint = if (t == cur) Accent else Color.White, modifier = Modifier.size(if (tv) 20.dp else 26.dp))
                        else {
                            T(tr(t.label), if (tv) 14.sp else 16.sp, weight = if (t == cur) FontWeight.Bold else FontWeight.Normal, lines = 1)
                            Box(Modifier.padding(top = 3.dp).height(3.dp).fillMaxWidth().background(if (t == cur) Accent else Color.Transparent))
                        }
                    }
                }
            }
            if (sync != null) {
                CircularProgressIndicator(Modifier.size(18.dp), Accent, 2.dp)
                T(sync!!, 13.sp, Sub, lines = 1, modifier = Modifier.padding(horizontal = 10.dp).widthIn(max = 200.dp))
            }
        }
    }
}
