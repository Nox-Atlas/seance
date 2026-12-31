package com.seance.app

import android.content.pm.PackageManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class ShakeTest {
    @get:Rule val rule = createComposeRule()

    /** Sur la télé, passer d'une affiche à sa voisine ne doit pas faire bouger la page de haut en bas. */
    @Test fun la_page_ne_tremble_pas_de_gauche_a_droite() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        var focus: FocusManager? = null
        lateinit var grid: LazyGridState
        val first = FocusRequester()
        rule.setContent {
            focus = LocalFocusManager.current
            grid = rememberLazyGridState()
            CompositionLocalProvider(LocalTv provides true, LocalEntry provides remember { Entry(Screen.Root(Tab.Movies), 0) }) {
                Column(Modifier.fillMaxSize().padding(top = 56.dp)) {
                    Box(Modifier.size(100.dp, 44.dp).focusRequester(first)) { Chip("Tous", true, "c:all") {} }
                    LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), grid, PaddingValues(40.dp, 10.dp, 40.dp, 40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        listOf("favs", "new", "best").forEach { tag ->
                            item(tag, { GridItemSpan(maxLineSpan) }) {
                                Column {
                                    T(tag, 15.sp, lines = 1)
                                    SafeRow(contentPadding = PaddingValues(4.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        items(24) { k -> Poster(null, "$tag:$k", Modifier.width(112.dp)) {} }
                                    }
                                }
                            }
                        }
                        items(60) { k -> Poster(null, "g:$k", Modifier.fillMaxWidth()) {} }
                    }
                }
            }
        }
        rule.runOnIdle { first.requestFocus() }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        fun pos() = grid.firstVisibleItemIndex * 100_000 + grid.firstVisibleItemScrollOffset
        fun move(dir: FocusDirection): List<Int> {
            rule.runOnUiThread { focus!!.moveFocus(dir) }
            return listOf(pos()) + List(30) { rule.mainClock.advanceTimeByFrame(); rule.waitForIdle(); pos() }
        }
        // Jusqu'à la grille « Tout », sous les rangées.
        repeat(7) { move(FocusDirection.Down) }
        Assert.assertTrue("la grille n'a pas défilé", pos() > 0)
        move(FocusDirection.Right)
        listOf(FocusDirection.Right, FocusDirection.Right, FocusDirection.Left).forEach { dir ->
            val seen = move(dir)
            Assert.assertEquals("la page a bougé sur $dir : ${seen.distinct()}", 1, seen.distinct().size)
        }
    }
}
