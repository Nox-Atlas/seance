package com.seance.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import coil3.SingletonImageLoader
import java.io.FileNotFoundException
import java.security.MessageDigest

/** Reprises offertes au lanceur TV : ni adresse, ni identifiant, ni nom interne n'en sort. */
object Share {
    const val AUTHORITY = "com.seance.app.reprises"
    const val ACTION = "com.seance.app.REPRENDRE"
    const val EXTRA = "cle"
    /** Ouvre la fiche du titre désigné par [EXTRA]. */
    const val PAGE = "com.seance.app.FICHE"
    /** Ouvre l'onglet du direct. */
    const val TV = "com.seance.app.DIRECT"
    /** Par genre : les chaînes ne chassent pas les films de la liste. */
    const val MAX = 8
    val COLUMNS = arrayOf("cle", "genre", "titre", "sous_titre", "position", "duree", "vu", "image", "synopsis", "fond")
    private val KEY = Regex("[0-9a-f]{32}")

    /** Chaîne regardée et heure du dernier visionnage, 0 si elle est antérieure à la 0.6.0. */
    class Seen(val item: Item, val at: Long)
    class Entry(val key: String, val genre: String, val title: String, val sub: String, val pos: Long, val dur: Long, val at: Long, val icon: String, val resume: Resume? = null, val channel: Item? = null, val about: About = About()) {
        val image get() = if (icon.isEmpty()) "" else "content://$AUTHORITY/image/$key"
        val wide get() = if (about.backdrop.isEmpty()) "" else "content://$AUTHORITY/fond/$key"
        fun row() = arrayOf<Any>(key, genre, title, sub, pos, dur, at, image, clean(about.plot), wide)
    }

    /** Résumé et grande image d'un titre. L'adresse de l'image reste dans Séance. */
    class About(val plot: String = "", val backdrop: String = "")

    /** Où sont rangés le résumé et la grande image : ceux d'un épisode sont ceux de sa série. */
    fun aboutKey(p: Play): String? = when (p.kind) { MOVIE -> "$MOVIE:${p.id}"; EPISODE -> "$SERIES:${p.series}"; else -> null }

    /** Clé stable, mais sans lien visible avec l'identifiant du fournisseur. */
    fun key(salt: String, kind: Int, id: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt/$kind/$id".toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    /** Certaines listes M3U mettent une adresse à la place du nom. */
    private fun clean(s: String) = if ("://" in s) "" else s

    fun entries(resumes: List<Resume>, seen: List<Seen>, salt: String, about: (Play) -> About = { About() }): List<Entry> =
        (resumes.map { r ->
            val p = r.play
            val genre = when (p.kind) { MOVIE -> "film"; EPISODE -> "episode"; else -> "streaming" }
            Entry(key(salt, p.kind, p.id), genre, clean(p.title), if (p.kind == MOVIE) "" else clean(p.label), r.pos, r.dur, r.at, p.icon, resume = r, about = about(p))
        } + seen.map { s -> Entry(key(salt, LIVE, s.item.id), "direct", clean(s.item.name), "", 0, 0, s.at, s.item.icon, channel = s.item) })
            .sortedByDescending { it.at }.groupBy { it.genre }.values.flatMap { it.take(MAX) }.sortedByDescending { it.at }

    /** Chaînes favorites, servies à part : un lanceur qui ne lit que les reprises ne les voit pas. */
    const val FAVOURITES = 50
    fun favourites(channels: List<Seen>, salt: String): List<Entry> =
        channels.take(FAVOURITES).map { s -> Entry(key(salt, LIVE, s.item.id), "direct", clean(s.item.name), "", 0, 0, s.at, s.item.icon, channel = s.item) }

    fun find(l: List<Entry>, key: String?): Entry? = if (key == null || !KEY.matches(key)) null else l.firstOrNull { it.key == key }

    fun guard(match: Int) { if (match != PackageManager.SIGNATURE_MATCH) throw SecurityException("Réservé aux applications signées avec la clé de Séance") }

    /** Demande du lanceur : la clé seule pour reprendre, « fiche:clé » ou « direct » ; null si l'intention n'est pas de lui. */
    fun asked(i: Intent?): String? {
        if (i == null || i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        fun key() = runCatching { i.getStringExtra(EXTRA) }.getOrNull().orEmpty()
        return when (i.action) { ACTION -> key(); PAGE -> "fiche:" + key(); TV -> "direct"; else -> null }
    }
}

class ShareProvider : ContentProvider() {
    override fun onCreate() = true

    private fun guard() = Share.guard(context!!.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()))

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        guard()
        val rows = when (uri.path) { "/liste" -> Repo.shared(); "/favoris" -> Repo.sharedFavourites(); else -> throw IllegalArgumentException("Adresse inconnue") }
        val c = MatrixCursor(Share.COLUMNS)
        rows.forEach { c.addRow(it.row()) }
        c.setNotificationUri(context!!.contentResolver, Repo.SHARED)
        return c
    }

    /** Sert l'image déjà téléchargée par l'app, sans jamais aller la chercher. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        guard()
        if (mode != "r") throw SecurityException("Lecture seule")
        val s = uri.pathSegments
        val e = if (s.size == 2) Repo.sharedEntry(s[1]) else null
        val icon = when (s.getOrNull(0)) { "image" -> e?.icon; "fond" -> e?.about?.backdrop; else -> null }.orEmpty()
        if (icon.isEmpty()) throw FileNotFoundException("Image absente")
        val shot = runCatching { SingletonImageLoader.get(context!!).diskCache?.openSnapshot(icon) }.getOrNull() ?: throw FileNotFoundException("Image absente")
        return shot.use { ParcelFileDescriptor.open(it.data.toFile(), ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    override fun getType(uri: Uri) = if (uri.path == "/liste" || uri.path == "/favoris") "vnd.android.cursor.dir/vnd.${Share.AUTHORITY}" else "image/*"
    override fun insert(uri: Uri, values: ContentValues?): Uri? { guard(); throw UnsupportedOperationException("Lecture seule") }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int { guard(); throw UnsupportedOperationException("Lecture seule") }
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int { guard(); throw UnsupportedOperationException("Lecture seule") }
}
