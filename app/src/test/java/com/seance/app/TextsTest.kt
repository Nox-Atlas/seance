package com.seance.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Locale

/** Lit les textes dans les fichiers XML, faute de ressources Android dans les tests. */
object TestTexts {
    private val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    fun load(dir: String): Map<String, String> = Regex("<string name=\"(\\w+)\">(.*?)</string>").findAll(File("src/main/res/$dir/textes.xml").readText())
        .associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'").replace("\\\"", "\"").replace("&lt;", "<").replace("&amp;", "&") }
    fun use(dir: String, l: Locale) { val m = load(dir); Locale.setDefault(l); Texts.source = { m.getValue(names.getValue(it)) } }
    fun french() = use("values-fr", Locale.FRANCE)
}

class TextsTest {
    @org.junit.After fun reset() = TestTexts.french()
    private val all = listOf("values", "values-fr", "values-ar").associateWith(TestTexts::load)

    @Test fun troisLanguesCompletes() {
        val en = all.getValue("values")
        val marks = Regex("%\\d\\\$s|%.")
        all.forEach { (dir, m) ->
            assertEquals(dir, en.keys, m.keys)
            m.forEach { (k, v) -> assertTrue("$dir/$k vide", v.isNotBlank()); assertEquals("$dir/$k", marks.findAll(en.getValue(k)).map { it.value }.toSet(), marks.findAll(v).map { it.value }.toSet()) }
        }
    }
    /** [tr] insère chaque valeur comme du texte : un « %d » ferme l'application à l'affichage. */
    @Test fun valeursInsereesCommeTexte() = all.forEach { (dir, m) ->
        m.forEach { (k, v) -> assertFalse("$dir/$k", Regex("%(\\d\\\$)?[dfx]").containsMatchIn(v)) }
    }
    @Test fun toutVoirAvecUnNombre() {
        listOf("values" to Locale.UK, "values-fr" to Locale.FRANCE, "values-ar" to Locale.forLanguageTag("ar-EG"))
            .forEach { (dir, l) -> TestTexts.use(dir, l); assertTrue(dir, "12" in tr(R.string.see_all_n, 12)) }
    }
    @Test fun arabeEcritEnArabe() = all.getValue("values-ar").forEach { (k, v) -> if (k !in setOf("titled", "pair")) assertTrue(k, v.any { it in '\u0600'..'\u06FF' }) }
    @Test fun episodeTraduitSansChangerLaDonnee() {
        val p = Play(EPISODE, "1", "T", "S2 É10")
        TestTexts.french(); assertEquals("S2 É10", p.label)
        TestTexts.use("values", Locale.UK); assertEquals("S2 E10", p.label); assertEquals("1 h 05 min", Parse.minutes(65)); assertEquals("Germany", Parse.groupName("DE"))
        TestTexts.use("values-ar", Locale.forLanguageTag("ar-EG")); assertEquals("م\u20682\u2069 ح\u206810\u2069", p.label)
        assertEquals("ar", Locale.getDefault().language); assertEquals("متنوع", Cat(MISC, MISC).label); assertEquals("Sport", Cat("1", "Sport").label); assertTrue(episodeTitle("Épisode 3").startsWith("الحلقة")); assertEquals("Pilote", episodeTitle("Pilote"))
        assertEquals("S2 É10", p.sub); assertEquals("Hors série", p.copy(sub = "Hors série").label)
    }
    @Test fun chiffresLatinsEnArabe() {
        TestTexts.use("values-ar", Locale.forLanguageTag("ar-EG"))
        listOf(Texts.count(12345), Texts.day(0), Texts.time(0), Parse.minutes(125)).forEach { s -> assertTrue(s, s.none { it in '\u0660'..'\u0669' }) }
    }
}
