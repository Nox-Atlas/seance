package com.seance.app

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w960dp-h540dp-land-xhdpi")
class RowTest {
    @get:Rule val rule = createComposeRule()

    /** Plantage relevé sur la télé : la carte retenue par la rangée disparaît, puis le focus y revient. */
    @Test fun la_carte_ciblee_peut_disparaitre_de_la_rangee() {
        var list by mutableStateOf((1..30).toList())
        val card = FocusRequester(); val below = FocusRequester()
        var focus: FocusManager? = null
        rule.setContent {
            focus = LocalFocusManager.current
            CompositionLocalProvider(LocalTv provides false) {
                Column {
                    ShelfRow(12.dp, null) { items(list, { it }) { n -> Box(Modifier.size(100.dp).then(if (n == 2) Modifier.focusRequester(card) else Modifier).focusable()) } }
                    Box(Modifier.size(100.dp).focusRequester(below).focusable())
                }
            }
        }
        rule.runOnIdle { card.requestFocus() }
        rule.runOnIdle { below.requestFocus() }
        rule.runOnIdle { list = list - 2 }
        rule.runOnIdle { focus!!.moveFocus(FocusDirection.Up) }
        rule.runOnIdle { below.requestFocus() }
        rule.runOnIdle { list = emptyList() }
        rule.waitForIdle()
    }
}
