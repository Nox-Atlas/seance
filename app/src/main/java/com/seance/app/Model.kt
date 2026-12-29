package com.seance.app

const val LIVE = 0
const val MOVIE = 1
const val SERIES = 2
const val EPISODE = 3
/** Vidéo fournie par un addon. */
const val ADDON = 4

data class Item(
    val kind: Int, val id: String, val name: String, val cat: String = "", val icon: String = "",
    val ext: String = "", val epg: String = "", val rating: String = "", val year: String = "",
    val backdrop: String = "", val plot: String = "", val url: String = "", val added: Long = 0,
)

private val SEP = Regex("^[\\s]*[#=*_~•─━▬▼►★-]{3,}.*")
/** Fausse chaîne qui sert de titre de section chez les fournisseurs (« ##### SPORT ##### »). */
val Item.isTitle get() = kind == LIVE && SEP.matches(name)
fun Item.titleText() = name.trim { !it.isLetterOrDigit() }.ifEmpty { name }

data class Cat(val id: String, val name: String) {
    /** Nom affiché : [name] sert aussi d'identifiant synchronisé et ne change pas avec la langue. */
    val label get() = when (name) { MISC -> tr(R.string.misc); UNNAMED -> tr(R.string.no_name); else -> name }
}
const val MISC = "Divers"
const val UNNAMED = "Sans nom"
private val PLAIN = Regex("^Épisode (\\d+)$")
fun episodeTitle(s: String) = PLAIN.find(s)?.let { tr(R.string.episode_n, it.groupValues[1]) } ?: s
data class FilterCat(val kind: Int, val cat: Cat, val hidden: Boolean)
/** Intro d'une saison, en millisecondes. */
data class Intro(val start: Long, val end: Long)
data class Prog(val start: Long, val end: Long, val title: String, val desc: String)
data class Episode(val id: String, val season: Int, val num: Int, val title: String, val ext: String, val url: String = "", val icon: String = "", val plot: String = "")
data class Info(
    val plot: String = "", val genre: String = "", val year: String = "", val duration: String = "",
    val rating: String = "", val backdrop: String = "", val cast: String = "", val episodes: List<Episode> = emptyList(),
    val original: String = "",
)

/** Un élément lisible : film ou épisode. */
data class Play(
    val kind: Int, val id: String, val title: String, val sub: String = "", val icon: String = "",
    val ext: String = "", val url: String = "", val series: String = "",
)
data class Resume(val play: Play, val pos: Long, val dur: Long, val at: Long = 0)

data class Account(val server: String, val user: String, val pass: String, val m3u: String = "") {
    val isM3u get() = m3u.isNotEmpty()
    override fun toString() = "Account(masqué)"
}
