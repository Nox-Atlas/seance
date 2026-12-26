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
            if (o.getInt("v") > VERSION) throw UserError("Un autre appareil utilise une version plus récente de Séance. Mets celle-ci à jour.")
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
