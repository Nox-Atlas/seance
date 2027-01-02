package com.seance.app

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ResumeTest {
    /** Dès 90 % le titre est terminé ; sa position reste enregistrée. */
    @Test fun un_titre_vu_a_90_pour_cent_quitte_reprendre() {
        val db = Db(ApplicationProvider.getApplicationContext())
        db.saveProgress(Play(MOVIE, "presque", "a"), 89 * 60_000L, 100 * 60_000L)
        db.saveProgress(Play(MOVIE, "fini", "b"), 91 * 60_000L, 100 * 60_000L)
        assertEquals(listOf("presque"), db.resumes().map { it.play.id })
        assertEquals(91 * 60_000L, db.progress(MOVIE, "fini")?.pos)
    }
}
