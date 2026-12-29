package com.seance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingsTest {
    @Test fun nettoieLesNomsDeFournisseur() {
        assertEquals(Title("Inception", "2010"), Ratings.title("FR - Inception (2010)"))
        assertEquals(Title("Dune Part Two", "2024"), Ratings.title("|AR| Dune Part Two 4K [2024]"))
        assertEquals(Title("Heat", "1995"), Ratings.title("EN| Heat - 1995"))
        assertEquals(Title("1917", "2019"), Ratings.title("1917 (2019)"))
        assertEquals(Title("2012", ""), Ratings.title("2012"))
        assertEquals(Title("Spider-Man", ""), Ratings.title("Spider-Man FHD"))
    }

    @Test fun litLesDeuxNotes() {
        val s = Ratings.parse("""{"Response":"True","imdbRating":"8.8","imdbVotes":"2,500,000","Ratings":[{"Source":"Rotten Tomatoes","Value":"87%"}]}""")
        assertEquals(Score("8.8", "87%", 2_500_000), s)
        assertEquals(87, s.rank)
        assertTrue(Ratings.parse("""{"Response":"False","Error":"Movie not found!"}""").empty)
        assertEquals(Score("", "", 0), Ratings.parse("""{"Response":"True","imdbRating":"N/A","imdbVotes":"N/A"}"""))
    }
}
