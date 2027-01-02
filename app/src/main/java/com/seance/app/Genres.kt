package com.seance.app

/** Genres tirés du nom des catégories du fournisseur. Motifs sans accents : les noms sont comparés repliés. */
enum class Genre(val label: Int, words: String) {
    ACTION(R.string.ge_action, "action|aventure|adventure|اكشن|مغامر"),
    COMEDY(R.string.ge_comedy, "comed|humour|stand ?up|كوميد"),
    DRAMA(R.string.ge_drama, "drame|drama|دراما"),
    THRILLER(R.string.ge_thriller, "thriller|polic|crime|suspense|mystery|mystere|اثارة|جريمة"),
    HORROR(R.string.ge_horror, "horror|horreur|epouvante|رعب"),
    ROMANCE(R.string.ge_romance, "romance|romanti|رومانس"),
    SCIFI(R.string.ge_scifi, "sci[ -]?fi|science[ -]?fiction|\\bsf\\b|fantast|fantasy|خيال"),
    ANIMATION(R.string.ge_animation, "animation|animes?\\b|cartoon|dessins? anime|manga|كرتون|انمي|انيميشن"),
    FAMILY(R.string.ge_family, "family|famil|famille|kids|enfant|jeunesse|عايل|عائل|اطفال"),
    DOC(R.string.ge_doc, "docu|وثايق|وثائق");

    val words = Regex(words)
}

object Genres {
    fun of(category: String): List<Genre> = Parse.fold(Parse.short(category)).let { n -> Genre.entries.filter { it.words.containsMatchIn(n) } }
}

/** Une carte de « Reprendre » : un titre entamé ou une chaîne regardée. */
class Again(val at: Long, val resume: Resume? = null, val channel: Item? = null) {
    val id get() = resume?.let { "${it.play.kind}:${it.play.id}" } ?: "$LIVE:${channel!!.id}"
}

private const val CHANNELS = 6
fun again(resumes: List<Resume>, seen: List<Share.Seen>, max: Int = 20): List<Again> =
    (resumes.map { Again(it.at, resume = it) } + seen.take(CHANNELS).map { Again(it.at, channel = it.item) }).sortedByDescending { it.at }.take(max)

private const val SHORT = 8
private const val SHORT_CHANNELS = 2
/** Les cartes montrées dans la rangée ; le reste est derrière « Tout voir ». */
fun short(l: List<Again>): List<Again> { var channels = 0; return l.filter { it.channel == null || channels++ < SHORT_CHANNELS }.take(SHORT) }

/** Une rangée déjà affichée ne bouge plus : les nouvelles notes ne font qu'ajouter des titres au bout, jusqu'à [max]. */
fun <T> settle(old: List<T>, new: List<T>, max: Int): List<T> = if (old.size >= max) old else (old + new).distinct().take(max)

/** Suggestions du jour : le même tirage toute la journée, sans ce qui est déjà montré ailleurs. */
fun <T> tonight(rated: List<T>, shown: Set<T>, day: Long, n: Int): List<T> = rated.filterNot { it in shown }.shuffled(kotlin.random.Random(day)).take(n)
