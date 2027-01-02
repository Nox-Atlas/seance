package com.seance.app

import android.content.pm.PackageManager
import org.junit.Assert.*
import org.junit.Test

class ShareTest {
    init { TestTexts.french() }
    private val secrets = listOf("http://srv.tv:80/movie/paul/s3cret/1.mkv", "https://addon.tv/CLEPRIVEE/stream", "http://srv.tv/paul/s3cret/logo.png")
    private val film = Resume(Play(MOVIE, "4711", "Film", "2024", secrets[2], "mkv", secrets[0]), 60_000, 6_000_000, 300)
    private val episode = Resume(Play(EPISODE, "8822", "Série", "S2 É4", "", "mkv", secrets[0], "99"), 70_000, 3_000_000, 500)
    private val addon = Resume(Play(ADDON, secrets[1], "Anime", "S1 É3", secrets[2], "series", secrets[1], "@series/kitsu:1"), 80_000, 1_500_000, 400)
    private val seen = listOf(Share.Seen(Item(LIVE, "5533", "TF1", "7", secrets[2], url = secrets[0]), 450), Share.Seen(Item(LIVE, "5544", secrets[0], "7"), 0))
    private fun list(salt: String = "sel") = Share.entries(listOf(film, episode, addon), seen, salt)

    @Test fun ordreEtContenu() {
        assertEquals(listOf("episode", "direct", "streaming", "film", "direct"), list().map { it.genre })
        val e = list()[0].row()
        assertEquals(Share.COLUMNS.size, e.size)
        assertEquals(listOf("episode", "Série", "S2 É4", 70_000L, 3_000_000L, 500L, ""), e.drop(1))
        assertEquals("", list()[3].sub)
        assertEquals(0L, list()[1].dur)
        val many = Share.entries(List(30) { film.copy(play = film.play.copy(id = "$it")) } + episode, seen, "sel")
        assertEquals(Share.MAX, many.count { it.genre == "film" })
        assertEquals(1, many.count { it.genre == "episode" })
    }
    @Test fun aucuneAdresseNiIdentifiant() {
        val out = list().joinToString("\n") { it.row().joinToString("|") }
        for (s in listOf("http", "srv.tv", "paul", "s3cret", "CLEPRIVEE", "addon.tv", "kitsu", "4711", "8822", "5533", "5544", ".mkv", "logo")) assertFalse(s, s in out)
        list().forEach { assertTrue(it.image.isEmpty() || it.image == "content://com.seance.app.reprises/image/${it.key}") }
    }
    @Test fun appelantRefuse() {
        Share.guard(PackageManager.SIGNATURE_MATCH)
        for (m in listOf(PackageManager.SIGNATURE_NO_MATCH, PackageManager.SIGNATURE_NEITHER_SIGNED, PackageManager.SIGNATURE_FIRST_NOT_SIGNED, PackageManager.SIGNATURE_SECOND_NOT_SIGNED, PackageManager.SIGNATURE_UNKNOWN_PACKAGE))
            assertThrows(SecurityException::class.java) { Share.guard(m) }
    }
    @Test fun cles() {
        val l = list()
        l.forEach { assertSame(it, Share.find(l, it.key)) }
        assertEquals(l.map { it.key }, list().map { it.key })
        assertEquals(l.size, l.map { it.key }.toSet().size)
        assertTrue(l.map { it.key }.intersect(list("autre").map { it.key }.toSet()).isEmpty())
        for (k in listOf(null, "", "4711", "0".repeat(32), "' OR 1=1 --", l[0].key.uppercase(), l[0].key + "\n", "x".repeat(100_000))) assertNull(Share.find(l, k))
    }
}
