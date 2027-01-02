package com.seance.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationTest {
    private fun genres(n: String) = Genres.of(n)

    @Test fun genre_d_apres_le_nom_de_categorie() {
        assertEquals(listOf(Genre.ACTION), genres("FR| Action & Aventure"))
        assertEquals(listOf(Genre.COMEDY), genres("FR - COMÉDIE"))
        assertEquals(listOf(Genre.HORROR), genres("AR | أفلام رعب"))
        assertEquals(listOf(Genre.SCIFI), genres("EN: Sci-Fi"))
        assertEquals(listOf(Genre.DOC), genres("Documentaires animaux"))
        assertEquals(listOf(Genre.ACTION, Genre.THRILLER), genres("Action / Policier"))
        assertEquals(emptyList<Genre>(), genres("FR| Netflix"))
    }

    private fun resume(id: String, at: Long) = Resume(Play(MOVIE, id, id), 60_000, 600_000, at)
    private fun seen(id: String, at: Long) = Share.Seen(Item(LIVE, id, id), at)

    @Test fun reprendre_melange_films_et_directs_par_date() {
        val l = again(listOf(resume("a", 30), resume("b", 10)), listOf(seen("c", 20), seen("d", 0)))
        assertEquals(listOf("a", "c", "b", "d"), l.map { it.resume?.play?.id ?: it.channel!!.id })
    }

    @Test fun reprendre_limite_les_chaines() {
        val l = again(emptyList(), (1..12).map { seen("c$it", 100L - it) })
        assertEquals(6, l.size)
    }

    @Test fun la_rangee_reprendre_montre_huit_cartes_dont_deux_directs_au_plus() {
        val l = again((1..10).map { resume("f$it", 100L - 2 * it) }, (1..5).map { seen("c$it", 101L - it) })
        val s = short(l)
        assertEquals(8, s.size)
        assertEquals(listOf("c1", "c2"), s.mapNotNull { it.channel?.id })
        assertEquals((1..6).map { "f$it" }, s.mapNotNull { it.resume?.play?.id })
        assertEquals(3, short(l.take(3)).size)
    }

    @Test fun ce_soir_stable_dans_la_journee_sans_les_deja_montres() {
        val rated = (1..40).toList()
        val a = tonight(rated, setOf(1, 2, 3), 7, 10)
        assertEquals(a, tonight(rated, setOf(1, 2, 3), 7, 10))
        assertEquals(10, a.size)
        assertEquals(emptyList<Int>(), a.filter { it <= 3 })
    }

    @Test fun une_rangee_affichee_ne_bouge_plus_quand_les_notes_arrivent() {
        var row = settle(emptyList<Int>(), listOf(5, 3), 4)
        row = settle(row, listOf(9, 5, 7, 3), 4)
        assertEquals(listOf(5, 3, 9, 7), row)
        assertEquals(row, settle(row, listOf(11, 10, 9), 4))
    }
}
