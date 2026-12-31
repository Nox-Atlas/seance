package com.seance.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject

/** Notes d'un titre ; [imdb] est vide quand OMDb ne le connaît pas. */
data class Score(val imdb: String = "", val rt: String = "", val votes: Int = 0) {
    val empty get() = imdb.isEmpty() && rt.isEmpty()
    /** Sur 100 : moyenne des notes présentes. */
    val rank get(): Int {
        val l = listOfNotNull(imdb.toDoubleOrNull()?.times(10), rt.removeSuffix("%").toDoubleOrNull())
        return if (l.isEmpty()) 0 else l.average().toInt()
    }
}

/** Titre tel qu'OMDb peut le reconnaître. */
data class Title(val name: String, val year: String)

/** Notes IMDb et Rotten Tomatoes, demandées à OMDb avec la clé de l'utilisateur. */
object Ratings {
    private val TAGGED = Regex("^\\s*(\\|[^|]{1,12}\\||\\[[^\\]]{1,12}\\]|[A-Z0-9+]{2,6}(/[A-Z]{2,4})?\\s*(\\||:\\s|\\s-\\s|-\\s))\\s*")
    private val YEAR = Regex("[(\\[]\\s*((19|20)\\d{2})\\s*[)\\]]|\\s[-|]?\\s*((19|20)\\d{2})\\s*$")
    private val BRACKETS = Regex("\\([^)]*\\)|\\[[^\\]]*\\]")
    private val NOISE = Regex("\\b(4K|8K|UHD|FHD|HD|SD|HDR|HEVC|H265|X265|1080P|720P|2160P|VOSTFR|VOST|VF|VFF|MULTI|SUBS?|DUAL AUDIO)\\b")
    private val SPACES = Regex("\\s+")

    fun title(name: String, year: String = ""): Title {
        var s = name
        while (true) { val t = TAGGED.replaceFirst(s, ""); if (t == s || t.isBlank()) break; s = t }
        s = NOISE.replace(s, " ")
        val m = YEAR.findAll(s).lastOrNull()
        val y = m?.let { it.groupValues[1].ifEmpty { it.groupValues[3] } }.orEmpty()
        if (m != null && s.removeRange(m.range).isNotBlank()) s = s.removeRange(m.range)
        s = SPACES.replace(BRACKETS.replace(s, " "), " ").trim(' ', '-', '|', ':', '_', '.')
        return Title(s, year.ifEmpty { y })
    }

    fun parse(json: String): Score {
        val o = JSONObject(json)
        if (o.optString("Response") != "True") return Score()
        fun v(k: String) = o.optString(k).takeIf { it != "N/A" }.orEmpty()
        val a = o.optJSONArray("Ratings")
        val rt = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }.firstOrNull { it.optString("Source") == "Rotten Tomatoes" }?.optString("Value").orEmpty()
        return Score(v("imdbRating"), rt, v("imdbVotes").replace(",", "").toIntOrNull() ?: 0)
    }

    /** Change quand de nouvelles notes sont enregistrées. */
    val rev = MutableStateFlow(0)
    /** Faux après un refus de la clé ou le quota du jour atteint. */
    @Volatile private var stopped = 0L
    private var job: Job? = null
    /** Demandes en tâche de fond encore permises aujourd'hui, tous écrans réunis : le reste du quota sert aux fiches. */
    private var left = 300
    private var day = 0L
    /** Titres d'origine déjà essayés depuis le démarrage. */
    private val retried = java.util.Collections.synchronizedSet(HashSet<String>())

    val key get() = Repo.secret("omdb").orEmpty()
    private fun id(kind: Int, t: Title) = "$kind|${Parse.fold(t.name)}|${t.year}"

    private class Refused : Exception()

    private fun ask(key: String, kind: Int, t: Title): Score {
        val u = "https://www.omdbapi.com/".toHttpUrl().newBuilder().addQueryParameter("apikey", key).addQueryParameter("t", t.name)
            .addQueryParameter("type", if (kind == SERIES) "series" else "movie")
        if (t.year.isNotEmpty()) u.addQueryParameter("y", t.year)
        return Repo.http.newCall(Request.Builder().url(u.build()).build()).execute().use { r ->
            if (r.code == 401) throw Refused()
            if (!r.isSuccessful) throw java.io.IOException()
            parse(r.body!!.string())
        }
    }

    /** Null tant que la note n'est pas connue. [original] : titre d'origine donné par le fournisseur. */
    suspend fun of(i: Item, year: String = "", original: String = ""): Score? {
        if (i.kind != MOVIE && i.kind != SERIES) return null
        val t = title(i.name, year.ifEmpty { i.year })
        if (t.name.isEmpty()) return null
        val k = id(i.kind, t)
        val known = Repo.io { score(k) }
        if (known != null && !known.first.empty) return known.first
        val key = key
        if (key.isEmpty() || System.currentTimeMillis() < stopped) return known?.first
        // Un titre inconnu sous son nom affiché peut l'être sous son titre d'origine.
        if (known != null && (original.isEmpty() || !retried.add(k))) return known.first
        return try {
            val s = withContext(Dispatchers.IO) { ask(key, i.kind, if (original.isEmpty()) t else title(original, t.year)) }
            Repo.io { saveScore(k, s) }
            if (!s.empty) rev.update { it + 1 }
            s
        } catch (e: Refused) { stopped = System.currentTimeMillis() + 3600_000; null
        } catch (e: java.io.IOException) { null
        } catch (e: org.json.JSONException) { null }
    }

    /** Null : clé acceptée et enregistrée. Sinon le message à afficher. */
    suspend fun setKey(k: String): String? {
        val v = k.trim()
        if (v.isEmpty()) { Repo.secret("omdb", null); Repo.stamp("omdb_at"); Cloud.changed(Settings.OMDB); rev.update { it + 1 }; return null }
        return try {
            withContext(Dispatchers.IO) { ask(v, MOVIE, Title("Inception", "2010")) }
            Repo.secret("omdb", v); Repo.stamp("omdb_at"); Cloud.changed(Settings.OMDB); stopped = 0; rev.update { it + 1 }; null
        } catch (e: Refused) { tr(R.string.omdb_refused)
        } catch (e: Exception) { Repo.friendly(e) }
    }

    /** Complète en tâche de fond les notes manquantes ; le reste du quota sert aux fiches. */
    fun fill(l: List<Item>) {
        if (key.isEmpty() || job?.isActive == true) return
        val today = java.time.LocalDate.now().toEpochDay()
        if (day != today) { day = today; left = 300 }
        job = Repo.scope.launch {
            for (i in l) {
                if (left == 0 || System.currentTimeMillis() < stopped) break
                val t = title(i.name, i.year)
                if (t.name.isEmpty() || Repo.io { score(id(i.kind, t)) } != null) continue
                of(i); left--
                delay(250)
            }
        }
    }

    /** Les titres notés d'abord, du meilleur au moins bon ; les autres gardent leur ordre. */
    suspend fun ranked(l: List<Item>): List<Pair<Item, Score?>> = Repo.io {
        val known = scores()
        l.map { i -> val t = title(i.name, i.year); i to known[id(i.kind, t)]?.takeIf { it.votes >= 1000 } }.sortedByDescending { it.second?.rank ?: 0 }
    }

    /** Les mieux notés parmi les titres déjà connus. */
    suspend fun best(l: List<Item>, n: Int): List<Item> = Repo.io {
        l.mapNotNull { i -> val t = title(i.name, i.year); score(id(i.kind, t))?.first?.takeIf { it.votes >= 1000 && it.rank >= 70 }?.let { Triple(i, it.rank, id(i.kind, t)) } }
            .distinctBy { it.third }.sortedByDescending { it.second }.take(n).map { it.first }
    }
}
