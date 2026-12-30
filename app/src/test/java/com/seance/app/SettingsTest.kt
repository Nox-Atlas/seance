package com.seance.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    private val old = Settings.pack(Account("http://a.example", "moi", "ancien"))
    private val new = Settings.pack(Account("http://a.example", "moi", "nouveau"))

    @Test fun unAppareilVideNeProposeRien() {
        assertTrue(Settings.records(null, 0, null, 0, "", 0).isEmpty())
        val saved = Settings.records(old, 10, "cle", 10, "fr", 10)
        assertEquals(saved, Doc.merge(Settings.records(null, 0, null, 0, "", 0), saved))
    }

    @Test fun lesAnciensIdentifiantsNEcrasentPasLesNouveaux() {
        val cloud = Settings.records(new, 200, null, 0, null, 0)
        for (at in listOf(0L, 100L)) assertEquals(new, Doc.merge(Settings.records(old, at, null, 0, null, 0), cloud).getValue(Settings.ACCOUNT).v)
    }

    @Test fun uneCleRetireeLeReste() {
        val gone = Settings.records(null, 0, null, 20, null, 0)
        assertNull(Doc.merge(Settings.records(null, 0, "cle", 10, null, 0), gone).getValue(Settings.OMDB).v)
    }

    @Test fun leCompteSeRelit() {
        assertEquals(Account("http://a.example", "moi", "nouveau"), Settings.account(new))
        assertNull(Settings.account("{}"))
        assertNull(Settings.account(null))
    }
}
