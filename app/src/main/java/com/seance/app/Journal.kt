package com.seance.app

import org.json.JSONArray
import org.json.JSONObject

/** Dernier état d'une donnée de l'utilisateur ; v est nul quand elle a été retirée. */
data class Rec(val at: Long, val v: String?)

/**
 * Document partagé entre appareils. Pour chaque donnée, le changement le plus récent gagne.
 * Les données propres à un abonnement IPTV sont rangées sous son empreinte.
 */
class Doc(val common: Map<String, Rec> = emptyMap(), val accounts: Map<String, Map<String, Rec>> = emptyMap()) {
    fun json(): String {
        fun part(m: Map<String, Rec>) = JSONObject().also { o -> m.toSortedMap().forEach { (k, r) -> o.put(k, JSONArray().put(r.at).put(r.v ?: JSONObject.NULL)) } }
        return JSONObject().put("v", VERSION).put("common", part(common)).put("accounts", JSONObject().also { o -> accounts.forEach { (h, m) -> o.put(h, part(m)) } }).toString()
    }
    companion object {
        const val VERSION = 1
        private const val MAX_PROGRESS = 1500
        fun shared(k: String) = k.startsWith("a:") || k.startsWith("w:") || k.startsWith("p:$ADDON:") || k.startsWith("n:@")

        fun parse(s: String): Doc {
            val o = JSONObject(s)
            if (o.getInt("v") > VERSION) throw UserError(tr(R.string.newer_version))
            fun part(p: JSONObject?) = p?.keys()?.asSequence()?.mapNotNull { k -> p.optJSONArray(k)?.let { k to Rec(it.getLong(0), if (it.isNull(1)) null else it.getString(1)) } }?.toMap().orEmpty()
            val a = o.optJSONObject("accounts")
            return Doc(part(o.optJSONObject("common")), a?.keys()?.asSequence()?.associateWith { part(a.optJSONObject(it)) }.orEmpty())
        }
        private fun newer(a: Rec, b: Rec?) = b == null || a.at > b.at || (a.at == b.at && a.v.orEmpty() > b.v.orEmpty())
        fun merge(a: Map<String, Rec>, b: Map<String, Rec>): Map<String, Rec> {
            val m = HashMap(a)
            b.forEach { (k, r) -> if (newer(r, m[k])) m[k] = r }
            val p = m.keys.filter { it.startsWith("p:") }
            if (p.size > MAX_PROGRESS) p.sortedWith(compareByDescending<String> { m.getValue(it).at }.thenBy { it }).drop(MAX_PROGRESS).forEach { m.remove(it) }
            return m
        }
        fun merge(a: Doc, b: Doc) = Doc(merge(a.common, b.common), (a.accounts.keys + b.accounts.keys).associateWith { merge(a.accounts[it].orEmpty(), b.accounts[it].orEmpty()) })
        /** Ce que l'appareil doit encore appliquer. */
        fun missing(local: Map<String, Rec>, all: Map<String, Rec>) = all.filter { (k, r) -> newer(r, local[k]) }
    }
    fun same(o: Doc) = common == o.common && accounts.filterValues { it.isNotEmpty() } == o.accounts.filterValues { it.isNotEmpty() }
}

/**
 * Réglages rangés à part du journal : les identifiants et la clé ne sont gardés que chiffrés sur l'appareil.
 * Ils voyagent dans la partie commune du fichier, sous des clés « c: ».
 */
object Settings {
    const val ACCOUNT = "c:account"
    const val OMDB = "c:omdb"
    const val LANGUAGE = "c:lang"
    fun mine(k: String) = k.startsWith("c:")

    fun pack(a: Account): String = JSONObject().put("s", a.server).put("u", a.user).put("p", a.pass).put("m", a.m3u).toString()
    fun account(v: String?): Account? = runCatching {
        val o = JSONObject(v!!)
        Account(o.getString("s"), o.getString("u"), o.getString("p"), o.getString("m")).takeIf { it.server.isNotEmpty() || it.m3u.isNotEmpty() }
    }.getOrNull()

    /** Ce que l'appareil propose à la sauvegarde. Un appareil vide ne propose rien, donc n'écrase rien. Date 1 : réglage antérieur à la synchro. */
    fun records(account: String?, accountAt: Long, omdb: String?, omdbAt: Long, lang: String?, langAt: Long): Map<String, Rec> = buildMap {
        if (account != null) put(ACCOUNT, Rec(accountAt.coerceAtLeast(1), account))
        if (!omdb.isNullOrEmpty() || omdbAt > 0) put(OMDB, Rec(omdbAt.coerceAtLeast(1), omdb?.ifEmpty { null }))
        if (!lang.isNullOrEmpty()) put(LANGUAGE, Rec(langAt.coerceAtLeast(1), lang))
    }
}
