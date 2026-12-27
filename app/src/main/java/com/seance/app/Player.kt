package com.seance.app

import android.content.Context
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lecteur unique d'un écran : essaie chaque adresse, puis relance avant d'afficher une erreur. */
private const val AGENT = "Seance/1.0"

@OptIn(UnstableApi::class)
class Engine(c: Context) {
    @Volatile private var live = false
    /** Un fichier muet est abandonné après huit secondes, une fois la réponse commencée ; le direct garde le délai normal. */
    private val web = OkHttpDataSource.Factory(Repo.http.newBuilder().addNetworkInterceptor { c -> c.proceed(c.request()).also { if (!live) c.connection()?.socket()?.soTimeout = 8000 } }.build()).setUserAgent(AGENT)
    private val steady = androidx.media3.datasource.DataSource.Factory { web.createDataSource().let { if (live) it else SteadySource(it) } }
    val exo: ExoPlayer = ExoPlayer.Builder(c, DefaultRenderersFactory(c).setEnableDecoderFallback(true))
        // Part tout de suite sur une bonne qualité quand le flux en propose plusieurs.
        .setBandwidthMeter(DefaultBandwidthMeter.Builder(c).setInitialBitrateEstimate(20_000_000).build())
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(c, steady)))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 40_000, 1_500, 3_000).setTargetBufferBytes(if (isTv(c)) 56 shl 20 else 96 shl 20).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true).build()
    var playing by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var ended by mutableStateOf(false); private set
    var tracks by mutableStateOf(Tracks.EMPTY); private set
    /** Définition, cadence et format réellement lus. */
    var quality by mutableStateOf(""); private set
    private var stalls = 0
    private fun describe() {
        val f = exo.videoFormat ?: return
        if (f.height <= 0) return
        val name = when { f.width >= 3800 -> "4K"; f.width >= 2500 -> "1440p"; f.width >= 1900 -> "1080p"; f.width >= 1200 -> "720p"; else -> "${f.height}p" }
        val size = f.frameRate.takeIf { it > 1 }?.let { tr(R.string.fps, name, Math.round(it)) } ?: name
        val codec = when (f.sampleMimeType) { "video/hevc" -> "HEVC"; "video/avc" -> "H.264"; "video/av01" -> "AV1"; "video/mpeg2" -> "MPEG-2"; "video/dolby-vision" -> "Dolby Vision"; else -> "" }
        val hdr = if (f.colorInfo != null && androidx.media3.common.ColorInfo.isTransferHdr(f.colorInfo)) "HDR" else ""
        quality = listOf(size, codec, hdr).filter { it.isNotEmpty() }.joinToString("  ")
    }
    private var urls = emptyList<String>()
    private var subs = emptyList<Subs>()
    private var addon = false
    private var hls = false
    private var attempt = 0
    private var start = 0L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(v: Boolean) { playing = v; if (v) { attempt = 0; error = null } }
            override fun onPlaybackStateChanged(s: Int) { loading = s == Player.STATE_BUFFERING; ended = s == Player.STATE_ENDED && !live; if (s == Player.STATE_ENDED && live) again(null) }
            override fun onTracksChanged(t: Tracks) { tracks = t; describe() }
            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) = describe()
            override fun onPlayerError(e: PlaybackException) = again(e)
        })
        // Journal technique : ni adresse ni titre.
        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(t: AnalyticsListener.EventTime, name: String, at: Long, ms: Long) { Log.i("SeanceVideo", "décodeur $name") }
            override fun onDroppedVideoFrames(t: AnalyticsListener.EventTime, n: Int, ms: Long) { Log.i("SeanceVideo", "images perdues $n en $ms ms") }
            override fun onRenderedFirstFrame(t: AnalyticsListener.EventTime, o: Any, ms: Long) { Log.i("SeanceVideo", "première image, $quality") }
            override fun onPlaybackStateChanged(t: AnalyticsListener.EventTime, s: Int) { if (s == Player.STATE_BUFFERING) Log.i("SeanceVideo", "attente ${++stalls}, tampon ${t.totalBufferedDurationMs} ms") }
        })
    }

    /** Attend une adresse, sans rien garder de la vidéo précédente. */
    fun hold() { main.removeCallbacksAndMessages(null); exo.stop(); exo.clearMediaItems(); urls = emptyList(); error = null; loading = true; quality = "" }
    fun fail(m: String) { loading = false; error = m }
    fun open(u: List<String>, isLive: Boolean, from: Long = 0, src: Stream? = null, texts: List<Subs> = emptyList()) {
        main.removeCallbacksAndMessages(null)
        val h = src?.headers.orEmpty()
        web.setUserAgent(h.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: AGENT)
        web.setDefaultRequestProperties(h.filterKeys { !it.equals("User-Agent", true) && !it.equals("Range", true) && !it.equals("Host", true) })
        subs = texts; addon = src != null; hls = false
        urls = u; live = isLive; attempt = 0; start = from; error = null; ended = false; quality = ""; stalls = 0
        load()
    }
    private var away = false
    private fun load() {
        if (away) return
        val u = urls.getOrNull(attempt % urls.size.coerceAtLeast(1)) ?: run { error = tr(R.string.no_address); return }
        loading = true
        val m = MediaItem.Builder().setUri(u).setSubtitleConfigurations(subs.map { s ->
            val path = s.url.substringBefore('?').lowercase()
            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(s.url)).setLanguage(s.lang).setLabel(s.label.ifEmpty { null })
                .setMimeType(if (path.endsWith(".vtt")) "text/vtt" else if (path.endsWith(".ass") || path.endsWith(".ssa")) "text/x-ssa" else "application/x-subrip").build()
        })
        if (hls) m.setMimeType("application/x-mpegURL")
        exo.setMediaItem(m.build(), if (live) C.TIME_UNSET else start)
        exo.prepare(); exo.playWhenReady = true
    }
    private fun again(e: PlaybackException?) {
        if (e?.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { exo.seekToDefaultPosition(); exo.prepare(); return }
        if (!live && exo.currentPosition > 0) start = exo.currentPosition
        // Un flux HLS sans extension n'est pas reconnu du premier coup, et un sous-titre fautif ne doit pas bloquer la vidéo.
        if (addon && !hls && e?.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) { hls = true; load(); return }
        if (addon && subs.isNotEmpty() && e != null) { subs = emptyList(); hls = false; load(); return }
        val code = (e?.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        attempt++
        val max = if (live) urls.size + 2 else if (code != null) 1 else 3
        if (attempt < max) { loading = true; main.postDelayed(::load, if (attempt < urls.size) 0 else 1500); return }
        loading = false
        error = when {
            addon && code != null -> tr(R.string.source_dead, code)
            code == 401 || code == 403 || code == 429 || code == 458 -> tr(R.string.play_denied, code)
            code != null -> tr(R.string.unavailable, code)
            e == null -> tr(R.string.stream_cut)
            e.errorCode in 2000..2999 -> tr(R.string.stream_silent)
            e.errorCode in 3000..4999 -> tr(R.string.bad_format)
            else -> tr(R.string.play_failed_why, e.errorCodeName)
        }
    }
    fun retry() { attempt = 0; error = null; load() }
    fun pauseForBackground() { away = true; main.removeCallbacksAndMessages(null); if (!live && exo.currentPosition > 0) start = exo.currentPosition; exo.stop() }
    fun back() { away = false; if (urls.isNotEmpty() && exo.playbackState == Player.STATE_IDLE && error == null) load() }
    fun release() { main.removeCallbacksAndMessages(null); exo.release() }
}

@Composable
fun rememberEngine(): Engine {
    val c = LocalContext.current.applicationContext
    val e = remember { Engine(c) }
    DisposableEffect(e) { onDispose { e.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { e.pauseForBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { e.back() }
    return e
}

@OptIn(UnstableApi::class)
@Composable
fun Surface(e: Engine, modifier: Modifier) = AndroidView({ c ->
    PlayerView(c).apply { useController = false; player = e.exo; setShutterBackgroundColor(android.graphics.Color.BLACK); isFocusable = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS }
}, modifier, onRelease = { it.player = null })

private fun clock(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(java.util.Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(java.util.Locale.ROOT, s / 60, s % 60) }

@Composable
fun RoundBtn(icon: ImageVector, label: String, key: String? = null, onClick: () -> Unit) {
    val s = if (LocalTv.current) 42.dp else 52.dp
    Box(Modifier.size(s).press(key, 26.dp, 1.1f, onClick = onClick).background(Color(0xB3141112)), Alignment.Center) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(s * .52f)) }
}

@Composable
fun WatchScreen(list: List<Play>, index: Int, pick: Stream? = null) {
    val nav = LocalNav.current
    val tv = LocalTv.current
    val e = rememberEngine()
    var idx by kept("idx") { mutableIntStateOf(index) }
    val p = list[idx]
    var ui by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    /** Source d'addon en cours, et la vidéo à laquelle elle correspond. */
    var src by kept("src") { mutableStateOf(pick?.let { list[index].id to it }) }
    var round by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0) }
    var dur by remember { mutableLongStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val root = remember { FocusRequester() }
    val bar = remember { FocusRequester() }
    fun save(tell: Boolean = true) { val d = e.exo.duration; if (d > 0 && e.exo.currentPosition > 0) Repo.saveProgress(p, e.exo.currentPosition, d, tell) }
    var card by remember { mutableStateOf(true) }
    var intro by remember { mutableStateOf<Intro?>(null) }
    /** Durée du générique de fin de cette saison, apprise quand on passe à la suite avant la fin. */
    var credits by remember { mutableLongStateOf(30_000) }
    var skip by remember { mutableStateOf(true) }
    var learn by remember { mutableStateOf<Long?>(null) }
    var target by remember { mutableLongStateOf(0) }
    val season = "${p.series}/${p.sub.substringBefore(' ')}"
    val hasIntro = p.series.isNotEmpty() && (p.kind == EPISODE || p.sub.startsWith("S") && p.ext != "movie" && list.size > 1)
    fun jump(to: Long) { val d = e.exo.duration; if (d > 0) { target = to.coerceIn(0, d - 1000); e.exo.seekTo(target); pos = target }; poke++ }
    fun seek(by: Long) = jump(e.exo.currentPosition + (if (learn != null) by.coerceIn(-5000, 5000) else by))
    /** Saute l'intro connue, ou 85 secondes la première fois, puis retient l'endroit où la lecture reprend. */
    fun skipIntro() {
        val at = e.exo.currentPosition; val i = intro
        val inside = i != null && at >= i.start - 3000 && at < i.end
        learn = if (inside) i!!.start else at
        skip = false; ui = false; e.exo.play()
        jump(if (inside) i!!.end else at + (i?.let { it.end - it.start } ?: 85_000))
    }
    fun toggle() { if (e.exo.isPlaying) e.exo.pause() else e.exo.play(); poke++ }
    fun go(k: Int) { save(); idx = k; poke++ }

    LaunchedEffect(p.id, round) {
        pos = 0; dur = 0; card = true; skip = true; learn = null
        intro = if (hasIntro) Repo.io { intro(season) } else null
        credits = if (hasIntro) Repo.io { intro("$season/fin") }?.start ?: 30_000 else 30_000
        val r = Repo.io { progress(p.kind, p.id) }
        val from = r?.pos?.takeIf { it < r.dur * 95 / 100 } ?: 0
        if (p.kind != ADDON) { e.open(listOf(Repo.vodUrl(p)), false, from); return@LaunchedEffect }
        e.hold()
        val s = src?.takeIf { it.first == p.id }?.second ?: Proto.follow(Addons.streams(p), src?.second)?.also { src = p.id to it }
        if (s == null) { e.fail(tr(R.string.no_source_for, p.label.ifEmpty { tr(R.string.this_title) })); return@LaunchedEffect }
        // Les sous-titres ne retardent pas la lecture plus de quatre secondes.
        val t = kotlinx.coroutines.withTimeoutOrNull(4000) { Addons.subtitles(p, s) } ?: s.subs
        e.open(listOf(s.url), p.ext == "tv", from, s, t)
    }
    LaunchedEffect(e, p.id) {
        var n = 0
        while (true) { if (drag == null) pos = e.exo.currentPosition; dur = e.exo.duration.coerceAtLeast(0); delay(500); if (++n % 20 == 0 && e.playing) save(false) }
    }
    LaunchedEffect(learn, target) {
        val s = learn ?: return@LaunchedEffect
        delay(8000)
        if (target - s in 5_000L..300_000L) { val i = Intro(s.coerceAtLeast(0), target); intro = i; Repo.io { setIntro(season, i) } }
        learn = null
    }
    DisposableEffect(p.id) { onDispose { runCatching { save() } } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { save() }
    LaunchedEffect(e.ended) { if (e.ended) { if (idx < list.lastIndex) go(idx + 1) else { save(); nav.pop() } } }
    val left = dur - pos
    val nextOn = card && idx < list.lastIndex && dur > 120_000 && pos > 0 && left <= credits && !menu && e.error == null
    val skipOn = !nextOn && skip && !menu && e.error == null && intro?.let { pos >= it.start - 1500 && pos < it.end - 3000 } == true
    LaunchedEffect(ui, poke, e.playing, menu) { if (ui && e.playing && !menu) { delay(4000); ui = false } }
    LaunchedEffect(ui, menu, e.error) { if (tv && !menu && e.error == null) { withFrameNanos { }; runCatching { if (ui) bar.requestFocus() else root.requestFocus() } } }
    BackHandler { when { menu -> menu = false; ui && e.playing && tv -> ui = false; nextOn && !ui -> card = false; skipOn && !ui -> skip = false; else -> nav.pop() } }

    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(root)
            .onPreviewKeyEvent { k ->
                if (k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                poke++
                if (k.key == Key.MediaPlayPause) { toggle(); ui = true; return@onPreviewKeyEvent true }
                if (ui || menu || e.error != null) return@onPreviewKeyEvent false
                val step = if (k.nativeKeyEvent.repeatCount > 8) 30_000L else 10_000L
                when (k.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (k.nativeKeyEvent.repeatCount == 0) { if (nextOn) go(idx + 1) else if (skipOn) skipIntro() else { toggle(); ui = true } }; true }
                    Key.DirectionLeft, Key.MediaRewind -> { seek(-step); ui = true; true }
                    Key.DirectionRight, Key.MediaFastForward -> { seek(step); ui = true; true }
                    Key.DirectionUp, Key.DirectionDown -> { ui = true; true }
                    else -> false
                }
            }.focusable()
            .pointerInput(Unit) { detectTapGestures(onTap = { ui = !ui; poke++ }, onDoubleTap = { if (it.x < size.width / 2) seek(-10_000) else seek(10_000) }) },
    ) {
        Surface(e, Modifier.fillMaxSize())
        if (e.loading && e.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), Accent)
        if (e.error != null) Failure(e.error!!, { if (p.kind == ADDON && src?.first != p.id) round++ else e.retry() }) { nav.pop() }
        else if (ui) {
            Box(Modifier.fillMaxSize().background(Color(0x73000000)))
            Row(Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(side(), 20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                if (!tv) RoundBtn(Icons.AutoMirrored.Rounded.ArrowBack, tr(R.string.back)) { nav.pop() }
                Column { T(p.title, if (tv) 20.sp else 24.sp, weight = FontWeight.Bold, lines = 1); listOf(p.label, e.quality).filter { it.isNotEmpty() }.let { if (it.isNotEmpty()) T(it.joinToString("  "), 15.sp, Sub, lines = 1) } }
            }
            if (!tv && !e.loading) Ltr { Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(36.dp)) {
                RoundBtn(Ico.Rewind, tr(R.string.rewind_10)) { seek(-10_000) }
                RoundBtn(if (e.playing) Ico.Pause else Icons.Rounded.PlayArrow, if (e.playing) tr(R.string.pause) else tr(R.string.play)) { toggle() }
                RoundBtn(Ico.Forward, tr(R.string.forward_10)) { seek(10_000) }
            } }
            Column(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(side(), 18.dp), Arrangement.spacedBy(8.dp)) {
                var hot by remember { mutableStateOf(false) }
                val f = drag ?: if (dur > 0) pos.toFloat() / dur else 0f
                Ltr { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    T(clock(if (drag != null) (drag!! * dur).toLong() else pos), 14.sp)
                    BoxWithConstraints(
                        Modifier.weight(1f).height(if (tv) 28.dp else 48.dp).focusRequester(bar).onFocusChanged { hot = it.isFocused }
                            .onKeyEvent { k ->
                                val step = if (k.nativeKeyEvent.repeatCount > 8) 30_000L else 10_000L
                                when (k.key) {
                                    Key.DirectionLeft -> { if (k.type == KeyEventType.KeyDown) seek(-step); true }
                                    Key.DirectionRight -> { if (k.type == KeyEventType.KeyDown) seek(step); true }
                                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (k.type == KeyEventType.KeyDown) toggle(); true }
                                    else -> false
                                }
                            }.focusable()
                            .pointerInput(Unit) { detectTapGestures { o -> if (e.exo.duration > 0) jump((o.x / size.width * e.exo.duration).toLong()) } }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) }, onDragCancel = { drag = null },
                                    onDragEnd = { drag?.let { v -> if (e.exo.duration > 0) jump((v * e.exo.duration).toLong()) }; drag = null }) { c, _ -> drag = (c.position.x / size.width).coerceIn(0f, 1f); poke++ }
                            },
                        Alignment.CenterStart,
                    ) {
                        val d = if (hot || drag != null) 20.dp else 14.dp
                        Bar(f)
                        Box(Modifier.offset(x = (maxWidth - d) * f.coerceIn(0f, 1f)).size(d).clip(CircleShape).background(if (hot) Color.White else Accent))
                    }
                    T(clock(dur), 14.sp)
                } }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (tv) Btn(if (e.playing) tr(R.string.pause) else tr(R.string.play), if (e.playing) Ico.Pause else Icons.Rounded.PlayArrow) { toggle() }
                    Btn(tr(R.string.audio_subtitles), Ico.Subtitles) { menu = true }
                    if (hasIntro && pos < 15 * 60_000 && dur > 5 * 60_000) Btn(tr(R.string.skip_intro), Ico.Forward) { skipIntro() }
                    if (idx < list.lastIndex) Btn(tr(R.string.next_episode), Ico.SkipNext) {
                        val rest = left
                        if (hasIntro && dur > 10 * 60_000 && rest in 15_000L..300_000L) Repo.scope.launch { Repo.io { setIntro("$season/fin", Intro(rest, 0)) }; credits = rest }
                        go(idx + 1)
                    }
                }
            }
        }
        if (learn != null && !menu) T(if (tv) tr(R.string.learn_tv) else tr(R.string.learn_touch), if (tv) 14.sp else 16.sp,
            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(horizontal = side()).padding(top = if (ui) 84.dp else 20.dp).widthIn(max = 340.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(Color(0xE6141112)).padding(14.dp))
        // À la télécommande, OK lance l'action et Retour la ferme : la carte n'a pas besoin d'être ciblée.
        if (!ui && (nextOn || skipOn)) Column(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(side(), 28.dp).widthIn(max = 380.dp), Arrangement.spacedBy(10.dp), Alignment.End) {
            if (nextOn) {
                val n = list[idx + 1]
                Column(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(Color(0xE6141112)).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                    T(tr(R.string.next_in, clock(left.coerceAtLeast(0))), if (tv) 13.sp else 15.sp, Sub, lines = 1)
                    T(tr(R.string.pair, n.title, n.label), if (tv) 16.sp else 19.sp, weight = FontWeight.Bold, lines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn(tr(R.string.start), Icons.Rounded.PlayArrow, true) { go(idx + 1) }; if (!tv) Btn(tr(R.string.hide)) { card = false } }
                }
            } else Btn(tr(R.string.skip_intro), Ico.Forward, true) { skipIntro() }
        }
        if (menu) TrackMenu(e) { menu = false; poke++ }
    }
}

/** La lecture avance vers la droite dans toutes les langues. */
@Composable
private fun Ltr(content: @Composable () -> Unit) = CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr, content = content)

@Composable
fun Failure(text: String, retry: () -> Unit, close: (() -> Unit)?) {
    val entry = LocalEntry.current
    LaunchedEffect(Unit) { entry.pending = "err" }
    Box(Modifier.fillMaxSize().background(Bg)) {
        Message(tr(R.string.play_failed), text) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Btn(tr(R.string.retry), primary = true, key = "err", onClick = retry); if (close != null) Btn(tr(R.string.close), onClick = close) } }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun TrackMenu(e: Engine, close: () -> Unit) {
    val entry = LocalEntry.current
    LaunchedEffect(Unit) { entry.pending = "track:close" }
    val names = remember { androidx.media3.ui.DefaultTrackNameProvider(Repo.res()) }
    @Composable fun group(title: String, type: Int) {
        T(title, 18.sp, weight = FontWeight.Bold)
        val g = e.tracks.groups.filter { it.type == type }
        if (type == C.TRACK_TYPE_TEXT) {
            val off = g.none { it.isSelected }
            Chip(tr(R.string.subtitles_off), off, "t:off") { e.exo.trackSelectionParameters = e.exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build() }
        } else if (g.isEmpty()) T(tr(R.string.no_track), 14.sp, Sub)
        g.forEachIndexed { a, tg ->
            for (b in 0 until tg.length) if (tg.isTrackSupported(b)) Chip(names.getTrackName(tg.getTrackFormat(b)), tg.isTrackSelected(b), "t:$type:$a:$b") {
                e.exo.trackSelectionParameters = e.exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(tg.mediaTrackGroup, b)).build()
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).pointerInput(Unit) { detectTapGestures { close() } }) {
        Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(340.dp).background(Bg).pointerInput(Unit) { detectTapGestures { } }.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(10.dp)) {
            Btn(tr(R.string.close), key = "track:close", onClick = close)
            group(tr(R.string.audio), C.TRACK_TYPE_AUDIO)
            Spacer(Modifier.height(6.dp))
            group(tr(R.string.subtitles), C.TRACK_TYPE_TEXT)
        }
    }
}
