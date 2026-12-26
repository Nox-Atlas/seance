package com.seance.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Protocole des addons Stremio : https://github.com/Stremio/stremio-addon-sdk/blob/master/docs/protocol.md */
data class Extra(val name: String, val required: Boolean, val options: List<String>)
data class Catalog(val type: String, val id: String, val name: String, val extras: List<Extra>) {
    fun extra(n: String) = extras.firstOrNull { it.name == n }
    val genres get() = extra("genre")?.options.orEmpty()
    /** Genre à envoyer d'office quand le catalogue l'exige. */
    val firstGenre get() = extra("genre")?.takeIf { it.required }?.options?.firstOrNull()
    val browsable get() = extras.none { it.required && !(it.name == "genre" && it.options.isNotEmpty()) }
    val searchable get() = extra("search") != null && extras.none { it.required && it.name != "search" }
}
data class Resource(val name: String, val types: List<String>, val prefixes: List<String>)
data class Addon(
    val base: String, val name: String, val about: String, val logo: String, val catalogs: List<Catalog>,
    val resources: List<Resource>, val p2p: Boolean, val setup: Boolean, val on: Boolean = true,
) {
    fun serves(res: String, type: String, id: String) =
        resources.any { r -> r.name == res && type in r.types && (r.prefixes.isEmpty() || r.prefixes.any { id.startsWith(it) }) }
}
data class Subs(val url: String, val lang: String, val label: String)
data class Stream(
    val addon: String, val name: String, val about: String, val url: String = "", val outside: String = "", val torrent: Boolean = false,
    val headers: Map<String, String> = emptyMap(), val subs: List<Subs> = emptyList(), val binge: String = "", val file: String = "", val size: Long = 0,
)
data class Video(val id: String, val title: String, val season: Int, val num: Int, val thumb: String, val plot: String, val streams: List<Stream>)
data class Meta(
    val type: String, val id: String, val name: String, val poster: String = "", val shape: String = "", val backdrop: String = "", val plot: String = "",
    val year: String = "", val rating: String = "", val genre: String = "", val cast: String = "", val duration: String = "",
    val videos: List<Video> = emptyList(), val main: String = "",
) {
    val key get() = "@$type/$id"
    val wide get() = shape == "landscape"
}

object Proto {
    private val LINK = Regex("https?://([^/\\s@]+@)?([\\w-]+(\\.[\\w-]+)+|localhost|\\[[0-9a-f:]+])(:\\d+)?(/\\S*)?", RegexOption.IGNORE_CASE)
    /** Adresse de base d'un addon à partir d'un lien collé, ou null s'il est inutilisable. */
    fun base(link: String): String? {
        var s = link.trim().substringBefore('#').substringBefore('?')
        if (s.startsWith("stremio://", true)) s = "https://" + s.substring(10)
        if (!s.contains("://")) s = "https://$s"
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) return null
        s = s.trimEnd('/').removeSuffix("/manifest.json").removeSuffix("/configure").trimEnd('/')
        return s.takeIf { LINK.matches(it) }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun url(base: String, res: String, type: String, id: String, extra: List<Pair<String, String>> = emptyList()) =
        "$base/$res/${enc(type)}/${enc(id)}" + (if (extra.isEmpty()) "" else "/" + extra.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }) + ".json"

    private fun JSONObject.s(k: String): String = if (isNull(k)) "" else when (val v = opt(k)) { null, is JSONObject, is JSONArray -> ""; else -> v.toString().trim() }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { k -> opt(k)?.takeIf { it is String || it is Number }?.toString() }
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun web(s: String) = if (s.startsWith("//")) "https:$s" else s.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }.orEmpty()

    fun manifest(base: String, text: String, on: Boolean = true): Addon {
        val o = JSONObject(text)
        require(o.s("id").isNotEmpty() && o.s("name").isNotEmpty() && o.optJSONArray("resources") != null) { "manifest incomplet" }
        val types = o.optJSONArray("types").strings(); val prefixes = o.optJSONArray("idPrefixes").strings()
        val r = o.getJSONArray("resources")
        val res = (0 until r.length()).mapNotNull { k ->
            when (val v = r.opt(k)) {
                is String -> Resource(v, types, prefixes)
                is JSONObject -> Resource(v.s("name"), if (v.has("types")) v.optJSONArray("types").strings() else types, if (v.has("idPrefixes")) v.optJSONArray("idPrefixes").strings() else if (v.has("types")) emptyList() else prefixes)
                else -> null
            }
        }
        val cats = o.optJSONArray("catalogs").objects().mapNotNull { c ->
            if (c.s("type").isEmpty() || c.s("id").isEmpty()) return@mapNotNull null
            val need = c.optJSONArray("extraRequired").strings()
            val full = c.optJSONArray("extra").objects().map { Extra(it.s("name"), it.optBoolean("isRequired"), it.optJSONArray("options").strings()) }
            // Ancienne écriture, encore utilisée par des addons anciens.
            val old = (c.optJSONArray("extraSupported").strings() + need).distinct().map { Extra(it, it in need, if (it == "genre") c.optJSONArray("genres").strings() else emptyList()) }
            Catalog(c.s("type"), c.s("id"), c.s("name").ifEmpty { c.s("id") }, full.ifEmpty { old })
        }
        val h = o.optJSONObject("behaviorHints") ?: JSONObject()
        return Addon(base, o.s("name"), o.s("description"), web(o.s("logo")), cats, res, h.optBoolean("p2p") || "torrent" in (o.s("name") + o.s("description")).lowercase(), h.optBoolean("configurationRequired"), on)
    }

    private fun stream(o: JSONObject, addon: String): Stream? {
        val h = o.optJSONObject("behaviorHints") ?: JSONObject()
        val url = web(o.s("url")); val yt = o.s("ytId"); val ext = web(o.s("externalUrl"))
        val torrent = o.s("infoHash").isNotEmpty() || o.s("url").startsWith("magnet:")
        if (url.isEmpty() && yt.isEmpty() && ext.isEmpty() && !torrent) return null
        val rq = h.optJSONObject("proxyHeaders")?.optJSONObject("request")
        return Stream(
            addon, o.s("name"), o.s("description").ifEmpty { o.s("title") }, url,
            if (url.isNotEmpty()) "" else if (yt.isNotEmpty()) "https://www.youtube.com/watch?v=${enc(yt)}" else ext, torrent && url.isEmpty(),
            rq?.keys()?.asSequence()?.associateWith { rq.s(it) }?.filter { (k, v) -> v.isNotEmpty() && k.all { it in '!'..'~' && it != ':' } && v.all { it in ' '..'~' } }.orEmpty(),
            subs(o.optJSONArray("subtitles")), h.s("bingeGroup"), h.s("filename"), h.optLong("videoSize"),
        )
    }
    fun streams(text: String, addon: String): List<Stream> = JSONObject(text).optJSONArray("streams").objects().mapNotNull { stream(it, addon) }

    private fun subs(a: JSONArray?) = a.objects().mapNotNull { o ->
        // Une adresse locale désigne le serveur interne de Stremio, absent ici.
        val u = web(o.s("url")).takeIf { it.isNotEmpty() && "//127.0.0.1:11470" !in it && "//localhost:11470" !in it } ?: return@mapNotNull null
        Subs(u, o.s("lang"), o.s("label"))
    }
    fun subtitles(text: String) = subs(JSONObject(text).optJSONArray("subtitles"))

    /** Quelques sous-titres par langue, celles de l'utilisateur d'abord. */
    fun pick(l: List<Subs>, first: List<String>): List<Subs> {
        val seen = HashMap<String, Int>()
        return l.distinctBy { it.url }.filter { seen.merge(it.lang, 1, Int::plus)!! <= 3 }
            .sortedBy { s -> first.indexOf(s.lang.lowercase()).let { if (it < 0) first.size else it } }.take(12)
    }

    private fun millis(s: String): Long? = if (s.isEmpty()) null else runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()

    fun meta(o: JSONObject, addon: String, now: Long = System.currentTimeMillis()): Meta? {
        val id = o.s("id"); val type = o.s("type"); val name = o.s("name")
        if (id.isEmpty() || type.isEmpty() || name.isEmpty()) return null
        fun names(k: String) = (o.opt(k) as? JSONArray)?.strings() ?: o.s(k).let { if (it.isEmpty()) emptyList() else listOf(it) }
        fun links(vararg c: String) = o.optJSONArray("links").objects().filter { it.s("category").lowercase() in c }.map { it.s("name") }
        val vids = o.optJSONArray("videos").objects().filter { v -> v.s("id").isNotEmpty() && (millis(v.s("released")) ?: 0) <= now }.mapIndexed { k, v ->
            val season = v.s("season").toIntOrNull(); val num = v.s("episode").toIntOrNull() ?: v.s("number").toIntOrNull()
            Video(v.s("id"), v.s("title").ifEmpty { v.s("name") }.ifEmpty { tr(R.string.episode_n, num ?: (k + 1)) }, season ?: -1, num ?: (k + 1), web(v.s("thumbnail")), v.s("overview").ifEmpty { v.s("description") }, v.optJSONArray("streams").objects().mapNotNull { stream(it, addon) })
        }.let { l -> if (l.all { it.season < 0 }) l else l.sortedWith(compareBy({ if (it.season <= 0) Int.MAX_VALUE else it.season }, { it.num })) }
        return Meta(
            type, id, name, web(o.s("poster")), o.s("posterShape"), web(o.s("background")), o.s("description"), o.s("releaseInfo").ifEmpty { o.s("year") }, o.s("imdbRating"),
            (names("genres").ifEmpty { names("genre") }.ifEmpty { links("genres", "genre") }).take(3).joinToString(", "),
            (names("cast").ifEmpty { links("cast", "actor") }).take(6).joinToString(", "), o.s("runtime"), vids, o.optJSONObject("behaviorHints")?.s("defaultVideoId").orEmpty(),
        )
    }
    fun metas(text: String, addon: String): List<Meta> = JSONObject(text).optJSONArray("metas").objects().mapNotNull { meta(it, addon) }.distinctBy { it.id }
    fun oneMeta(text: String, addon: String): Meta? = JSONObject(text).optJSONObject("meta")?.let { meta(it, addon) }

    fun typeName(t: String) = when (t) { "movie" -> tr(R.string.movies); "series" -> tr(R.string.series); "channel" -> tr(R.string.web_channels); "tv" -> tr(R.string.tv); "anime" -> tr(R.string.anime); else -> t.replaceFirstChar { it.uppercase() } }

    fun plays(m: Meta): List<Play> =
        if (m.videos.isEmpty() || m.type == "movie" || m.type == "tv") listOf(Play(ADDON, m.main.ifEmpty { m.id }, m.name, m.year, m.poster, m.type, series = m.key))
        else m.videos.map { Play(ADDON, it.id, m.name, if (it.season < 0) it.title else "S${it.season} É${it.num}", it.thumb.ifEmpty { m.poster }, m.type, series = m.key) }

    /** Source de l'épisode suivant : même groupe, sinon même addon, sinon la première lisible. */
    fun follow(l: List<Stream>, last: Stream?): Stream? {
        val ok = l.filter { it.url.isNotEmpty() }
        return ok.firstOrNull { last != null && last.binge.isNotEmpty() && it.addon == last.addon && it.binge == last.binge }
            ?: ok.firstOrNull { last != null && it.addon == last.addon && it.name == last.name } ?: ok.firstOrNull { it.addon == last?.addon } ?: ok.firstOrNull()
    }
}

/** Passerelle vers les écrans communs avec l'abonnement IPTV. */
fun Meta.item() = Item(if (type == "movie") MOVIE else if (type == "tv") LIVE else SERIES, id, name, icon = poster, rating = rating, year = year, backdrop = backdrop, plot = plot)
fun Meta.info() = Info(plot, genre, year, duration, rating, backdrop, cast, if (type == "movie" || type == "tv") emptyList() else videos.map { Episode(it.id, it.season, it.num, it.title, "", icon = it.thumb, plot = it.plot) })
