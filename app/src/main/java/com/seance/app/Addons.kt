package com.seance.app

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Addons installés et requêtes vers eux. */
object Addons {
    val list = MutableStateFlow<List<Addon>?>(null)
    private val http by lazy { Repo.http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build() }
    private val gate = Semaphore(6)
    private const val MAX = 6L shl 20
    private val metas = LruCache<String, Meta>(60)
    private val pages = LruCache<String, Pair<Long, List<Meta>>>(80)
    private val subs = LruCache<String, List<Subs>>(20)
    private var fresh = 0L
    private val latest = HashMap<String, String>()

    /** Coroutine annulée = requête interrompue. */
    private suspend fun text(url: String): String = gate.withPermit {
        runInterruptible(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                if (!r.isSuccessful) throw UserError("L'addon répond avec une erreur (${r.code}).")
                val s = r.body!!.source()
                if (s.request(MAX + 1)) throw UserError("La réponse de l'addon est trop volumineuse.")
                s.readUtf8()
            }
        }
    }

    suspend fun reload() = withContext(Dispatchers.IO) {
        list.value = Repo.io { kept("a:") }.mapNotNull { (k, r) ->
            runCatching { val o = JSONObject(r.v!!); val b = k.substring(2); Proto.manifest(b, latest[b] ?: o.getString("m"), o.optBoolean("on", true)) }.getOrNull()
        }
    }
    /** Relit les manifestes une fois par jour, sans toucher à ce qui est partagé. */
    fun refresh() {
        val now = System.currentTimeMillis()
        if (now - fresh < 24 * 3600_000L) return
        fresh = now
        Repo.scope.launch {
            if (list.value == null) reload()
            list.value.orEmpty().filter { it.on }.map { a -> async { runCatching { text("${a.base}/manifest.json").also { Proto.manifest(a.base, it) } }.getOrNull()?.let { latest[a.base] = it } } }.awaitAll()
            reload()
        }
    }

    /** Renvoie un message d'erreur, ou null si l'addon est ajouté. */
    suspend fun add(link: String): String? {
        val b = Proto.base(link) ?: return "Colle un lien d'addon, terminé par manifest.json."
        return try {
            val m = text("$b/manifest.json")
            val a = withContext(Dispatchers.Default) { Proto.manifest(b, m) }
            if (a.setup) return "« ${a.name} » doit d'abord être configuré sur son site. Colle ensuite le lien personnalisé qu'il te donne."
            if (a.catalogs.isEmpty() && a.resources.none { it.name in setOf("catalog", "meta", "stream", "subtitles") }) return "« ${a.name} » ne fournit rien que Séance sache utiliser."
            save(b, m, true)
            null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: UserError) { e.message
        } catch (e: java.io.IOException) { Repo.friendly(e)
        } catch (e: Exception) { "Cette adresse ne répond pas comme un addon Stremio." }
    }
    private suspend fun save(b: String, m: String, on: Boolean) { Repo.io { put("a:$b", JSONObject().put("on", on).put("m", m).toString()) }; forget(); reload() }
    suspend fun enable(a: Addon, on: Boolean) {
        val m = latest[a.base] ?: Repo.io { kept("a:${a.base}") }.firstOrNull { it.first == "a:${a.base}" }?.second?.v?.let { JSONObject(it).getString("m") } ?: return
        save(a.base, m, on)
    }
    suspend fun remove(a: Addon) { Repo.io { put("a:${a.base}", null) }; forget(); reload() }
    fun forget() { metas.evictAll(); pages.evictAll(); subs.evictAll() }

    private fun active() = list.value.orEmpty().filter { it.on }

    suspend fun page(a: Addon, c: Catalog, genre: String? = c.firstGenre, skip: Int = 0, search: String? = null): List<Meta> {
        val extra = listOfNotNull(search?.let { "search" to it }, genre?.takeIf { search == null }?.let { "genre" to it }, if (skip > 0) "skip" to skip.toString() else null)
        val u = Proto.url(a.base, "catalog", c.type, c.id, extra)
        pages.get(u)?.let { (t, l) -> if (System.currentTimeMillis() - t < 30 * 60_000L) return l }
        val t = text(u)
        return withContext(Dispatchers.Default) { Proto.metas(t, a.name) }.also { pages.put(u, System.currentTimeMillis() to it) }
    }

    /** Fiche complète, ou l'aperçu du catalogue si aucun addon n'en fournit. */
    suspend fun meta(m: Meta): Meta {
        metas.get(m.key)?.let { return it }
        val src = active().filter { it.serves("meta", m.type, m.id) }
        var error: Exception? = null
        for (a in src) {
            try {
                val t = text(Proto.url(a.base, "meta", m.type, m.id))
                val r = withContext(Dispatchers.Default) { Proto.oneMeta(t, a.name) } ?: continue
                return r.copy(type = m.type, id = m.id, poster = r.poster.ifEmpty { m.poster }, backdrop = r.backdrop.ifEmpty { m.backdrop }, plot = r.plot.ifEmpty { m.plot }).also { metas.put(m.key, it) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { error = e }
        }
        if (error != null) throw error
        return m
    }

    /** Interroge tous les addons à la fois ; [got] reçoit chaque réponse dès son arrivée. */
    suspend fun streams(p: Play, got: (List<Stream>) -> Unit = {}): List<Stream> = coroutineScope {
        metas.get(p.series)?.videos?.firstOrNull { it.id == p.id }?.streams?.takeIf { it.isNotEmpty() }?.let { got(it); return@coroutineScope it }
        active().filter { it.serves("stream", p.ext, p.id) }.map { a ->
            async {
                val l = try { val t = text(Proto.url(a.base, "stream", p.ext, p.id)); withContext(Dispatchers.Default) { Proto.streams(t, a.name) } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() }
                if (l.isNotEmpty()) got(l)
                l
            }
        }.awaitAll().flatten()
    }
    fun hasStreams(p: Play) = active().any { it.serves("stream", p.ext, p.id) } || metas.get(p.series)?.videos?.any { it.id == p.id && it.streams.isNotEmpty() } == true

    private val langs: List<String> by lazy { Locale.getDefault().let { l -> listOf(runCatching { l.isO3Language }.getOrDefault(""), l.language) } + listOf("fre", "fra", "fr", "ara", "ar", "eng", "en") }
    suspend fun subtitles(p: Play, s: Stream): List<Subs> {
        val k = "${p.ext}/${p.id}/${s.file}"
        val l = subs.get(k) ?: coroutineScope {
            val extra = listOfNotNull(s.size.takeIf { it > 0 }?.let { "videoSize" to it.toString() }, s.file.takeIf { it.isNotEmpty() }?.let { "filename" to it })
            active().filter { it.serves("subtitles", p.ext, p.id) }.map { a ->
                async { try { Proto.subtitles(text(Proto.url(a.base, "subtitles", p.ext, p.id, extra))) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { emptyList() } }
            }.awaitAll().flatten()
        }.also { subs.put(k, it) }
        return Proto.pick(s.subs + l, langs)
    }

    // --- Ma liste

    suspend fun mine(): List<Meta> = Repo.io { kept("w:") }.reversed().mapNotNull { (_, r) -> runCatching { Proto.meta(JSONObject(r.v!!), "") }.getOrNull() }
    suspend fun isMine(m: Meta) = Repo.io { kept("w:${m.key}") }.any { it.first == "w:${m.key}" }
    suspend fun toggle(m: Meta): Boolean {
        val on = !isMine(m)
        Repo.io { put("w:${m.key}", if (on) JSONObject().put("type", m.type).put("id", m.id).put("name", m.name).put("poster", m.poster).put("posterShape", m.shape).put("background", m.backdrop).toString() else null) }
        Repo.touch()
        return on
    }
    fun of(r: Resume): Meta = r.play.series.removePrefix("@").let { Meta(it.substringBefore('/'), it.substringAfter('/'), r.play.title, r.play.icon) }
}
