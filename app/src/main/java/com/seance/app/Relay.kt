package com.seance.app

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Lecture d'un fichier par une connexion que l'on remplace quand elle traîne.
 * Certains serveurs servent une connexion à 20 Ko/s et la suivante à pleine vitesse : on reprend alors au même octet.
 * Seul le temps passé à attendre des données compte, pas celui où le lecteur a assez d'avance.
 */
class Relay(private val open: (Long) -> Unit, private val read: (ByteArray, Int, Int) -> Int, private val close: () -> Unit, private val now: () -> Long, private val sleep: (Long) -> Unit = Thread::sleep) {
    var done = 0L; private set
    /** Connexions remplacées depuis la dernière période à bonne vitesse. */
    var swaps = 0; private set
    private var waited = 0L
    private var got = 0L

    fun next(b: ByteArray, off: Int, len: Int): Int {
        while (true) {
            val t = now()
            val n = try { read(b, off, len) } catch (e: IOException) {
                if (e !is SocketTimeoutException && e.cause !is SocketTimeoutException || swaps >= MAX) throw e
                swap(); continue
            }
            if (n < 0) return n
            done += n; got += n; waited += now() - t
            if (waited >= SPAN) {
                val slow = got * 1000 / waited < SLOW
                waited = 0; got = 0
                if (!slow) swaps = 0 else if (swaps < MAX) swap()
            }
            return n
        }
    }

    private fun swap() {
        while (true) {
            swaps++; waited = 0; got = 0
            runCatching(close)
            try { return open(done) } catch (e: IOException) {
                // Le serveur peut mettre un instant à libérer l'unique lecture autorisée.
                if (swaps >= MAX || Thread.currentThread().isInterrupted) throw e
                sleep(500)
            }
        }
    }

    companion object {
        const val SPAN = 2000L
        const val SLOW = 100 * 1024L
        const val MAX = 8
    }
}

/** Branche [Relay] sur le lecteur, pour les fichiers que le serveur sait reprendre en cours. */
@OptIn(UnstableApi::class)
class SteadySource(private val web: DataSource) : DataSource {
    private var relay: Relay? = null
    override fun addTransferListener(l: TransferListener) = web.addTransferListener(l)
    override fun open(spec: DataSpec): Long {
        relay = null
        val n = web.open(spec)
        val h = web.responseHeaders
        fun has(k: String, v: String) = h.entries.any { it.key.equals(k, true) && it.value.any { x -> x.startsWith(v, true) } }
        if (n != C.LENGTH_UNSET.toLong() && (has("Content-Range", "bytes") || has("Accept-Ranges", "bytes")))
            relay = Relay({ from -> Log.i("SeanceVideo", "connexion lente, remplacée"); web.open(spec.subrange(from)) }, web::read, web::close, android.os.SystemClock::elapsedRealtime)
        return n
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int = relay?.takeIf { len > 0 }?.next(b, off, len) ?: web.read(b, off, len)
    override fun getUri(): Uri? = web.uri
    override fun getResponseHeaders(): Map<String, List<String>> = web.responseHeaders
    override fun close() { relay = null; web.close() }
}
