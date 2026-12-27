package com.seance.app

import org.junit.Assert.*
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.StringReader

class ParseTest {
    init { TestTexts.french() }
    private fun items(kind: Int, s: String) = buildList { Parse.items(kind, StringReader(s)) { add(it) } }
    private fun m3u(s: String) = buildList { Parse.m3u(s.reader().buffered()) { add(it) } }

    @Test fun nombresEnTexteEtChampsNuls() {
        val l = items(MOVIE, """[{"stream_id":12,"name":"Été","category_id":"4","stream_icon":null,"rating":"7.5","added":"1700000000","container_extension":"mkv","x":{"y":[1]}},{"stream_id":"13","name":null},{"name":"sans id"},null]""")
        assertEquals(1, l.size)
        assertEquals(Item(MOVIE, "12", "Été", "4", "", "mkv", rating = "7.5", added = 1700000000), l[0])
    }
    @Test fun objetIndexeALaPlaceDUneListe() = assertEquals(listOf("A", "B"), items(LIVE, """{"0":{"stream_id":1,"name":"A"},"1":{"stream_id":2,"name":"B"}}""").map { it.name })
    @Test fun listeVideOuNulle() { assertTrue(items(LIVE, "[]").isEmpty()); assertTrue(items(LIVE, "null").isEmpty()) }
    @Test fun pageHtmlRefusee() { assertThrows(Exception::class.java) { items(LIVE, "<html><body>Erreur</body></html>") } }
    @Test fun fondDeSerieEnTableau() = assertEquals("http://a/b.jpg", items(SERIES, """[{"series_id":5,"name":"S","backdrop_path":["http://a/b.jpg","http://a/c.jpg"],"releaseDate":"2021-04-02"}]""")[0].backdrop)
    @Test fun paysDesCategories() {
        val c = mapOf("AR| MBC ⁴ᴷ" to "AR", "FR - ANIME" to "FR", "PT/BR - FILMES" to "PT/BR", "ASIA| 24/7 TAMIL" to "ASIA", "FRANCE SÉRIES" to "FR", "4K افلام اجنبيه" to "AR", "NETFLIX SERIES" to "", "DISNEY+ KIDS MOVIES" to "", "HEBREW אנימציה" to "IL", "Généralistes" to "", "WWE مصارعة حرة" to "AR", "TOP MOVIES BLURAY (MULTI-SUBS)⭐" to "")
        c.forEach { (n, g) -> assertEquals(n, g, Parse.group(n)) }
        assertEquals("France", Parse.groupName("FR")); assertEquals("Arabe", Parse.groupName("AR")); assertEquals("Sans pays", Parse.groupName("")); assertEquals("EX", Parse.groupName("EX"))
    }
    @Test fun programmeRapide() {
        val x = "<?xml version=\"1.0\"?><tv><channel id=\"a&amp;b\"><display-name>A</display-name></channel>" +
            "<programme start=\"20260101203000 +0100\" stop=\"20260101213000 +0100\" channel=\"a&amp;b\" ><title lang=\"fr\">Été &amp; l&#39;hiver</title><desc>D &lt;1&gt;</desc></programme>\n" +
            "<programme start=\"20260101213000 +0100\" stop=\"20260101220000 +0100\" channel=\"z\"/>" +
            "<programme channel=\"c\" stop=\"20260101220000 +0000\" start=\"20260101210000 +0000\"><title><![CDATA[Film & co]]></title></programme><programme start=\"x\" stop=\"y\" channel=\"c\"><title>N</title></programme></tv>"
        val t = 1767295800000L
        for (size in listOf(16, 64, 1000, 1 shl 18)) {
            val l = buildList { Parse.xmltvFast(x.byteInputStream(), { _, _, _ -> true }, size) { c, g -> add(c to g) } }
            assertEquals("tampon $size", listOf("a&b" to Prog(t, t + 3600_000, "Été & l'hiver", "D <1>"), "c" to Prog(t + 5400_000, t + 9000_000, "Film & co", "")), l)
        }
    }
    @Test fun programmesSansChevauchement() = assertEquals(
        listOf(Prog(0, 10, "a", ""), Prog(10, 30, "b", ""), Prog(40, 50, "c", "")),
        Parse.tidy(listOf(Prog(10, 30, "b", ""), Prog(0, 20, "a", ""), Prog(10, 25, "b2", ""), Prog(40, 50, "c", ""), Prog(60, 60, "vide", ""))))
    @Test fun rechercheSansAccents() { assertEquals("ete a l'oeuvre", Parse.fold("Été à l'Œuvre")); assertEquals("abc 1", Parse.fold("ABC 1")) }

    @Test fun episodesEnObjetOuEnTableau() {
        val ep = """{"id":"9","episode_num":"2","title":"Deux","container_extension":"mkv","season":1},{"id":"8","episode_num":1,"title":"Un","season":1}"""
        val a = Parse.seriesInfo("""{"info":{"plot":"P","releaseDate":"2020"},"episodes":{"1":[$ep]}}""")
        val b = Parse.seriesInfo("""{"info":[],"episodes":[[$ep]]}""")
        assertEquals(listOf("8", "9"), a.episodes.map { it.id }); assertEquals(a.episodes, b.episodes)
        assertEquals("P", a.plot); assertEquals("2020", a.year)
        assertTrue(Parse.seriesInfo("""{"info":{},"episodes":[]}""").episodes.isEmpty())
    }
    @Test fun ficheFilmIncomplete() {
        assertEquals(Info(), Parse.movieInfo("""{"info":[],"movie_data":{}}"""))
        val i = Parse.movieInfo("""{"info":{"duration_secs":6840,"backdrop_path":["u"],"plot":"x","rating":0}}""")
        assertEquals("1 h 54", i.duration); assertEquals("u", i.backdrop); assertEquals("", i.rating)
    }
    @Test fun programmeEnBase64() {
        val t = java.util.Base64.getEncoder().encodeToString("Journal d'été".toByteArray())
        assertEquals(listOf(Prog(1000, 2000, "Journal d'été", "")), Parse.shortEpg("""{"epg_listings":[{"title":"$t","description":"","start_timestamp":"1","stop_timestamp":"2"}]}"""))
    }
    @Test fun programmeDansLeFuseauDuServeur() {
        fun lu(ts: Long, zone: String) = Parse.shortEpg("""{"epg_listings":[{"title":"QQ==","start":"2026-12-26 18:30:00","start_timestamp":"$ts","stop_timestamp":"${ts + 2100}"}]}""", java.time.ZoneId.of(zone)).single()
        val juste = java.time.Instant.parse("2026-12-26T17:30:00Z").epochSecond
        assertEquals(juste * 1000, lu(juste + 3600, "Europe/Amsterdam").start)
        assertEquals((juste + 2100) * 1000, lu(juste + 3600, "Europe/Amsterdam").end)
        assertEquals(juste * 1000, lu(juste, "Europe/Amsterdam").start)
    }
    @Test fun m3uVirgulesEtGuillemets() {
        val l = m3u("\uFEFF#EXTM3U url-tvg=\"http://e/x.xml\"\n#EXTINF:-1 tvg-id=\"a.fr\" tvg-name=\"Un, deux\" tvg-logo=\"http://l/1.png\" group-title=\"Info, Sport\",Un, deux \"HD\"\r\nhttp://h/1.ts\n\n#EXTINF:-1,Sans groupe\n#EXTGRP:Autre\nhttp://h/2.m3u8\n")
        assertEquals("Un, deux \"HD\"", l[0].name); assertEquals("Info, Sport", l[0].group); assertEquals("a.fr", l[0].tvgId)
        assertEquals("Autre", l[1].group); assertFalse(l[0].isVod)
    }
    @Test fun m3uAdresseDuProgramme() = assertEquals("http://e/x.xml", Parse.m3u("#EXTM3U x-tvg-url=\"http://e/x.xml,http://e/y.xml\"\n".reader().buffered()) {})
    @Test fun m3uFilmsEtEpisodes() {
        val l = m3u("#EXTM3U\n#EXTINF:-1,Le Film\nhttp://h/movie/u/p/1.mkv?x=1\n#EXTINF:-1,Ma Série S02 E05\nhttp://h/series/u/p/2.mp4\n")
        assertTrue(l[0].isVod); assertNull(l[0].episode); assertEquals("mkv", l[0].ext)
        assertEquals(Triple("Ma Série", 2, 5), l[1].episode)
    }
    @Test fun pageHtmlAuLieuDuM3u() { assertThrows(java.io.IOException::class.java) { m3u("<!doctype html>\n<html>") } }
    @Test fun xmltv() {
        assertEquals(1735241400000, Parse.xmltvTime("20241226203000 +0100")); assertEquals(1735241400000, Parse.xmltvTime("20241226193000")); assertNull(Parse.xmltvTime("n/a"))
        val p = KXmlParser().apply { setInput(StringReader("""<tv><programme start="20241226203000 +0100" stop="20241226213000 +0100" channel="a"><title lang="fr">T &amp; C</title><desc>D</desc></programme></tv>""")) }
        val out = ArrayList<Pair<String, Prog>>(); Parse.xmltv(p) { c, g -> out += c to g }
        assertEquals(listOf("a" to Prog(1735241400000, 1735245000000, "T & C", "D")), out)
    }

    @Test fun motsEntiers() {
        org.junit.Assert.assertTrue(Parse.whole("AR: beIN SPORTS 1", "bein"))
        org.junit.Assert.assertTrue(Parse.whole("Les Évadés", "evades"))
        org.junit.Assert.assertFalse(Parse.whole("AL: Being Flynn (2012)", "bein"))
    }

    @Test fun themesDuDirect() = mapOf(
        "AR| BEIN SPORTS ⁸ᴷ ᴴᴰ⚽" to R.string.th_sport, "AR| NEWS الأخبار" to R.string.th_news, "AR| KIDS أطفال" to R.string.th_kids, "FR| MUSIQUE ᴴᴰ/ᴿᴬᵂ" to R.string.th_music, "AR| HBO ▶" to R.string.th_cinema,
        "FR| 24/7 BEIN CINEMA ᴿᴬᵂ" to R.string.th_cinema, "FR| CINÉMA PPV" to R.string.th_cinema, "AR| QURAN KAREEM ☾" to R.string.th_faith, "AR| DOCUMENTARY وثائقي" to R.string.th_doc, "AR| ROTANA & ART روتانا" to R.string.th_general, "AR| MBC ⁴ᴷ" to R.string.th_general,
        "FR| L'ÉQUIPE LIVE" to R.string.th_sport,
    ).forEach { (n, t) -> assertEquals(n, t, Parse.theme(n)) }
    @Test fun nomSansPays() { assertEquals("MBC ⁴ᴷ", Parse.short("AR| MBC ⁴ᴷ")); assertEquals("NETFLIX FILMS", Parse.short("FR - NETFLIX FILMS")); assertEquals("NETFLIX SERIES", Parse.short("NETFLIX SERIES")) }
    @Test fun plateformesDeLAccueil() {
        fun p(rx: String, lang: String, vararg n: String) = Parse.platform(n.map { Cat(it, it) }, Regex(rx), lang).map { it.id }
        val l = arrayOf("NETFLIX MOVIES", "NETFLIX KIDS MOVIES", "NETFLIX ANIME MOVIES", "FR - NETFLIX FILMS", "DE - NETFLIX FILME", "افلام مصرية")
        assertEquals(listOf("NETFLIX MOVIES", "FR - NETFLIX FILMS"), p("netflix", "FR", *l)); assertEquals(listOf("NETFLIX MOVIES"), p("netflix", "AR", *l))
        assertEquals(listOf("مسلسلات شاهد الأصلية"), p("shahid|شاهد", "FR", "مسلسلات شاهد الأصلية", "مسلسلات مصرية"))
        assertEquals(listOf("DE - NETFLIX FILME"), p("netflix", "FR", "DE - NETFLIX FILME")); assertEquals(listOf("DISNEY+ KIDS MOVIES"), p("disney", "FR", "DISNEY+ KIDS MOVIES")); assertEquals(emptyList<String>(), p("disney", "FR", *l))
    }
    @Test fun paysDuDirect() {
        val c = listOf("AR| MBC", "AR| NEWS", "FR| SPORT", "BE| RTBF", "GLOBAL").map { Cat(it, it) }
        assertEquals(listOf(null, "FR", "AR", "BE", ""), zones(c, listOf("FR| SPORT", "disparue", "AR| MBC")).map { it.code })
        assertEquals(listOf(null, "AR", "FR", "BE", ""), zones(c, listOf("AR| NEWS"), "FR").map { it.code })
        assertEquals(listOf("", FAV, "FR| SPORT"), zones(c, listOf("FR| SPORT"))[0].parts[0].second.map { it.id })
    }
}
