package com.seance.app

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

object Texts {
    /** Remplacé dans les tests, qui n'ont pas de ressources Android. */
    var source: (Int) -> String = { Repo.res().getString(it) }
    val rtl get() = Locale.getDefault().language == "ar"
    /** Langue de l'app avec les chiffres 0 à 9, comme dans les noms et les horaires des fournisseurs. */
    val locale: Locale get() = Locale.getDefault().let { if (rtl) Locale.forLanguageTag(it.toLanguageTag().substringBefore("-u-") + "-u-nu-latn") else it }

    fun count(n: Int): String = NumberFormat.getIntegerInstance(locale).format(n)
    fun time(t: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(t))
    fun day(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, locale).format(Date(t))

    /** Choix de la langue dans l'app : Android 13 ou plus récent. Avant, Séance suit l'appareil. */
    val selectable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    fun chosen(c: Context): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) c.getSystemService(LocaleManager::class.java).applicationLocales.let { if (it.isEmpty) "" else it[0].language } else ""
    fun choose(c: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) c.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
    }
}

/** Texte dans la langue de l'app. En arabe, chaque valeur insérée est isolée pour garder son propre sens de lecture. */
fun tr(@StringRes id: Int, vararg a: Any): String {
    val s = Texts.source(id)
    if (a.isEmpty()) return s
    val rtl = Texts.rtl
    return s.format(Locale.ROOT, *Array<Any>(a.size) { if (rtl) "\u2068${a[it]}\u2069" else a[it].toString() })
}

private val SE = Regex("^S(\\d+) É(\\d+)$")
/** « S1 É9 » est la forme enregistrée et synchronisée ; seul son affichage change de langue. */
val Play.label: String get() = SE.find(sub)?.let { tr(R.string.season_episode, it.groupValues[1], it.groupValues[2]) } ?: sub

/** Touches qui avancent et reculent dans le sens de lecture : inversées en arabe. */
@Composable fun keyAhead() = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
@Composable fun keyBehind() = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionRight else Key.DirectionLeft
