package com.seance.app

import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.*
import org.junit.Test

class RelayTest {
    /** Serveur simulé : chaque connexion a sa vitesse en octets par milliseconde ; 0 ne répond jamais. */
    private class Net(val size: Int, vararg val speeds: Int) {
        var clock = 0L; var opened = mutableListOf<Long>(); var pos = 0L; var up = false; var refuse = 0
        val speed get() = speeds[(opened.size - 1).coerceAtMost(speeds.lastIndex)]
        fun open(at: Long) { check(!up) { "deux connexions" }; if (refuse > 0) { refuse--; throw IOException("occupé") }; opened += at; pos = at; up = true }
        fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= size) return -1
            if (speed == 0) { clock += 8000; throw IOException(SocketTimeoutException()) }
            val n = minOf(len, 1000, (size - pos).toInt()); clock += maxOf(1, n / speed)
            for (i in 0 until n) b[off + i] = ((pos + i) * 31 % 251).toByte()
            pos += n; return n
        }
        fun relay() = Relay(::open, ::read, { up = false }, { clock }, { clock += it }).also { open(0) }
        fun all(r: Relay, pause: Long = 0): ByteArray { val o = java.io.ByteArrayOutputStream(); val b = ByteArray(1000); while (true) { val n = r.next(b, 0, 1000); if (n < 0) return o.toByteArray(); o.write(b, 0, n); clock += pause } }
        val whole get() = ByteArray(size) { (it * 31L % 251).toByte() }
    }

    @Test fun lenteRemplaceeAuMemeOctet() {
        val n = Net(3_000_000, 20, 20, 4000)
        assertArrayEquals(n.whole, n.all(n.relay()))
        assertEquals(3, n.opened.size)
        assertTrue(n.opened[1] in 1..60_000 && n.opened[2] > n.opened[1])
        assertTrue("${n.clock} ms", n.clock < 8000)
    }
    @Test fun rapideGardee() {
        val n = Net(3_000_000, 500)
        assertArrayEquals(n.whole, n.all(n.relay())); assertEquals(1, n.opened.size)
    }
    @Test fun avanceSuffisanteNonComptee() {
        val n = Net(500_000, 1000)
        assertArrayEquals(n.whole, n.all(n.relay(), 500)); assertEquals(1, n.opened.size)
    }
    @Test fun muetteRemplacee() {
        val n = Net(500_000, 0, 1000)
        assertArrayEquals(n.whole, n.all(n.relay())); assertEquals(listOf(0L, 0L), n.opened)
    }
    @Test fun refusPassager() {
        val n = Net(500_000, 20, 1000); val r = n.relay(); n.refuse = 2
        assertArrayEquals(n.whole, n.all(r)); assertEquals(2, n.opened.size)
    }
    @Test fun ligneTropLenteFinitQuandMeme() {
        val n = Net(1_000_000, 20)
        assertArrayEquals(n.whole, n.all(n.relay())); assertEquals(1 + Relay.MAX, n.opened.size)
    }
    @Test fun autreErreurTransmise() {
        val r = Relay({}, { _, _, _ -> throw IOException("coupure") }, {}, { 0 })
        try { r.next(ByteArray(1), 0, 1); fail() } catch (e: IOException) { assertEquals("coupure", e.message) }
    }
}
