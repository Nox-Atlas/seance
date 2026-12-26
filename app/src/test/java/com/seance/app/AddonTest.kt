package com.seance.app

import org.junit.Assert.*
import org.junit.Test

class AddonTest {
    init { TestTexts.french() }
    private val base = "https://a.b/cle"
    @Test fun liensColles() {
        listOf("stremio://a.b/cle/manifest.json", " https://a.b/cle/manifest.json ", "a.b/cle/", "https://a.b/cle/configure", "https://a.b/cle/manifest.json?x=1").forEach { assertEquals(it, base, Proto.base(it)) }
        assertEquals("http://192.168.1.5:7000", Proto.base("http://192.168.1.5:7000/manifest.json"))
        listOf("", "bonjour", "ftp://a.b/manifest.json", "magnet:?xt=1", "deux mots.fr").forEach { assertNull(it, Proto.base(it)) }
    }
    @Test fun adresses() {
        assertEquals("$base/stream/series/tt1%3A1%3A2.json", Proto.url(base, "stream", "series", "tt1:1:2"))
        assertEquals("$base/catalog/movie/top/search=l%27%C3%A9t%C3%A9%20%26%20nous&skip=100.json", Proto.url(base, "catalog", "movie", "top", listOf("search" to "l'été & nous", "skip" to "100")))
    }
    @Test fun manifesteEtFiltres() {
        val a = Proto.manifest(base, """{"id":"x","name":"X","types":["movie","series"],"idPrefixes":["tt"],"resources":["meta",{"name":"stream","types":["movie"],"idPrefixes":["yt:"]},{"name":"subtitles","types":["series"]}],
            "catalogs":[{"type":"movie","id":"top","name":"Top","extra":[{"name":"search"},{"name":"genre","options":["A","B"]}]},{"type":"movie","id":"s","name":"S","extra":[{"name":"search","isRequired":true}]},{"type":"movie","id":"g","name":"G","extra":[{"name":"genre","isRequired":true,"options":["Z"]}]},{"type":"series","id":"vieux","extraSupported":["search"],"extraRequired":["search"]},{"id":"casse"}],"behaviorHints":{"p2p":true}}""")
        assertTrue(a.serves("meta", "series", "tt1")); assertFalse(a.serves("meta", "series", "kitsu:1"))
        assertTrue(a.serves("stream", "movie", "yt:1")); assertFalse(a.serves("stream", "movie", "tt1")); assertFalse(a.serves("stream", "series", "yt:1"))
        assertTrue(a.serves("subtitles", "series", "nimporte"))
        assertEquals(listOf("top", "g"), a.catalogs.filter { it.browsable }.map { it.id })
        assertEquals(listOf("top", "s", "vieux"), a.catalogs.filter { it.searchable }.map { it.id })
        assertEquals("Z", a.catalogs[2].firstGenre); assertNull(a.catalogs[0].firstGenre); assertTrue(a.p2p)
        assertThrows(Exception::class.java) { Proto.manifest(base, "<html>") }
        assertThrows(Exception::class.java) { Proto.manifest(base, """{"name":"sans ressources"}""") }
    }
    @Test fun sources() {
        val l = Proto.streams("""{"streams":[{"url":"https://v/1.mp4","name":"HD","title":"vieux","behaviorHints":{"bingeGroup":"g","filename":"f.mkv","videoSize":5000000000,"proxyHeaders":{"request":{"Referer":"https://r","X":"a\nb"}}},"subtitles":[{"id":"1","url":"https://s/1.srt","lang":"fre"},{"id":"2","url":"http://127.0.0.1:11470/x","lang":"fre"}]},
            {"infoHash":"abc","name":"T"},{"ytId":"9bZ"},{"externalUrl":"https://e"},{"externalUrl":"stremio:///x"},{"externalUrl":"intent://x"},{"url":"rtmp://x"},{"url":"file:///etc/x"},{},null]}""", "A")
        assertEquals(4, l.size)
        assertEquals("vieux", l[0].about); assertEquals(5000000000, l[0].size); assertEquals(mapOf("Referer" to "https://r"), l[0].headers); assertEquals(1, l[0].subs.size)
        assertTrue(l[1].torrent); assertEquals("https://www.youtube.com/watch?v=9bZ", l[2].outside); assertEquals("https://e", l[3].outside)
        assertTrue(Proto.streams("{}", "A").isEmpty())
    }
    @Test fun episodeSuivant() {
        fun s(a: String, n: String, u: String, g: String = "") = Stream(a, n, "", u, binge = g)
        val l = listOf(Stream("A", "T", "", torrent = true), s("B", "HD", "u1"), s("A", "SD", "u2"), s("A", "HD", "u3"), s("A", "4K", "u4", "g"))
        assertEquals("u4", Proto.follow(l, s("A", "HD", "x", "g"))?.url); assertEquals("u3", Proto.follow(l, s("A", "HD", "x"))?.url)
        assertEquals("u2", Proto.follow(l, s("A", "?", "x"))?.url); assertEquals("u1", Proto.follow(l, s("Z", "?", "x"))?.url); assertNull(Proto.follow(l.take(1), null))
    }
    @Test fun fiche() {
        val m = Proto.oneMeta("""{"meta":{"id":"tt1","type":"series","name":"S","poster":"https://p","genres":["A","B"],"cast":null,"videos":[{"id":"tt1:0:1","season":0,"episode":1,"title":"Bonus"},{"id":"tt1:2:1","season":2,"number":1,"name":"Deux","released":"2020-01-01T00:00:00.000Z"},{"id":"tt1:1:1","season":1,"episode":1},{"id":"tt1:3:1","season":3,"episode":1,"released":"2999-01-01T00:00:00.000Z"}]}}""", "A")!!
        assertEquals(listOf("S1 É1", "S2 É1", "S0 É1"), Proto.plays(m).map { it.sub }); assertEquals("Deux", m.videos[1].title); assertEquals("@series/tt1", Proto.plays(m)[0].series)
        val f = Proto.plays(Meta("movie", "tt2", "F", year = "2001")).single(); assertEquals("tt2", f.id); assertEquals("movie", f.ext); assertEquals("", f.url)
    }
    @Test fun sousTitres() {
        val l = (1..9).map { Subs("u$it", "eng", "") } + Subs("v", "fre", "") + (1..30).map { Subs("w$it", "l$it", "") }
        val r = Proto.pick(l, listOf("fre", "eng")); assertEquals(listOf("v", "u1", "u2", "u3"), r.take(4).map { it.url }); assertEquals(12, r.size)
    }

    // Synchronisation
    private fun r(at: Long, v: String? = "1") = Rec(at, v)
    @Test fun addonAjouteSurLaTabletteArriveSurLaTele() {
        val tab = Doc(mapOf("a:x" to r(10)), mapOf("h" to mapOf("f:1:5" to r(3)))); val tv = Doc(mapOf("w:y" to r(4)), mapOf("h" to mapOf("f:1:6" to r(8))))
        val cloud = Doc.merge(tab, Doc()); val all = Doc.merge(tv, Doc.parse(cloud.json()))
        assertEquals(setOf("a:x"), Doc.missing(tv.common, all.common).keys); assertEquals(setOf("f:1:5"), Doc.missing(tv.accounts["h"]!!, all.accounts["h"]!!).keys)
        assertTrue(Doc.merge(tab, all).same(all)); assertFalse(all.same(cloud))
    }
    @Test fun suppressionPuisRetour() {
        val on = mapOf("a:x" to r(10)); val off = mapOf("a:x" to r(20, null))
        assertNull(Doc.merge(on, off).getValue("a:x").v); assertNull(Doc.merge(off, on).getValue("a:x").v); assertEquals("1", Doc.merge(off, mapOf("a:x" to r(30))).getValue("a:x").v)
        assertNull(Doc.parse(Doc(off).json()).common.getValue("a:x").v)
    }
    @Test fun ordreSansImportanceAMemeHeure() { val a = mapOf("p:4:z" to r(5, "a")); val b = mapOf("p:4:z" to r(5, "b")); assertEquals(Doc.merge(a, b), Doc.merge(b, a)) }
    @Test fun reprisesPlafonneesSansBoucle() {
        val a = Doc((1..2000).associate { "p:4:$it" to r(it.toLong()) }); val c = Doc.merge(a, Doc())
        assertEquals(1500, c.common.size); assertTrue("p:4:2000" in c.common); assertTrue(Doc.merge(a, c).same(c)); assertTrue(Doc.missing(a.common, c.common).isEmpty())
    }
    @Test fun comptesSepares() {
        val x = Doc(emptyMap(), mapOf("h1" to mapOf("f:1:5" to r(1)))); val y = Doc(emptyMap(), mapOf("h2" to mapOf("f:1:5" to r(9, null))))
        assertEquals("1", Doc.merge(x, y).accounts["h1"]!!.getValue("f:1:5").v)
        assertTrue(Doc.shared("n:@series/tt1/S1")); assertFalse(Doc.shared("n:123/S1")); assertFalse(Doc.shared("p:3:7")); assertTrue(Doc.shared("p:4:tt1"))
    }
    @Test fun documentIllisibleOuPlusRecent() { assertThrows(Exception::class.java) { Doc.parse("") }; assertThrows(UserError::class.java) { Doc.parse("""{"v":2}""") } }

    @Test fun torrentsSignales() {
        fun a(d: String) = Proto.manifest("https://x.fr", """{"id":"i","name":"N","description":"$d","resources":["stream"],"types":["movie"]}""").p2p
        assertTrue(a("Provides torrent streams"))
        assertFalse(a("Films libres"))
    }
}
