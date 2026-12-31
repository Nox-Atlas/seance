@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.seance.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Scale
import coil3.transform.Transformation
import kotlinx.coroutines.launch

val Bg = Color(0xFF141112)
val Surf = Color(0xFF2A2425)
val Sub = Color(0xFFC9C1C1)
val Accent = Color(0xFFE5484D)

val LocalTv = staticCompositionLocalOf { false }

/** Mémoire d'un écran : dernier élément ciblé et données déjà chargées, pour un retour instantané. */
class Entry(val screen: Screen, val id: Int) {
    var last: String? = null
    private var asked = 0L
    private val target = mutableStateOf<String?>(null)
    var pending: String?
        get() = target.value
        set(v) { target.value = v; asked = android.os.SystemClock.uptimeMillis() }
    /** Un ciblage automatique d'Android juste après une demande ne doit pas l'annuler. */
    fun focused(key: String) { if (pending == null || pending == key || android.os.SystemClock.uptimeMillis() - asked > 1500) { last = key; target.value = null } }
    val cache = HashMap<String, Any?>()
    fun default(key: String) { if (last == null && pending == null) pending = key }
}
val LocalEntry = compositionLocalOf<Entry> { error("hors écran") }

@Suppress("UNCHECKED_CAST")
@Composable
fun <T> kept(key: String, make: () -> T): T {
    val e = LocalEntry.current
    return remember(e, key) { e.cache.getOrPut(key, make) as T }
}

/** Élément activable au doigt et à la télécommande ; agrandi et cerclé de blanc quand il est ciblé. */
fun Modifier.press(key: String? = null, radius: Dp = 6.dp, zoom: Float = 1.07f, onFocus: (() -> Unit)? = null, ring: Color = Color.White, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val entry = LocalEntry.current
    val tv = LocalTv.current
    val fr = remember { FocusRequester() }
    // Animé sans recomposition : seul le dessin de l'élément est refait.
    val a = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    if (key != null && tv) LaunchedEffect(key, entry.pending) {
        if (entry.pending == key) { withFrameNanos { }; runCatching { fr.requestFocus() } }
    }
    // Appui long à la télécommande : l'action part au relâchement, pour ne pas valider la fenêtre qui s'ouvre.
    val held = remember { booleanArrayOf(false, false) }
    val long = if (onLong == null) Modifier else Modifier.onPreviewKeyEvent {
        if (it.key != Key.DirectionCenter && it.key != Key.Enter && it.key != Key.NumPadEnter) return@onPreviewKeyEvent false
        if (it.type == KeyEventType.KeyDown) {
            if (it.nativeKeyEvent.repeatCount == 0) { held[0] = true; held[1] = false } else if (held[0]) held[1] = true
        } else if (held[0]) { held[0] = false; if (held[1]) onLong() else onClick() }
        true
    }
    this
        .focusRequester(fr)
        .onFocusChanged {
            val to = if (it.isFocused) 1f else 0f
            if (a.targetValue != to) scope.launch { a.animateTo(to, tween(if (tv) 110 else 130)) }
            if (it.isFocused) { if (key != null) entry.focused(key); onFocus?.invoke() }
        }
        .then(long)
        // La mise à l'échelle vient après la cible du focus : sinon le zoom déplace la carte ciblée pendant le défilement et la page tremble.
        .then(if (onLong == null) Modifier.clickable(remember { MutableInteractionSource() }, if (tv) null else ripple(), role = Role.Button, onClick = onClick)
            else Modifier.combinedClickable(remember { MutableInteractionSource() }, if (tv) null else ripple(), role = Role.Button, onLongClick = onLong, onClick = onClick))
        .graphicsLayer {
            val s = 1 + (zoom - 1) * a.value; scaleX = s; scaleY = s
            if (tv) { shape = RoundedCornerShape(radius); clip = true }
        }
        .drawWithContent {
            drawContent()
            if (a.value > 0f) {
                val o = 3.dp.toPx()
                val m = if (tv) o / 2 else -o / 2
                drawRoundRect(ring, alpha = a.value, topLeft = androidx.compose.ui.geometry.Offset(m, m), size = androidx.compose.ui.geometry.Size(size.width - 2 * m, size.height - 2 * m), cornerRadius = CornerRadius(radius.toPx()), style = Stroke(o))
            }
        }
        .then(if (tv) Modifier else Modifier.clip(RoundedCornerShape(radius)))
}

@Composable
fun T(text: String, size: TextUnit = 16.sp, color: Color = Color.White, weight: FontWeight = FontWeight.Normal, lines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier, align: TextAlign? = null) =
    Text(text, modifier, color, size, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis, lineHeight = size * 1.25f, textAlign = align ?: if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left, style = Mixed)
/** Chaque texte suit le sens de sa propre langue, quelle que soit celle de l'app. */
private val Mixed = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content)

@Composable
fun Art(url: String, name: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    // Le titre n'est dessiné que si l'affiche manque.
    var missing by remember(url) { mutableStateOf(url.isEmpty()) }
    Box(modifier.background(Surf), Alignment.Center) {
        if (missing) T(name, 13.sp, Sub, lines = 3, modifier = Modifier.padding(8.dp), align = TextAlign.Center)
        if (url.isNotEmpty()) AsyncImage(url, name, Modifier.fillMaxSize(), contentScale = scale, onError = { missing = true })
    }
}

@Composable
fun Poster(i: Item?, key: String, modifier: Modifier, onFocus: (() -> Unit)? = null, note: String = "", onClick: () -> Unit) {
    Box(modifier.aspectRatio(2f / 3f).press(key, onFocus = onFocus) { if (i != null) onClick() }) {
        if (i == null) Box(Modifier.fillMaxSize().background(Surf)) else Art(i.icon, i.name, Modifier.fillMaxSize())
        if (note.isNotEmpty()) T(note, if (LocalTv.current) 11.sp else 13.sp, weight = FontWeight.ExtraBold, lines = 1, modifier = Modifier.padding(6.dp).background(Color(0xE6141112), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp))
    }
}

@Composable
fun Btn(text: String, icon: ImageVector? = null, primary: Boolean = false, key: String? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = if (primary) Bg else Color.White
    Row(
        modifier.height(if (LocalTv.current) 40.dp else 52.dp).press(key, zoom = 1.05f, ring = if (primary) Accent else Color.White, onClick = onClick).background(if (primary) Color.White else Surf).padding(horizontal = 20.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = c, modifier = Modifier.size(22.dp))
        T(text, if (LocalTv.current) 14.sp else 16.sp, c, FontWeight.SemiBold, 1)
    }
}

@Composable
fun Chip(text: String, on: Boolean, key: String, onClick: () -> Unit) {
    val tv = LocalTv.current
    Box(Modifier.height(if (tv) 34.dp else 44.dp).press(key, 22.dp, 1.05f, onClick = onClick).background(if (on) Accent else Surf).padding(horizontal = 16.dp), Alignment.Center) {
        T(text, if (tv) 13.sp else 15.sp, weight = FontWeight.SemiBold, lines = 1)
    }
}

@Composable
fun Bar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Accent)) }
}

@Composable
fun Message(title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        T(title, 22.sp, weight = FontWeight.Bold, align = TextAlign.Center)
        T(text, 16.sp, Sub, align = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
        action?.invoke()
    }
}

/** Image de fond d'une fiche : du côté opposé au texte, fondue vers lui. */
@Composable
fun Backdrop(url: String, fallback: String, modifier: Modifier) {
    val src = url.ifEmpty { fallback }
    if (LocalTv.current) {
        // Sur TV, le fondu est calculé une fois dans l'image au lieu d'être redessiné à chaque trame.
        if (src.isNotEmpty()) {
            val c = LocalContext.current
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val req = remember(src, rtl) { ImageRequest.Builder(c).data(src).size(1280, 720).scale(Scale.FILL).transformations(Fade(url.isEmpty(), rtl)).build() }
            AsyncImage(req, null, modifier, contentScale = ContentScale.FillBounds)
        }
        return
    }
    Box(modifier) {
        if (src.isNotEmpty()) AsyncImage(src, null, Modifier.fillMaxHeight().fillMaxWidth(if (url.isEmpty()) .5f else .82f).align(Alignment.CenterEnd), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        Box(Modifier.fillMaxSize().drawWithContent {
            val x0 = size.width * (if (url.isEmpty()) .5f else .18f)
            fun at(x: Float) = if (layoutDirection == LayoutDirection.Rtl) size.width - x else x
            drawRect(Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = .72f), Color.Transparent), at(x0 - 2), at(x0 + size.width * .5f)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Bg), size.height * .55f, size.height))
        })
    }
}

/** Compose l'image de fond et ses dégradés dans un seul bitmap opaque. */
private class Fade(private val half: Boolean, private val rtl: Boolean) : Transformation() {
    override val cacheKey = "fade2-$half-$rtl"
    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        val w = 1280; val h = 480
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        val bg = Bg.toArgb()
        c.drawColor(bg)
        val x = w * (if (half) .5f else .18f)
        val k = maxOf((w - x) / input.width, h.toFloat() / input.height)
        val m = Matrix().apply { setScale(k, k); postTranslate((if (rtl) 0f else x) + (w - x - input.width * k) / 2, 0f) }
        c.save(); if (rtl) c.clipRect(0f, 0f, w - x, h.toFloat()) else c.clipRect(x, 0f, w.toFloat(), h.toFloat())
        c.drawBitmap(input, m, Paint(Paint.FILTER_BITMAP_FLAG)); c.restore()
        val p = Paint(Paint.DITHER_FLAG)
        val clear = bg and 0xFFFFFF
        p.shader = LinearGradient(if (rtl) w - x else x, 0f, if (rtl) w * .5f - x else x + w * .5f, 0f, intArrayOf(bg, clear or (0xB8 shl 24), clear), null, Shader.TileMode.CLAMP)
        if (rtl) c.drawRect(0f, 0f, w - x + 1, h.toFloat(), p) else c.drawRect(x - 1, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = LinearGradient(0f, h * .55f, 0f, h.toFloat(), clear, bg, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        return out.copy(Bitmap.Config.HARDWARE, false) ?: out
    }
}

/** Liste paginée : ne lit en base que les pages affichées. */
class Pager(val count: Int, private val load: suspend (Int, Int) -> List<Item>) {
    private val size = 60
    private val pages = mutableStateMapOf<Int, List<Item>>()
    private val pending = HashSet<Int>()
    fun peek(i: Int): Item? = pages[i / size]?.getOrNull(i % size)
    private fun ensure(p: Int) {
        if (p in pages || !pending.add(p)) return
        Repo.scope.launch { try { pages[p] = load(p * size, size) } finally { pending.remove(p) } }
    }
    suspend fun fetch(i: Int): Item? = peek(i) ?: run { pages[i / size] = load(i / size * size, size); peek(i) }
    @Composable fun item(i: Int): Item? { LaunchedEffect(i / size, this) { ensure(i / size) }; return peek(i) }
}
