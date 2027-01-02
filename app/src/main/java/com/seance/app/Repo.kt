package com.seance.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.LruCache
import android.util.Xml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class UserError(message: String) : IOException(message)

/** Identifiants chiffrés par une clé qui ne quitte pas l'appareil. */
private class Vault(c: Context) {
    private val prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("seance", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("seance", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun get(k: String): String? = runCatching {
        val b = Base64.decode(prefs.getString(k, null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()
    fun put(k: String, v: String?) {
        if (v == null) { prefs.edit().remove(k).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        prefs.edit().putString(k, Base64.encodeToString(c.iv + c.doFinal(v.toByteArray()), Base64.NO_WRAP)).apply()
    }
    fun load(): Account? = runCatching {
        Settings.account(get("a"))
    }.getOrNull()
    fun save(a: Account?) {
        if (a == null) { prefs.edit().clear().apply(); return }
        put("a", Settings.pack(a))
    }
}

object Repo {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    val account = MutableStateFlow<Account?>(null)
    /** Change quand le catalogue change. */
    val rev = MutableStateFlow(0)
    /** Change quand les favoris ou la reprise changent. */
    val userRev = MutableStateFlow(0)
    val syncing = MutableStateFlow<String?>(null)
    val syncError = MutableStateFlow<String?>(null)

    private lateinit var app: Context
    private lateinit var db: Db
    private lateinit var vault: Vault
    private val prefs by lazy { app.getSharedPreferences("state", Context.MODE_PRIVATE) }
    private val syncLock = Mutex()
    private var job: Job? = null
    private val infos = LruCache<String, Info>(120)
    private val epgs = LruCache<String, Pair<Long, List<Prog>>>(600)
    private val epgGate = Semaphore(2)

    fun init(c: Context) {
        app = c; db = Db(c, Cloud::changed); vault = Vault(c)
        account.value = vault.load()
        Cloud.init()
        ready.countDown()
    }

    /** Résumés et grandes images des titres à reprendre, gardés pour le lanceur TV. */
    private val pages by lazy { app.getSharedPreferences("fiches", Context.MODE_PRIVATE) }
    private val enriching = kotlinx.coroutines.sync.Mutex()
    private fun about(p: Play): Share.About {
        val j = Share.aboutKey(p)?.let { pages.getString(it, null) }?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: return Share.About()
        return Share.About(j.optString("p"), j.optString("b"))
    }
    /** Complète ce que la liste partagée montre, app ouverte : la lecture par le lanceur, elle, reste locale. */
    fun enrich() {
        scope.launch(Dispatchers.IO) {
            enriching.withLock {
                var changed = false
                val list = shared()
                for (p in list.mapNotNull { it.resume?.play }) {
                    val k = Share.aboutKey(p) ?: continue
                    if (pages.contains(k)) continue
                    val item = db.get(k.substringBefore(':').toInt(), k.substringAfter(':')) ?: continue
                    val i = runCatching { info(item) }.getOrNull() ?: continue
                    pages.edit().putString(k, org.json.JSONObject().put("p", i.plot).put("b", i.backdrop).toString()).apply()
                    changed = true
                }
                // Le partage ne sert que des images déjà sur l'appareil.
                val loader = coil3.SingletonImageLoader.get(app)
                for (url in (shared() + sharedFavourites()).flatMap { listOf(it.icon, it.about.backdrop) }.filter { it.startsWith("http") }.distinct()) {
                    if (loader.diskCache?.openSnapshot(url)?.use { true } == true) continue
                    runCatching { loader.execute(coil3.request.ImageRequest.Builder(app).data(url).size(1280, 720).memoryCachePolicy(coil3.request.CachePolicy.DISABLED).build()) }
                    changed = true
                }
                if (changed) tellShared()
            }
        }
    }

    fun secret(k: String): String? = vault.get(k)
    fun secret(k: String, v: String?) = vault.put(k, v)
    /** Prévient les écrans que listes ou reprises ont changé. */
    fun touch() { userRev.update { it + 1 }; tellShared() }
    fun catalogChanged() = rev.update { it + 1 }

    private var language = java.util.Locale.getDefault()
    /** Les fiches gardées en mémoire contiennent des textes de l'ancienne langue. */
    fun checkLanguage() { val l = java.util.Locale.getDefault(); if (l != language) { language = l; infos.evictAll(); Addons.forget() } }

    fun res(): android.content.res.Resources = app.resources
    fun context(): android.content.Context = app

    suspend fun <T> io(f: Db.() -> T): T = withContext(Dispatchers.IO) { db.f() }

    // --- Réseau

    private fun fail(code: Int): Nothing = throw UserError(
        when (code) {
            401, 403 -> tr(R.string.s_denied, code)
            404 -> tr(R.string.s_404)
            else -> tr(R.string.s_error, code)
        }
    )
    fun friendly(e: Throwable): String = when (e) {
        is UserError -> e.message!!
        is java.net.UnknownHostException -> tr(R.string.s_unknown)
        is java.net.SocketTimeoutException -> tr(R.string.s_slow)
        is java.net.ConnectException -> tr(R.string.s_refused)
        is javax.net.ssl.SSLException -> tr(R.string.s_tls)
        is org.json.JSONException, is com.google.gson.stream.MalformedJsonException, is IllegalStateException -> tr(R.string.s_not_xtream)
        else -> tr(R.string.s_failed, e.javaClass.simpleName)
    }

    private fun text(url: String): String {
        val req = runCatching { Request.Builder().url(url).build() }.getOrElse { throw UserError(tr(R.string.bad_address)) }
        http.newCall(req).execute().use { r -> if (!r.isSuccessful) fail(r.code); return r.body!!.string() }
    }

    private fun <T> file(url: String, f: (File) -> T): T {
        val t = File.createTempFile("catalogue", null, app.cacheDir)
        try {
            val req = runCatching { Request.Builder().url(url).build() }.getOrElse { throw UserError(tr(R.string.bad_address)) }
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) fail(r.code)
                t.outputStream().use { o -> r.body!!.byteStream().copyTo(o, 1 shl 16) }
            }
            return f(t)
        } finally { t.delete() }
    }

    private fun Account.api(action: String? = null, vararg q: Pair<String, String>): String {
        val b = (server.toHttpUrlOrNull() ?: throw UserError(tr(R.string.bad_server))).newBuilder()
            .addPathSegment("player_api.php").addQueryParameter("username", user).addQueryParameter("password", pass)
        if (action != null) b.addQueryParameter("action", action)
        q.forEach { b.addQueryParameter(it.first, it.second) }
        return b.build().toString()
    }

    private fun Account.stream(dir: String, file: String) =
        server.toHttpUrlOrNull()!!.newBuilder().addPathSegment(dir).addPathSegment(user).addPathSegment(pass).addPathSegment(file).build().toString()

    fun liveUrls(i: Item): List<String> {
        val a = account.value ?: return emptyList()
        if (a.isM3u) return listOf(i.url)
        val l = listOf("m3u8", "ts").map { a.stream("live", "${i.id}.$it") }
        return if (prefs.getBoolean("hls", true)) l else l.reversed()
    }

    fun vodUrl(p: Play): String {
        val a = account.value ?: return ""
        if (a.isM3u) return p.url
        return a.stream(if (p.kind == EPISODE) "series" else "movie", "${p.id}.${p.ext.ifEmpty { "mp4" }}")
    }

    // --- Connexion

    fun cleanServer(s: String): String {
        val t = s.trim().trimEnd('/')
        return if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "http://$t"
    }

    private fun auth(a: Account) {
        val o = JSONObject(text(a.api()))
        val u = o.optJSONObject("user_info") ?: throw UserError(tr(R.string.not_xtream))
        if (u.optString("auth", "1") == "0") throw UserError(tr(R.string.bad_login))
        val st = u.optString("status", "Active")
        if (st.isNotEmpty() && st != "null" && !st.equals("Active", true)) throw UserError(tr(R.string.inactive, st))
        val f = u.optJSONArray("allowed_output_formats")
        prefs.edit().putString("tz", o.optJSONObject("server_info")?.optString("timezone").orEmpty()).putBoolean("hls", f == null || f.length() == 0 || (0 until f.length()).any { f.optString(it) == "m3u8" }).apply()
    }

    /** Renvoie un message d'erreur, ou null si la connexion est acceptée. */
    suspend fun login(server: String, user: String, pass: String, m3u: String): String? = withContext(Dispatchers.IO) {
        try {
            var a = Account(cleanServer(server), user.trim(), pass.trim())
            if (m3u.isNotBlank()) {
                val link = cleanServer(m3u)
                val u = link.toHttpUrlOrNull() ?: throw UserError(tr(R.string.bad_address))
                val name = u.queryParameter("username"); val pw = u.queryParameter("password")
                a = Account("", "", "", link)
                if (u.encodedPath.endsWith("get.php") && name != null && pw != null) {
                    val x = Account(u.newBuilder().query(null).removePathSegment(u.pathSize - 1).build().toString().trimEnd('/'), name, pw)
                    if (runCatching { auth(x) }.isSuccess) a = x
                }
            }
            if (!a.isM3u) auth(a)
            val old = account.value
            if (old != null) replace(old, a, System.currentTimeMillis())
            else {
                db.wipe(); pages.edit().clear().apply(); infos.evictAll(); epgs.evictAll(); prefs.edit().remove("guide2").apply()
                vault.save(a)
                stamp("a_at")
                account.value = a
            }
            Addons.forget(); Addons.reload()
            Cloud.changed(Settings.ACCOUNT)
            null
        } catch (e: Exception) { friendly(e) }
    }

    fun stamp(k: String, at: Long = System.currentTimeMillis()) = secret(k, at.toString())
    fun stamped(k: String) = secret(k)?.toLongOrNull() ?: 0L

    /** Réglages de cet appareil, tels qu'ils partent dans la sauvegarde. */
    fun settings(): Map<String, Rec> = Settings.records(account.value?.let(Settings::pack), stamped("a_at"), secret("omdb"), stamped("omdb_at"), Texts.chosen(app), stamped("lang_at"))

    /**
     * Reprend ce que la sauvegarde a de plus récent. Des identifiants saisis après ceux de cet appareil les remplacent ;
     * des identifiants plus anciens ne les écrasent jamais. Vrai si le compte vient de changer.
     */
    suspend fun restore(all: Map<String, Rec>): Boolean {
        all[Settings.OMDB]?.let { if (it.at > stamped("omdb_at") && (it.v != null || secret("omdb") != null)) { secret("omdb", it.v); stamp("omdb_at", it.at); Ratings.rev.update { n -> n + 1 } } }
        val r = all[Settings.ACCOUNT] ?: return false
        val a = Settings.account(r.v) ?: return false
        val old = account.value
        if (old != null && (r.at <= stamped("a_at") || a == old)) return false
        if (!a.isM3u) runCatching { auth(a) }
        if (old != null) replace(old, a, r.at)
        else {
            vault.save(a)
            stamp("a_at", r.at)
            all[Settings.LANGUAGE]?.let { l -> l.v?.let { stamp("lang_at", l.at); scope.launch { Texts.choose(app, it) } } }
            account.value = a
        }
        return true
    }

    private fun host(a: Account) = if (a.isM3u) null else a.server.toHttpUrlOrNull()?.host

    /**
     * Change d'identifiants sans déconnecter. Chez le même serveur, les numéros des titres restent les mêmes et tout est gardé.
     * Ailleurs ils ne veulent plus rien dire : les favoris sont retrouvés par leur nom après le chargement du catalogue.
     */
    private suspend fun replace(old: Account, a: Account, at: Long) {
        job?.cancel()
        syncLock.withLock {
            val same = host(old) != null && host(old) == host(a)
            if (!same) {
                val names = listOf(LIVE, MOVIE, SERIES).flatMap { db.favs(it) }.joinToString("\n") { "${it.kind}\t${it.name}" }
                prefs.edit().putString("refav", names).remove("live_cats").remove("seen").remove("seen_at").apply()
            }
            db.switchAccount(same)
            if (!same) pages.edit().clear().apply()
            infos.evictAll(); epgs.evictAll(); prefs.edit().remove("guide2").remove("sync").apply()
            vault.save(a)
            stamp("a_at", at)
            account.value = a
        }
    }

    /** Remet en favoris, chez le nouveau fournisseur, les titres de même nom. */
    private fun refavorite() {
        val l = prefs.getString("refav", null) ?: return
        if (listOf(LIVE, MOVIE, SERIES).all { db.count(it, null) == 0 }) return
        l.split('\n').forEach { line ->
            val kind = line.substringBefore('\t').toIntOrNull() ?: return@forEach
            val name = line.substringAfter('\t')
            db.search(name, kind, 30).firstOrNull { it.name == name }?.let { db.setFav(kind, it.id, true) }
        }
        prefs.edit().remove("refav").apply()
        userRev.update { it + 1 }
    }

    fun logout() {
        job?.cancel()
        account.value = null
        Cloud.disconnect(); Addons.forget(); Addons.list.value = null
        scope.launch(Dispatchers.IO) { syncLock.withLock { vault.save(null); prefs.edit().clear().apply(); pages.edit().clear().apply(); db.wipe(); infos.evictAll(); epgs.evictAll(); tellShared() } }
    }

    // --- Catalogue

    val lastSync get() = prefs.getLong("sync", 0)

    fun syncIfOld() { if (account.value != null && System.currentTimeMillis() - lastSync > 12 * 3600_000L) sync() }

    fun sync() {
        val a = account.value ?: return
        if (job?.isActive == true) return
        job = scope.launch {
            syncError.value = null
            try {
                withContext(Dispatchers.IO) { syncLock.withLock { if (a.isM3u) syncM3u(a) else syncXtream(a) } }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { syncError.value = friendly(e)
            } finally { syncing.value = null }
        }
    }

    private suspend fun syncXtream(a: Account) {
        var error: Exception? = null
        for ((kind, label, name) in listOf(Triple(LIVE, R.string.load_channels, "live"), Triple(MOVIE, R.string.load_movies, "vod"), Triple(SERIES, R.string.load_series, "series"))) {
            syncing.value = tr(label)
            try {
                val cats = file(a.api("get_${name}_categories")) { f -> f.bufferedReader().use { Parse.categories(it) } }
                file(a.api(if (kind == SERIES) "get_series" else "get_${name}_streams")) { f ->
                    db.replace(kind, cats) { add, _ -> f.bufferedReader(bufferSize = 1 shl 16).use { Parse.items(kind, it, add) }; emptyList() }
                }
                rev.update { it + 1 }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { error = e }
        }
        if (error != null) throw error
        prefs.edit().putLong("sync", System.currentTimeMillis()).apply()
        refavorite()
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    private fun syncM3u(a: Account) {
        syncing.value = tr(R.string.load_playlist)
        var epg = ""
        file(a.m3u) { f ->
            for ((kind, label) in listOf(LIVE to R.string.load_channels, MOVIE to R.string.load_movies, SERIES to R.string.load_series)) {
                syncing.value = tr(label)
                db.replace(kind, emptyList(), eps = kind == SERIES) { add, ep ->
                    val groups = LinkedHashSet<String>(); val seen = HashSet<String>()
                    epg = f.bufferedReader(bufferSize = 1 shl 16).use { r ->
                        Parse.m3u(r) { e ->
                            val k = if (!e.isVod) LIVE else if (e.episode != null) SERIES else MOVIE
                            if (k != kind) return@m3u
                            groups += e.group
                            val x = e.episode
                            if (x != null) {
                                val sid = hash(e.group + "/" + x.first)
                                if (seen.add(sid)) add(Item(SERIES, sid, x.first, e.group, e.logo))
                                ep(sid, Episode(hash(e.url), x.second, x.third, "Épisode ${x.third}", e.ext, e.url, e.logo))
                            } else add(Item(kind, hash(e.url), e.name, e.group, e.logo, e.ext, e.tvgId, url = e.url))
                        }
                    }
                    groups.map { Cat(it, it) }
                }
                rev.update { it + 1 }
            }
        }
        if (epg.startsWith("http")) runCatching {
            syncing.value = tr(R.string.load_epg)
            file(epg) { f ->
                val raw = f.inputStream().buffered()
                raw.mark(4); val gz = raw.read() == 0x1f && raw.read() == 0x8b; raw.reset()
                val now = System.currentTimeMillis()
                (if (gz) GZIPInputStream(raw, 1 shl 16) else raw).use { s ->
                    val p = Xml.newPullParser().apply { setInput(s, null) }
                    db.replaceEpg { add -> Parse.xmltv(p) { c, g -> if (g.end > now && g.start < now + 36 * 3600_000L) add(c.lowercase(), g) } }
                }
            }
            epgs.evictAll()
        }
        prefs.edit().putLong("sync", System.currentTimeMillis()).apply()
        refavorite()
    }

    suspend fun info(i: Item): Info = withContext(Dispatchers.IO) {
        val k = "${i.kind}:${i.id}"
        infos.get(k)?.let { return@withContext it }
        val a = account.value ?: return@withContext Info()
        val base = Info(plot = i.plot, year = i.year, rating = i.rating, backdrop = i.backdrop)
        if (a.isM3u) return@withContext base.copy(episodes = if (i.kind == SERIES) db.episodes(i.id) else emptyList())
        val r = if (i.kind == SERIES) Parse.seriesInfo(text(a.api("get_series_info", "series_id" to i.id))) else Parse.movieInfo(text(a.api("get_vod_info", "vod_id" to i.id)))
        r.copy(plot = r.plot.ifEmpty { i.plot }, year = r.year.ifEmpty { i.year }, rating = r.rating.ifEmpty { i.rating }, backdrop = r.backdrop.ifEmpty { i.backdrop }).also { infos.put(k, it) }
    }

    fun cachedEpg(i: Item): List<Prog>? = epgs.get(i.id)?.second?.filter { it.end > System.currentTimeMillis() }

    /** Programme d'une chaîne, gardé jusqu'à la fin de l'émission en cours. */
    /** Fuseau du serveur, demandé une seule fois par compte. */
    @Synchronized private fun zone(a: Account): java.time.ZoneId? {
        val z = prefs.getString("tz", null) ?: JSONObject(text(a.api())).optJSONObject("server_info")?.optString("timezone").orEmpty().also { prefs.edit().putString("tz", it).apply() }
        return runCatching { java.time.ZoneId.of(z) }.getOrNull()
    }
    suspend fun epg(i: Item): List<Prog> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        epgs.get(i.id)?.let { (until, l) -> if (now < until) return@withContext l }
        val a = account.value ?: return@withContext emptyList()
        epgGate.withPermit {
            val r = runCatching {
                if (a.isM3u) db.epg(i.epg.lowercase(), now) else Parse.shortEpg(text(a.api("get_short_epg", "stream_id" to i.id, "limit" to "6")), zone(a)).filter { it.end > now }
            }
            val l = r.getOrDefault(emptyList())
            // Une panne passagère ne doit pas priver la chaîne de programme pendant une demi-heure.
            epgs.put(i.id, (l.firstOrNull()?.end ?: (now + if (r.isSuccess) 30 * 60_000L else 60_000L)) to l)
            l
        }
    }

    // --- Grille du guide

    private val guideLock = Mutex()
    private fun guideAge() = System.currentTimeMillis() - prefs.getLong("guide2", 0)
    /** Prépare le guide pendant que l'utilisateur fait autre chose. */
    fun warmGuide() {
        val a = account.value ?: return
        if (!a.isM3u && guideAge() > 6 * 3600_000L) scope.launch { delay(12_000); if (account.value == a && syncing.value == null && lastSync > 0) refreshGuide() }
    }
    /** Rend le guide affichable. Renvoie un message d'erreur, ou null. */
    suspend fun loadGuide(): String? {
        // Un guide de moins de quinze heures couvre encore la soirée : il s'affiche tout de suite.
        if (guideAge() < 15 * 3600_000L) { scope.launch { refreshGuide() }; return null }
        return refreshGuide()
    }
    private suspend fun refreshGuide(): String? = scope.async(Dispatchers.IO) {
        guideLock.withLock {
            val now = System.currentTimeMillis()
            val a = account.value ?: return@withLock null
            if (a.isM3u || guideAge() < 6 * 3600_000L) return@withLock null
            try {
                val url = a.server.toHttpUrlOrNull()!!.newBuilder().addPathSegment("xmltv.php").addQueryParameter("username", a.user).addQueryParameter("password", a.pass).build().toString()
                val ids = db.epgIds()
                val l = ArrayList<Pair<String, Prog>>()
                file(url) { f ->
                    f.inputStream().use { s ->
                        Parse.xmltvFast(s, { c, st, en -> en > now - 4 * 3600_000L && st < now + 36 * 3600_000L && c.lowercase() in ids }) { c, g -> l += c.lowercase() to g.copy(desc = g.desc.take(300)) }
                    }
                    android.util.Log.i("SeanceGuide", "${l.size} émissions lues en ${System.currentTimeMillis() - now} ms")
                }
                db.replaceEpg { add -> l.forEach { add(it.first, it.second) } }
                shift(a).let { android.util.Log.i("SeanceGuide", "décalage $it, ${System.currentTimeMillis() - now} ms"); if (it != null && it != 0L) db.shiftEpg(it) }
                prefs.edit().putLong("guide2", now).apply()
                null
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { friendly(e) }
        }
    }.await()

    /** Écart entre les heures du programme complet et celles, déjà recalées, du programme par chaîne. */
    private fun shift(a: Account): Long? {
        val seen = ArrayList<Long>()
        for (i in db.epgSamples(8)) {
            val l = runCatching { Parse.shortEpg(text(a.api("get_short_epg", "stream_id" to i.id, "limit" to "6")), zone(a)) }.getOrNull().orEmpty()
            val gap = l.firstNotNullOfOrNull { p -> db.epgTimes(i.epg.lowercase(), p.title).map { p.start - it }.filter { kotlin.math.abs(it) <= 3 * 3600_000L && it % 1800_000L == 0L }.minByOrNull { kotlin.math.abs(it) } } ?: continue
            seen += gap
            if (seen.count { it == gap } == 3) return gap
        }
        return seen.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }

    // --- Catégories masquées

    private val hideLock = Mutex()
    fun hide(l: List<Pair<Int, String>>, on: Boolean) { scope.launch { hideLock.withLock { io { hide(l, on) } } } }
    fun filterDone() { scope.launch { hideLock.withLock { }; rev.update { it + 1 } } }

    /** Dernières catégories du direct choisies sur cet appareil. */
    private fun usedCats() = prefs.getString("live_cats", "").orEmpty().split('\n').filter { it.isNotEmpty() }
    fun useCat(id: String) = prefs.edit().putString("live_cats", (listOf(id) + (usedCats() - id)).take(9).joinToString("\n")).apply()
    fun lastCat() = usedCats().firstOrNull()
    /** Catégories choisies, puis celles des chaînes récentes et favorites. */
    suspend fun nearCats(): List<String> = (usedCats() + (seenChannels() + io { favs(LIVE) }).map { it.cat }).filter { it.isNotEmpty() }.distinct().take(12)
    private fun seenIds() = prefs.getString("seen", "").orEmpty().split('\n').filter { it.isNotEmpty() }
    /** Heures de visionnage, dans l'ordre de « seen » : absentes pour les chaînes vues avant la 0.6.0. */
    private fun seenAt(): Map<String, Long> = prefs.getString("seen_at", "").orEmpty().split('\n').mapNotNull { l -> l.substringBefore(' ').toLongOrNull()?.let { l.substringAfter(' ') to it } }.toMap()
    fun seen(i: Item) {
        val ids = (listOf(i.id) + (seenIds() - i.id)).take(12)
        val at = seenAt() + (i.id to System.currentTimeMillis())
        prefs.edit().putString("seen", ids.joinToString("\n")).putString("seen_at", ids.mapNotNull { id -> at[id]?.let { "$it $id" } }.joinToString("\n")).apply()
        tellShared()
    }
    /** Dernières chaînes regardées, la plus récente d'abord. */
    suspend fun seenChannels(): List<Item> = io { seenIds().mapNotNull { get(LIVE, it) } }

    suspend fun drop(p: Play) { io { drop(p) }; touch() }
    /** Retire une chaîne des dernières regardées, sur cet appareil. */
    fun unseen(id: String) { prefs.edit().putString("seen", (seenIds() - id).joinToString("\n")).apply(); touch() }
    /** Chaînes récentes avec l'heure du visionnage. */
    suspend fun seenEntries(): List<Share.Seen> { val at = seenAt(); return seenChannels().map { Share.Seen(it, at[it.id] ?: 0) } }
    /** Vrai une seule fois par appareil. */
    fun askLanguages(): Boolean = !prefs.getBoolean("langues", false).also { prefs.edit().putBoolean("langues", true).apply() }
    suspend fun toggleFav(i: Item): Boolean = io { val on = !isFav(i.kind, i.id); setFav(i.kind, i.id, on); on }.also { userRev.update { it + 1 }; if (i.kind == LIVE) { tellShared(); enrich() } }

    fun saveProgress(p: Play, pos: Long, dur: Long, tell: Boolean = true) {
        if (dur <= 0) return
        scope.launch { io { saveProgress(p, pos, dur) }; userRev.update { it + 1 }; if (tell) { tellShared(); enrich() } }
    }

    // --- Partage avec le lanceur TV

    val SHARED: android.net.Uri by lazy { android.net.Uri.parse("content://${Share.AUTHORITY}/liste") }
    private fun tellShared() = app.contentResolver.notifyChange(SHARED, null)
    /** Android accepte les demandes d'une autre app avant que celle-ci ait fini de s'initialiser. */
    private val ready = java.util.concurrent.CountDownLatch(1)
    @Synchronized private fun salt(): String = prefs.getString("cle", null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("cle", it).apply() }
    /** Lecture locale seulement : ni réseau, ni synchronisation. À appeler hors du fil principal. */
    fun shared(): List<Share.Entry> {
        if (!ready.await(5, TimeUnit.SECONDS) || account.value == null) return emptyList()
        val at = seenAt()
        return Share.entries(db.resumes(false) + db.resumes(true), seenIds().mapNotNull { id -> db.get(LIVE, id)?.let { Share.Seen(it, at[id] ?: 0) } }, salt(), ::about)
    }

    fun sharedFavourites(): List<Share.Entry> {
        if (!ready.await(5, TimeUnit.SECONDS) || account.value == null) return emptyList()
        val at = seenAt()
        return Share.favourites(db.favs(LIVE).map { Share.Seen(it, at[it.id] ?: 0) }, salt())
    }
    /** Une carte montrée par le lanceur, reprise ou favorite. */
    fun sharedEntry(key: String): Share.Entry? = Share.find(shared(), key) ?: Share.find(sharedFavourites(), key)

    fun plays(i: Item, info: Info): List<Play> =
        if (i.kind == MOVIE) listOf(Play(MOVIE, i.id, i.name, info.year.ifEmpty { i.year }, i.icon, i.ext, i.url))
        else info.episodes.map { Play(EPISODE, it.id, i.name, "S${it.season} É${it.num}", it.icon.ifEmpty { i.icon }, it.ext, it.url, i.id) }
}
