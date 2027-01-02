package com.seance.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

private const val COLS = "kind,id,name,cat,icon,ext,epg,rating,year,backdrop,plot,url,added"

class Db(c: Context, private val changed: (String) -> Unit = {}) : SQLiteOpenHelper(c, "seance.db", null, 4) {
    init { setWriteAheadLoggingEnabled(true) }

    override fun onCreate(d: SQLiteDatabase) {
        d.execSQL("CREATE TABLE item(kind INTEGER,id TEXT,pos INTEGER,name TEXT,cat TEXT,icon TEXT,ext TEXT,epg TEXT,rating TEXT,year TEXT,backdrop TEXT,plot TEXT,url TEXT,added INTEGER,norm TEXT,PRIMARY KEY(kind,id))")
        d.execSQL("CREATE INDEX i_cat ON item(kind,cat,pos)")
        d.execSQL("CREATE TABLE cat(kind INTEGER,id TEXT,pos INTEGER,name TEXT,PRIMARY KEY(kind,id))")
        d.execSQL("CREATE TABLE episode(series TEXT,season INTEGER,num INTEGER,id TEXT,title TEXT,ext TEXT,url TEXT,icon TEXT)")
        d.execSQL("CREATE INDEX i_ep ON episode(series)")
        d.execSQL("CREATE TABLE epg(ch TEXT,s INTEGER,e INTEGER,title TEXT,descr TEXT)")
        d.execSQL("CREATE INDEX i_epg ON epg(ch,s)")
        d.execSQL("CREATE TABLE fav(kind INTEGER,id TEXT,at INTEGER,PRIMARY KEY(kind,id))")
        d.execSQL("CREATE TABLE progress(kind INTEGER,id TEXT,series TEXT,title TEXT,sub TEXT,icon TEXT,ext TEXT,url TEXT,pos INTEGER,dur INTEGER,at INTEGER,PRIMARY KEY(kind,id))")
        v2(d); v3(d); v4(d)
    }
    private fun v4(d: SQLiteDatabase) = d.execSQL("CREATE TABLE score(k TEXT PRIMARY KEY,imdb TEXT,rt TEXT,votes INTEGER,at INTEGER)")
    /** Journal des choix de l'utilisateur, seule chose partagée entre appareils. */
    private fun v3(d: SQLiteDatabase) {
        d.execSQL("CREATE TABLE journal(k TEXT PRIMARY KEY,at INTEGER,v TEXT)")
        d.execSQL("INSERT INTO journal SELECT 'f:'||kind||':'||id,at,'1' FROM fav")
        d.execSQL("INSERT INTO journal SELECT 'h:'||kind||':'||id,1,'1' FROM hidden")
        d.execSQL("INSERT INTO journal SELECT 'n:'||season,1,s||','||e FROM intro")
        val st = d.compileStatement("INSERT INTO journal VALUES(?,?,?)")
        d.rawQuery("SELECT $pc FROM progress", null).use { c -> while (c.moveToNext()) { val r = resume(c); st.bindString(1, "p:${r.play.kind}:${r.play.id}"); st.bindLong(2, c.getLong(10)); st.bindString(3, pack(r)); st.executeInsert() } }
    }
    private fun v2(d: SQLiteDatabase) {
        d.execSQL("CREATE INDEX i_posc ON item(kind,pos,cat)")
        d.execSQL("CREATE INDEX i_newc ON item(kind,added,cat)")
        d.execSQL("CREATE TABLE hidden(kind INTEGER,id TEXT,PRIMARY KEY(kind,id))")
        d.execSQL("CREATE TABLE intro(season TEXT PRIMARY KEY,s INTEGER,e INTEGER)")
    }

    override fun onUpgrade(d: SQLiteDatabase, a: Int, b: Int) {
        if (a < 2) { d.execSQL("DROP INDEX IF EXISTS i_pos"); d.execSQL("DROP INDEX IF EXISTS i_new"); v2(d) }
        if (a < 3) v3(d)
        if (a < 4) v4(d)
    }

    /** Sans adresse de lecture : elle peut contenir des identifiants. */
    private fun pack(r: Resume) = org.json.JSONObject().put("s", r.play.series).put("t", r.play.title).put("u", r.play.sub).put("i", r.play.icon).put("x", r.play.ext).put("p", r.pos).put("d", r.dur).toString()
    private fun mark(k: String, v: String?) {
        val d = writableDatabase
        val old = d.rawQuery("SELECT at FROM journal WHERE k=?", arrayOf(k)).use { if (it.moveToFirst()) it.getLong(0) else 0 }
        d.execSQL("INSERT OR REPLACE INTO journal VALUES(?,?,?)", arrayOf<Any?>(k, maxOf(System.currentTimeMillis(), old + 1), v))
        changed(k)
    }
    fun journal() = all("SELECT k,at,v FROM journal") { it.getString(0) to Rec(it.getLong(1), if (it.isNull(2)) null else it.getString(2)) }.toMap()
    fun kept(prefix: String) = all("SELECT k,at,v FROM journal WHERE v IS NOT NULL AND substr(k,1,${prefix.length})=? ORDER BY at", prefix) { it.getString(0) to Rec(it.getLong(1), it.getString(2)) }
    fun put(k: String, v: String?) = mark(k, v)

    /** Applique les changements venus d'un autre appareil. */
    fun apply(l: Map<String, Rec>) {
        val d = writableDatabase
        d.beginTransactionNonExclusive()
        try {
            for ((k, r) in l) {
                // Un changement fait ici entre-temps reste prioritaire.
                if (count("SELECT count(*) FROM journal WHERE k=? AND at>${r.at}", k) > 0) continue
                d.execSQL("INSERT OR REPLACE INTO journal VALUES(?,?,?)", arrayOf<Any?>(k, r.at, r.v))
                val rest = k.substring(2); val kind = rest.substringBefore(':').toIntOrNull(); val id = rest.substringAfter(':')
                when {
                    k.startsWith("n:") -> { val p = r.v?.split(',')?.mapNotNull { it.toLongOrNull() }; if (p?.size == 2) d.execSQL("INSERT OR REPLACE INTO intro VALUES(?,?,?)", arrayOf<Any>(rest, p[0], p[1])) else d.execSQL("DELETE FROM intro WHERE season=?", arrayOf(rest)) }
                    kind == null -> {}
                    k.startsWith("f:") -> if (r.v != null) d.execSQL("INSERT OR REPLACE INTO fav VALUES($kind,?,${r.at})", arrayOf(id)) else d.execSQL("DELETE FROM fav WHERE kind=$kind AND id=?", arrayOf(id))
                    k.startsWith("h:") -> if (r.v != null) d.execSQL("INSERT OR IGNORE INTO hidden VALUES($kind,?)", arrayOf(id)) else d.execSQL("DELETE FROM hidden WHERE kind=$kind AND id=?", arrayOf(id))
                    k.startsWith("p:") -> {
                        val o = r.v?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
                        if (o == null) d.execSQL("DELETE FROM progress WHERE kind=$kind AND id=?", arrayOf(id))
                        else {
                            val url = when (kind) { MOVIE -> all("SELECT url FROM item WHERE kind=$MOVIE AND id=?", id) { it.getString(0) }; EPISODE -> all("SELECT url FROM episode WHERE id=?", id) { it.getString(0) }; else -> emptyList() }.firstOrNull().orEmpty()
                            d.execSQL("INSERT OR REPLACE INTO progress VALUES($kind,?,?,?,?,?,?,?,?,?,${r.at})", arrayOf<Any>(id, o.optString("s"), o.optString("t"), o.optString("u"), o.optString("i"), o.optString("x"), url, o.optLong("p"), o.optLong("d")))
                        }
                    }
                }
            }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }

    /** Écarte les catégories masquées. */
    private fun open(kind: Int) = "cat NOT IN (SELECT id FROM hidden WHERE kind=$kind)"
    fun allCats() = all("SELECT c.kind,c.id,c.name,h.id IS NOT NULL FROM cat c LEFT JOIN hidden h ON h.kind=c.kind AND h.id=c.id ORDER BY c.kind,c.pos") { FilterCat(it.getInt(0), Cat(it.getString(1), it.getString(2)), it.getInt(3) == 1) }
    fun isHidden(i: Item) = count("SELECT count(*) FROM hidden WHERE kind=${i.kind} AND id=?", i.cat) > 0
    fun hide(l: List<Pair<Int, String>>, on: Boolean) {
        val d = writableDatabase
        d.beginTransactionNonExclusive()
        try {
            val st = d.compileStatement(if (on) "INSERT OR IGNORE INTO hidden VALUES(?,?)" else "DELETE FROM hidden WHERE kind=? AND id=?")
            l.forEach { st.bindLong(1, it.first.toLong()); st.bindString(2, it.second); st.executeUpdateDelete(); mark("h:${it.first}:${it.second}", if (on) "1" else null) }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }

    fun intro(season: String) = all("SELECT s,e FROM intro WHERE season=?", season) { Intro(it.getLong(0), it.getLong(1)) }.firstOrNull()
    fun setIntro(season: String, i: Intro) { writableDatabase.execSQL("INSERT OR REPLACE INTO intro VALUES(?,?,?)", arrayOf<Any>(season, i.start, i.end)); mark("n:$season", "${i.start},${i.end}") }

    // --- Grille du guide
    private val withEpg = "kind=$LIVE AND epg<>'' AND lower(epg) IN (SELECT ch FROM epg)"
    fun guideCats() = cats(LIVE).let { l -> val s = all("SELECT DISTINCT cat FROM item WHERE $withEpg") { it.getString(0) }.toSet(); l.filter { it.id in s } }
    /** Chaînes ayant un programme ; sans catégorie, les favorites. */
    fun guideRows(cat: String?) = if (cat == null) favs(LIVE).filter { it.epg.isNotEmpty() && count("SELECT count(*) FROM epg WHERE ch=?", it.epg.lowercase()) > 0 }
        else all("SELECT $COLS FROM item WHERE $withEpg AND cat=? ORDER BY pos", cat, f = ::item)
    fun programme(ch: String, now: Long) = Parse.tidy(all("SELECT s,e,title,descr FROM epg WHERE ch=? AND e>? ORDER BY s", ch, now.toString()) { Prog(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3)) })
    fun epgIds() = all("SELECT DISTINCT lower(epg) FROM item WHERE kind=$LIVE AND epg<>''") { it.getString(0) }.toHashSet()
    fun epgSamples(n: Int) = all("SELECT $COLS FROM item WHERE $withEpg GROUP BY lower(epg) ORDER BY pos LIMIT $n", f = ::item)
    fun epgTimes(ch: String, title: String) = all("SELECT s FROM epg WHERE ch=? AND title=?", ch, title) { it.getLong(0) }
    fun shiftEpg(ms: Long) = writableDatabase.execSQL("UPDATE epg SET s=s+$ms,e=e+$ms")

    /** Remplace une section du catalogue d'un bloc. Un résultat vide garde l'ancien contenu. */
    fun replace(kind: Int, cats: List<Cat>, eps: Boolean = false, fill: (add: (Item) -> Unit, ep: (String, Episode) -> Unit) -> List<Cat>): Int {
        val d = writableDatabase
        val before = count("SELECT count(*) FROM item WHERE kind=$kind")
        // Un pays entièrement masqué le reste quand le fournisseur lui ajoute une catégorie.
        val shut = allCats().filter { it.kind == kind }.groupBy { Parse.group(it.cat.name) }.filterValues { l -> l.all { it.hidden } }.keys
        d.beginTransactionNonExclusive()
        try {
            d.execSQL("DELETE FROM item WHERE kind=$kind")
            d.execSQL("DELETE FROM cat WHERE kind=$kind")
            if (eps) d.execSQL("DELETE FROM episode")
            var n = 0
            val st = d.compileStatement("INSERT OR IGNORE INTO item($COLS,pos,norm) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")
            val se = d.compileStatement("INSERT INTO episode VALUES(?,?,?,?,?,?,?,?)")
            val extra = fill({ i ->
                st.bindLong(1, kind.toLong())
                listOf(i.id, i.name, i.cat, i.icon, i.ext, i.epg, i.rating, i.year, i.backdrop, i.plot, i.url).forEachIndexed { k, v -> st.bindString(k + 2, v) }
                st.bindLong(13, i.added); st.bindLong(14, n.toLong()); st.bindString(15, Parse.fold(i.name))
                st.executeInsert(); n++
            }, { s, e ->
                se.bindString(1, s); se.bindLong(2, e.season.toLong()); se.bindLong(3, e.num.toLong())
                listOf(e.id, e.title, e.ext, e.url, e.icon).forEachIndexed { k, v -> se.bindString(k + 4, v) }
                se.executeInsert()
            })
            if (n == 0 && before > 0) return before
            val sc = d.compileStatement("INSERT OR IGNORE INTO cat VALUES(?,?,?,?)")
            (cats + extra).forEachIndexed { k, c ->
                sc.bindLong(1, kind.toLong()); sc.bindString(2, c.id); sc.bindLong(3, k.toLong()); sc.bindString(4, c.name); sc.executeInsert()
                if (Parse.group(c.name) in shut) d.execSQL("INSERT OR IGNORE INTO hidden VALUES($kind,?)", arrayOf(c.id))
            }
            d.execSQL("DELETE FROM cat WHERE kind=$kind AND id NOT IN (SELECT DISTINCT cat FROM item WHERE kind=$kind)")
            d.setTransactionSuccessful()
            return n
        } finally { d.endTransaction() }
    }

    fun replaceEpg(fill: ((String, Prog) -> Unit) -> Unit) {
        val d = writableDatabase
        d.beginTransactionNonExclusive()
        try {
            d.execSQL("DELETE FROM epg")
            val st = d.compileStatement("INSERT INTO epg VALUES(?,?,?,?,?)")
            fill { c, p -> st.bindString(1, c); st.bindLong(2, p.start); st.bindLong(3, p.end); st.bindString(4, p.title); st.bindString(5, p.desc); st.executeInsert() }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }

    private fun count(q: String, vararg a: String): Int = readableDatabase.rawQuery(q, a).use { it.moveToFirst(); it.getInt(0) }
    private fun <T> all(q: String, vararg a: String, f: (Cursor) -> T): List<T> = readableDatabase.rawQuery(q, a).use { c -> buildList(c.count) { while (c.moveToNext()) add(f(c)) } }
    private fun item(c: Cursor) = Item(c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getString(7), c.getString(8), c.getString(9), c.getString(10), c.getString(11), c.getLong(12))
    private fun q(s: String) = COLS.split(',').joinToString { "$s.$it" }

    fun cats(kind: Int) = all("SELECT id,name FROM cat WHERE kind=$kind AND id NOT IN (SELECT id FROM hidden WHERE kind=$kind) ORDER BY pos") { Cat(it.getString(0), it.getString(1)) }
    fun count(kind: Int, cat: String?) = if (cat == null) count("SELECT count(*) FROM item WHERE kind=$kind AND ${open(kind)}") else count("SELECT count(*) FROM item WHERE kind=$kind AND cat=?", cat)
    fun page(kind: Int, cat: String?, off: Int, n: Int) =
        if (cat == null) all("SELECT $COLS FROM item WHERE kind=$kind AND ${open(kind)} ORDER BY pos LIMIT $n OFFSET $off", f = ::item)
        else all("SELECT $COLS FROM item WHERE kind=$kind AND cat=? ORDER BY pos LIMIT $n OFFSET $off", cat, f = ::item)
    /** Rang d'un élément dans sa catégorie, ou dans tout le catalogue. */
    fun rank(i: Item, cat: String?): Int =
        if (cat == null) count("SELECT count(*) FROM item WHERE kind=${i.kind} AND ${open(i.kind)} AND pos<(SELECT pos FROM item WHERE kind=${i.kind} AND id=?)", i.id)
        else count("SELECT count(*) FROM item WHERE kind=${i.kind} AND cat=? AND pos<(SELECT pos FROM item WHERE kind=${i.kind} AND id=?)", cat, i.id)
    fun recent(kind: Int, n: Int) = all("SELECT $COLS FROM item WHERE kind=$kind AND ${open(kind)} ORDER BY added DESC LIMIT $n", f = ::item)
    fun recentIn(kind: Int, cats: List<String>, n: Int) = if (cats.isEmpty()) emptyList() else
        all("SELECT $COLS FROM item WHERE kind=$kind AND cat IN (${cats.joinToString(",") { "?" }}) ORDER BY added DESC LIMIT $n", *cats.toTypedArray(), f = ::item)
    /** Note gardée et sa date ; une note périmée (un mois, deux semaines si inconnue) est redemandée. */
    fun score(k: String): Pair<Score, Long>? = all("SELECT imdb,rt,votes,at FROM score WHERE k=?", k) { Score(it.getString(0), it.getString(1), it.getInt(2)) to it.getLong(3) }.firstOrNull()
        ?.takeIf { System.currentTimeMillis() - it.second < (if (it.first.empty) 14 else 30) * 86_400_000L }
    fun saveScore(k: String, s: Score) = writableDatabase.execSQL("INSERT OR REPLACE INTO score VALUES(?,?,?,?,?)", arrayOf<Any>(k, s.imdb, s.rt, s.votes, System.currentTimeMillis()))
    fun scores() = all("SELECT k,imdb,rt,votes FROM score") { it.getString(0) to Score(it.getString(1), it.getString(2), it.getInt(3)) }.toMap()
    private fun marks(l: List<String>) = l.joinToString(",") { "?" }
    fun countIn(kind: Int, cats: List<String>) = if (cats.isEmpty()) 0 else count("SELECT count(*) FROM item WHERE kind=$kind AND cat IN (${marks(cats)})", *cats.toTypedArray())
    /** Plusieurs catégories réunies, par nom ou les plus récentes d'abord. */
    fun pageIn(kind: Int, cats: List<String>, az: Boolean, off: Int, n: Int) = if (cats.isEmpty()) emptyList() else
        all("SELECT $COLS FROM item WHERE kind=$kind AND cat IN (${marks(cats)}) ORDER BY ${if (az) "norm" else "added DESC,pos"} LIMIT $n OFFSET $off", *cats.toTypedArray(), f = ::item)
    fun get(kind: Int, id: String) = all("SELECT $COLS FROM item WHERE kind=$kind AND id=?", id, f = ::item).firstOrNull()

    fun search(text: String, kind: Int, n: Int): List<Item> {
        val words = Parse.fold(text).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val where = words.joinToString(" AND ") { "norm LIKE ? ESCAPE '\\'" }
        val safe = words.map { it.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") }
        // Les mots entiers d'abord : « bein » doit donner beIN Sports avant Being Flynn.
        val whole = words.joinToString(" AND ") { "(' '||norm||' ') LIKE ? ESCAPE '\\'" }
        val args = safe.map { "%$it%" } + safe.map { "% $it %" }
        return all("SELECT $COLS FROM item WHERE kind=$kind AND ${open(kind)} AND $where ORDER BY ($whole) DESC,${if (kind == LIVE) "" else "length(norm),"}pos LIMIT $n", *args.toTypedArray(), f = ::item)
    }

    fun episodes(series: String) = all("SELECT id,season,num,title,ext,url,icon FROM episode WHERE series=? ORDER BY season,num", series) {
        Episode(it.getString(0), it.getInt(1), it.getInt(2), episodeTitle(it.getString(3)), it.getString(4), it.getString(5), it.getString(6))
    }
    fun epg(ch: String, now: Long) = all("SELECT s,e,title,descr FROM epg WHERE ch=? AND e>? ORDER BY s LIMIT 6", ch, now.toString()) { Prog(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3)) }

    fun isFav(kind: Int, id: String) = count("SELECT count(*) FROM fav WHERE kind=$kind AND id=?", id) > 0
    fun setFav(kind: Int, id: String, on: Boolean) {
        if (on) writableDatabase.insertWithOnConflict("fav", null, ContentValues().apply { put("kind", kind); put("id", id); put("at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
        else writableDatabase.delete("fav", "kind=$kind AND id=?", arrayOf(id))
        mark("f:$kind:$id", if (on) "1" else null)
    }
    fun favs(kind: Int) = all("SELECT ${q("i")} FROM fav f JOIN item i ON i.kind=f.kind AND i.id=f.id WHERE f.kind=$kind ORDER BY f.at DESC", f = ::item)

    fun saveProgress(p: Play, pos: Long, dur: Long) {
        writableDatabase.insertWithOnConflict("progress", null, ContentValues().apply {
            put("kind", p.kind); put("id", p.id); put("series", p.series); put("title", p.title); put("sub", p.sub); put("icon", p.icon)
            put("ext", p.ext); put("url", p.url); put("pos", pos); put("dur", dur); put("at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
        mark("p:${p.kind}:${p.id}", pack(Resume(p, pos, dur)))
    }
    private fun resume(c: Cursor) = Resume(Play(c.getInt(0), c.getString(1), c.getString(3), c.getString(4), c.getString(5), c.getString(6), c.getString(7), c.getString(2)), c.getLong(8), c.getLong(9), c.getLong(10))
    private val pc = "kind,id,series,title,sub,icon,ext,url,pos,dur,at"
    fun progress(kind: Int, id: String) = all("SELECT $pc FROM progress WHERE kind=$kind AND id=?", id, f = ::resume).firstOrNull()
    fun progressOf(series: String) = all("SELECT $pc FROM progress WHERE kind IN ($EPISODE,$ADDON) AND series=? ORDER BY at DESC", series, f = ::resume)
    /** Sort un titre de « Reprendre » ; pour une série, tous ses épisodes. Le retrait suit la synchro. */
    fun drop(p: Play) {
        val f = { c: Cursor -> c.getString(0) }
        val ids = if (p.kind == MOVIE || p.series.isEmpty()) listOf(p.id) else all("SELECT id FROM progress WHERE kind=${p.kind} AND series=?", p.series, f = f)
        ids.forEach { writableDatabase.delete("progress", "kind=${p.kind} AND id=?", arrayOf(it)); mark("p:${p.kind}:$it", null) }
    }
    /** À reprendre : ni à peine commencé ni terminé, une seule entrée par série. */
    fun resumes(addon: Boolean = false) = all("SELECT $pc FROM progress WHERE kind${if (addon) "=" else "<>"}$ADDON ORDER BY at DESC LIMIT 200", f = ::resume)
        .distinctBy { if (it.play.kind != MOVIE) "s" + it.play.series else "m" + it.play.id }
        .filter { it.dur > 0 && it.pos > 30_000 && it.pos < it.dur * 90 / 100 }
        // 20 par genre : des films récents ne font pas disparaître les séries.
        .groupBy { it.play.kind }.values.flatMap { it.take(20) }.sortedByDescending { it.at }

    /** Nouveaux identifiants : le catalogue est à recharger ; les choix liés aux numéros du fournisseur ne restent que chez le même serveur. */
    fun switchAccount(same: Boolean) {
        val d = writableDatabase
        listOf("item", "cat", "episode", "epg").forEach { d.delete(it, null, null) }
        if (same) return
        d.delete("fav", null, null); d.delete("hidden", null, null)
        d.delete("progress", "kind<>$ADDON", null); d.delete("intro", "season NOT LIKE '@%'", null)
        journal().keys.filterNot(Doc::shared).forEach { d.delete("journal", "k=?", arrayOf(it)) }
    }

    fun wipe() { listOf("item", "cat", "episode", "epg", "fav", "progress", "hidden", "intro", "journal").forEach { writableDatabase.delete(it, null, null) } }
}
