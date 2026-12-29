package com.seance.app

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.Reader
import java.text.Normalizer
import java.util.Base64

private val ITEM_KEYS = setOf(
    "stream_id", "series_id", "name", "title", "category_id", "stream_icon", "cover", "container_extension",
    "epg_channel_id", "rating", "year", "releaseDate", "release_date", "added", "last_modified", "backdrop_path", "plot",
)
private val MARKS = Regex("\\p{M}+")
private val VOD_EXT = setOf("mp4", "mkv", "avi", "mov", "m4v", "wmv", "mpg", "mpeg", "flv", "webm")
private val EPISODE_RX = Regex("^(.*?)[\\s._-]*\\bS(\\d{1,2})[\\s._-]*E(\\d{1,4})\\b", RegexOption.IGNORE_CASE)

data class M3uEntry(val name: String, val group: String, val logo: String, val tvgId: String, val url: String) {
    val ext = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
    val isVod = ext in VOD_EXT || "/movie/" in url || "/series/" in url
    val episode: Triple<String, Int, Int>? = if (!isVod) null else EPISODE_RX.find(name)?.let {
        Triple(it.groupValues[1].trim().ifEmpty { name }, it.groupValues[2].toInt(), it.groupValues[3].toInt())
    }
}

object Parse {
    /** Minuscules sans accents, pour la recherche. */
    fun fold(s: String): String =
        if (s.all { it.code < 128 }) s.lowercase()
        else MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase().replace("œ", "oe").replace("æ", "ae")

    /** Vrai si chaque mot cherché figure en entier dans le nom. */
    fun whole(name: String, text: String): Boolean = " ${fold(name)} ".let { n -> fold(text).split(' ').filter { it.isNotBlank() }.all { " $it " in n } }

    private val PREFIX = Regex("^\\s*([A-Z]{2,4}(?:/[A-Z]{2,4})?)\\s*(?:\\||:|- )")
    private val WORDS = mapOf(
        "FRANCE" to "FR", "QUÉBEC" to "CA", "QUEBEC" to "CA", "ENGLISH" to "EN", "TURKISH" to "TR", "TURKEY" to "TR", "GERMANY" to "DE", "ESPAÑA" to "ES", "SPAIN" to "ES",
        "INDIA" to "IN", "PAKISTAN" to "PK", "ITALY" to "IT", "NETHERLANDS" to "NL", "KURDISH" to "KU", "HEBREW" to "IL", "BULGARIYA" to "BG", "BULGARIA" to "BG",
        "RUSSAIN" to "RU", "RUSSIAN" to "RU", "MALTA" to "MT", "NORDIC" to "NORD", "SVENSKA" to "SE", "DANSK" to "DK", "ARABIC" to "AR",
    )
    // Codes que les fournisseurs n'emploient pas au sens de la norme.
    private val GROUPS = mapOf(
        "" to R.string.c_none, "AR" to R.string.c_ar, "EN" to R.string.c_en, "UK" to R.string.c_uk, "KU" to R.string.c_ku, "TS" to R.string.c_ts, "CS" to R.string.c_cs, "SR" to R.string.c_sr, "BH" to R.string.c_bh, "BN" to R.string.c_bn,
        "ASIA" to R.string.c_asia, "AFR" to R.string.c_afr, "LA" to R.string.c_la, "MYS" to R.string.c_mys, "NORD" to R.string.c_nord, "PT/BR" to R.string.c_ptbr,
    )
    /** Pays ou langue annoncé par le nom d'une catégorie ; vide s'il n'y en a pas. */
    fun group(cat: String): String = PREFIX.find(cat)?.groupValues?.get(1)
        ?: WORDS[cat.trim().substringBefore(' ').uppercase()]
        ?: if (cat.any { it in '\u0600'..'\u06FF' }) "AR" else ""
    fun groupName(g: String): String = GROUPS[g]?.let { tr(it) } ?: if (g.length == 2) java.util.Locale("", g).getDisplayCountry(java.util.Locale.getDefault()).ifEmpty { g } else g

    /** Nom d'une catégorie sans le pays qui la précède. */
    fun short(cat: String): String = PREFIX.replace(cat, "").trim().ifEmpty { cat }

    private val THEMES = listOf(
        R.string.th_faith to "quran|islam|muslim|christian|relig|☾|✟|قران|اسلامي|مسيحي",
        R.string.th_kids to "kids|enfant|jeunesse|cartoon|animation|اطفال|كرتون",
        R.string.th_music to "music|musique|musik|radio|anghami|موسيق",
        R.string.th_doc to "documenta|وثائق",
        R.string.th_cinema to "cinema|film|movie|serie|netflix|prime video|hbo|box office|vod|▶",
        R.string.th_news to "\\bnews|\\binfos?\\b|اخبار",
        R.string.th_sport to "sport|ppv|bein|dazn|ligue|liga|soccer|foot|tennis|equipe|\\bnba\\b|\\bufc\\b|⚽|رياض",
    ).map { it.first to Regex(it.second) }
    /** Thème d'une catégorie du direct, d'après son nom. */
    fun theme(cat: String): Int { val n = fold(cat); return THEMES.firstOrNull { it.second.containsMatchIn(n) }?.first ?: R.string.th_general }

    private val SIDE = Regex("kids|enfant|anime|animation|asia|wwe|اطفال")
    /** Catégories d'une plateforme : sans pays, arabes ou de la langue de l'app, et sans les rayons annexes, sauf s'il n'y a que ça. */
    fun platform(l: List<Cat>, words: Regex, lang: String): List<Cat> {
        val hit = l.filter { words.containsMatchIn(fold(it.name)) }
        val near = hit.filter { group(it.name).let { g -> g.isEmpty() || g == "AR" || g == lang } }.ifEmpty { hit }
        return near.filterNot { SIDE.containsMatchIn(fold(it.name)) }.ifEmpty { near }
    }

    fun year(s: String): String = Regex("(19|20)\\d{2}").find(s)?.value ?: ""

    private fun JsonReader.obj(want: Set<String>): Map<String, String> {
        val m = HashMap<String, String>()
        beginObject()
        while (hasNext()) {
            val n = nextName()
            if (n !in want) { skipValue(); continue }
            when (peek()) {
                JsonToken.STRING, JsonToken.NUMBER -> m[n] = nextString()
                JsonToken.BEGIN_ARRAY -> {
                    beginArray()
                    while (hasNext()) if (peek() == JsonToken.STRING) { val v = nextString(); if (n !in m) m[n] = v } else skipValue()
                    endArray()
                }
                else -> skipValue()
            }
        }
        endObject()
        return m
    }

    /** Parcourt une liste d'objets sans la charger en mémoire ; accepte aussi un objet indexé. */
    private fun each(r: Reader, want: Set<String>, f: (Map<String, String>) -> Unit) {
        val j = JsonReader(r).apply { isLenient = true }
        when (j.peek()) {
            JsonToken.BEGIN_ARRAY -> {
                j.beginArray()
                while (j.hasNext()) if (j.peek() == JsonToken.BEGIN_OBJECT) f(j.obj(want)) else j.skipValue()
                j.endArray()
            }
            JsonToken.BEGIN_OBJECT -> {
                j.beginObject()
                while (j.hasNext()) {
                    val name = j.nextName()
                    if (name.toIntOrNull() != null && j.peek() == JsonToken.BEGIN_OBJECT) f(j.obj(want)) else j.skipValue()
                }
                j.endObject()
            }
            JsonToken.NULL -> Unit
            else -> throw UserError(tr(R.string.unreadable))
        }
    }

    fun categories(r: Reader): List<Cat> {
        val out = ArrayList<Cat>()
        each(r, setOf("category_id", "category_name")) { m ->
            val id = m["category_id"] ?: return@each
            out += Cat(id, m["category_name"]?.trim().orEmpty().ifEmpty { UNNAMED })
        }
        return out
    }

    fun items(kind: Int, r: Reader, f: (Item) -> Unit) = each(r, ITEM_KEYS) { m ->
        val id = (if (kind == SERIES) m["series_id"] else m["stream_id"]) ?: return@each
        val name = (m["name"] ?: m["title"])?.trim().orEmpty()
        if (name.isEmpty()) return@each
        f(
            Item(
                kind, id, name, m["category_id"].orEmpty(), (m["stream_icon"] ?: m["cover"]).orEmpty(),
                m["container_extension"].orEmpty(), m["epg_channel_id"].orEmpty(),
                m["rating"].orEmpty().takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }.orEmpty(),
                year(m["year"] ?: m["releaseDate"] ?: m["release_date"] ?: ""),
                m["backdrop_path"].orEmpty(), m["plot"].orEmpty(),
                added = (m["added"] ?: m["last_modified"])?.toLongOrNull() ?: 0,
            )
        )
    }

    private fun JSONObject.s(vararg keys: String): String {
        for (k in keys) {
            val v = opt(k) ?: continue
            if (v is JSONArray) { val f = v.optString(0, ""); if (f.isNotEmpty()) return f; continue }
            if (v == JSONObject.NULL || v is JSONObject) continue
            val t = v.toString().trim()
            if (t.isNotEmpty() && t != "null") return t
        }
        return ""
    }

    private fun common(i: JSONObject) = Info(
        plot = i.s("plot", "description"), genre = i.s("genre"),
        year = year(i.s("releasedate", "releaseDate", "release_date", "year")),
        duration = i.s("duration_secs").toLongOrNull()?.takeIf { it > 0 }?.let { minutes(it / 60) } ?: "",
        rating = i.s("rating").takeIf { (it.toDoubleOrNull() ?: 0.0) > 0 }.orEmpty(),
        backdrop = i.s("backdrop_path"), cast = i.s("cast", "actors"), original = i.s("o_name"),
    )

    fun minutes(m: Long) = if (m >= 60) tr(R.string.hours_minutes, m / 60, (m % 60).toString().padStart(2, '0')) else tr(R.string.minutes, m)

    fun movieInfo(s: String): Info = common(JSONObject(s).optJSONObject("info") ?: JSONObject())

    fun seriesInfo(s: String): Info {
        val o = JSONObject(s)
        val eps = ArrayList<Episode>()
        fun add(a: JSONArray, seasonKey: Int?) {
            for (k in 0 until a.length()) {
                val e = a.optJSONObject(k) ?: continue
                val id = e.s("id")
                if (id.isEmpty()) continue
                val inf = e.optJSONObject("info") ?: JSONObject()
                val n = e.s("episode_num").toIntOrNull() ?: (k + 1)
                val season = e.s("season").toIntOrNull() ?: seasonKey ?: 1
                eps += Episode(id, season, n, e.s("title").ifEmpty { tr(R.string.episode_n, n) }, e.s("container_extension").ifEmpty { "mp4" }, "", inf.s("movie_image", "cover_big"), inf.s("plot"))
            }
        }
        when (val e = o.opt("episodes")) {
            is JSONObject -> e.keys().forEach { k -> e.optJSONArray(k)?.let { add(it, k.toIntOrNull()) } }
            is JSONArray -> for (k in 0 until e.length()) e.optJSONArray(k)?.let { add(it, k + 1) }
        }
        return common(o.optJSONObject("info") ?: JSONObject()).copy(episodes = eps.sortedWith(compareBy({ it.season }, { it.num })))
    }

    private fun b64(s: String) = runCatching { String(Base64.getMimeDecoder().decode(s), Charsets.UTF_8).trim() }.getOrDefault(s)

    private val STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    /**
     * L'heure écrite est celle du serveur : lue dans son fuseau, elle prime sur l'horodatage,
     * que certains serveurs calculent comme si cette heure était UTC.
     */
    fun shortEpg(s: String, zone: java.time.ZoneId? = null): List<Prog> {
        val a = JSONObject(s).optJSONArray("epg_listings") ?: return emptyList()
        return (0 until a.length()).mapNotNull { k ->
            val e = a.optJSONObject(k) ?: return@mapNotNull null
            val st = e.s("start_timestamp").toLongOrNull() ?: return@mapNotNull null
            val en = e.s("stop_timestamp", "end_timestamp").toLongOrNull() ?: return@mapNotNull null
            val at = zone?.let { z -> runCatching { java.time.LocalDateTime.parse(e.s("start"), STAMP).atZone(z).toEpochSecond() }.getOrNull() } ?: st
            Prog(at * 1000, (at + en - st) * 1000, b64(e.s("title")), b64(e.s("description")))
        }.sortedBy { it.start }
    }

    /** Lit une liste M3U ligne à ligne ; renvoie l'adresse du programme TV si elle est indiquée. */
    fun m3u(r: BufferedReader, f: (M3uEntry) -> Unit): String {
        var epg = ""
        var head: String? = null
        var group = ""
        var first = true
        r.forEachLine { raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEachLine
            if (first) {
                first = false
                if (!line.startsWith("#EXT")) throw UserError(tr(R.string.not_m3u))
            }
            when {
                line.startsWith("#EXTM3U") -> epg = (attr(line, "url-tvg").ifEmpty { attr(line, "x-tvg-url") }).substringBefore(',')
                line.startsWith("#EXTINF") -> { head = line; group = "" }
                line.startsWith("#EXTGRP:") -> group = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit
                else -> head?.let { h ->
                    val name = title(h).ifEmpty { attr(h, "tvg-name") }
                    if (name.isNotEmpty()) f(M3uEntry(name, attr(h, "group-title").ifEmpty { group }.ifEmpty { MISC }, attr(h, "tvg-logo"), attr(h, "tvg-id"), line))
                    head = null
                }
            }
        }
        return epg
    }

    private fun attr(line: String, key: String): String {
        val i = line.indexOf("$key=\"")
        if (i < 0) return ""
        val s = i + key.length + 2
        val e = line.indexOf('"', s)
        return if (e < 0) "" else line.substring(s, e).trim()
    }

    private fun title(line: String): String {
        var q = false
        for (i in line.indices) {
            if (line[i] == '"') q = !q
            if (line[i] == ',' && !q) return line.substring(i + 1).trim()
        }
        return line.substringAfterLast(',', "").trim()
    }

    /** « 20260101203000 +0100 » ; sans décalage, l'heure est lue en UTC. */
    fun xmltvTime(s: String): Long? {
        val t = s.trim()
        if (t.length < 14) return null
        fun n(a: Int, b: Int): Int { var v = 0; for (k in a until b) { val c = t[k] - '0'; if (c !in 0..9) return -1; v = v * 10 + c }; return v }
        val y = n(0, 4); val mo = n(4, 6); val d = n(6, 8); val h = n(8, 10); val mi = n(10, 12); val se = n(12, 14)
        if (y < 0 || mo !in 1..12 || d !in 1..31 || h !in 0..23 || mi !in 0..59 || se !in 0..60) return null
        val day = runCatching { java.time.LocalDate.of(y, mo, d).toEpochDay() }.getOrNull() ?: return null
        var off = 0
        val z = t.indexOfAny(charArrayOf('+', '-'), 14)
        if (z > 0) { if (t.length < z + 5) return null; val a = n(z + 1, z + 3); val b = n(z + 3, z + 5); if (a < 0 || b < 0) return null; off = (a * 60 + b) * if (t[z] == '-') -1 else 1 }
        return ((day * 1440 + h * 60 + mi - off) * 60 + se) * 1000
    }

    private val ENTITY = Regex("&(#x?[0-9a-fA-F]+|amp|lt|gt|quot|apos);")
    private fun plain(s: String): String {
        val t = s.trim().let { if (it.startsWith("<![CDATA[")) return it.removePrefix("<![CDATA[").removeSuffix("]]>").trim() else it }
        return if ('&' !in t) t else ENTITY.replace(t) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                else -> runCatching { String(Character.toChars(if (e[1] == 'x') e.substring(2).toInt(16) else e.substring(1).toInt())) }.getOrDefault("")
            }
        }
    }

    /**
     * Programme complet d'un fournisseur, plusieurs dizaines de mégaoctets : parcourt les octets et ne décode
     * que les émissions retenues par [keep].
     */
    fun xmltvFast(s: java.io.InputStream, keep: (String, Long, Long) -> Boolean, size: Int = 1 shl 18, f: (String, Prog) -> Unit) {
        var b = ByteArray(size); var len = 0; var p = 0; var eof = false
        val open = "<programme ".toByteArray(); val close = "</programme>".toByteArray()
        fun find(w: ByteArray, from: Int, to: Int): Int {
            var i = from; val last = to - w.size
            outer@ while (i <= last) { if (b[i] != w[0]) { i++; continue }; for (k in 1 until w.size) if (b[i + k] != w[k]) { i++; continue@outer }; return i }
            return -1
        }
        fun more(from: Int) {
            System.arraycopy(b, from, b, 0, len - from); len -= from; p = 0
            if (len == b.size) b = b.copyOf(b.size * 2)
            val n = s.read(b, len, b.size - len)
            if (n < 0) eof = true else len += n
        }
        val tags = listOf("title", "desc").map { "<$it".toByteArray() to "</$it>".toByteArray() }
        fun tag(k: Int, from: Int, to: Int): String {
            val a = find(tags[k].first, from, to); if (a < 0) return ""
            var g = a; while (g < to && b[g] != '>'.code.toByte()) g++
            val z = find(tags[k].second, g, to)
            return if (z <= g) "" else plain(String(b, g + 1, z - g - 1, Charsets.UTF_8))
        }
        while (true) {
            val a = find(open, p, len)
            if (a < 0) { if (eof) return; more(maxOf(p, len - open.size)); continue }
            var h = a; while (h < len && b[h] != '>'.code.toByte()) h++
            if (h < len && b[h - 1] == '/'.code.toByte()) { p = h; continue }
            val z = find(close, h, len)
            if (z < 0) { if (eof) return; more(a); continue }
            val head = String(b, a, h - a, Charsets.UTF_8)
            val ch = plain(attr(head, "channel")); val st = xmltvTime(attr(head, "start")); val en = xmltvTime(attr(head, "stop"))
            if (ch.isNotEmpty() && st != null && en != null && keep(ch, st, en)) f(ch, Prog(st, en, tag(0, h, z), tag(1, h, z)))
            p = z + close.size
        }
    }

    /** Trie, retire les doublons et arrête chaque émission au début de la suivante. */
    fun tidy(l: List<Prog>): List<Prog> {
        val s = l.filter { it.end > it.start }.sortedBy { it.start }.distinctBy { it.start }
        return s.mapIndexed { k, g -> val n = s.getOrNull(k + 1); if (n != null && n.start < g.end) g.copy(end = n.start) else g }
    }

    fun xmltv(p: XmlPullParser, f: (String, Prog) -> Unit) {
        var ch = ""; var st: Long? = null; var en: Long? = null; var ti = ""; var de = ""
        while (true) {
            when (p.next()) {
                XmlPullParser.END_DOCUMENT -> return
                XmlPullParser.START_TAG -> when (p.name) {
                    "programme" -> {
                        ch = p.getAttributeValue(null, "channel").orEmpty()
                        st = xmltvTime(p.getAttributeValue(null, "start").orEmpty())
                        en = xmltvTime(p.getAttributeValue(null, "stop").orEmpty())
                        ti = ""; de = ""
                    }
                    "title" -> if (ti.isEmpty()) ti = p.nextText().trim()
                    "desc" -> if (de.isEmpty()) de = p.nextText().trim()
                }
                XmlPullParser.END_TAG -> if (p.name == "programme") {
                    val a = st; val b = en
                    if (a != null && b != null && ch.isNotEmpty()) f(ch, Prog(a, b, ti, de))
                }
            }
        }
    }
}
