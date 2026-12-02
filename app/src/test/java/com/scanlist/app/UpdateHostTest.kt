package com.scanlist.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import com.scanlist.app.ui.common.LocalSnackbarHostState
import com.scanlist.app.ui.update.UpdateHost
import com.scanlist.app.ui.update.UpdateUiState
import com.scanlist.app.ui.update.UpdateViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * « A chaque ouverture » (decision 41), vu depuis l'ecran : la vraie fenetre de mise a
 * jour et son vrai ViewModel, dans une activite que le test quitte puis retrouve comme
 * le fait l'utilisateur qui passe a une autre application. Seul GitHub est remplace.
 *
 * [UpdateViewModelTest] dit ce que fait une ouverture ; ce test-ci dit que l'ouverture
 * et le retour sont bien branches dessus.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateHostTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun texte(id: Int) = compose.activity.getString(id)

    private fun monter(github: FakeUpdateSource, surUnOnglet: Boolean = true): UpdateViewModel {
        val viewModel = UpdateViewModel(github)
        compose.setContent {
            CompositionLocalProvider(LocalSnackbarHostState provides remember { SnackbarHostState() }) {
                UpdateHost(viewModel = viewModel, promptAllowed = surUnOnglet)
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    /** L'utilisateur passe a une autre application, puis revient dans celle-ci. */
    private fun quitterPuisRevenir() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun `l'ouverture de l'application interroge GitHub`() {
        val github = FakeUpdateSource()

        monter(github)

        assertEquals(1, github.checks)
    }

    @Test
    fun `chaque retour dans l'application interroge GitHub`() {
        val github = FakeUpdateSource()
        monter(github)

        quitterPuisRevenir()
        quitterPuisRevenir()

        assertEquals(3, github.checks)
    }

    @Test
    fun `une version publiee pendant qu'on etait ailleurs est proposee au retour`() {
        val github = FakeUpdateSource()
        monter(github)
        compose.onNodeWithText(texte(R.string.update_available_title)).assertDoesNotExist()

        github.answer = FakeUpdateSource.available("1.16")
        quitterPuisRevenir()

        compose.onNodeWithText(texte(R.string.update_available_title)).assertIsDisplayed()
    }

    @Test
    fun `apres Plus tard, la fenetre revient au retour dans l'application`() {
        monter(FakeUpdateSource(FakeUpdateSource.available("1.16")))
        compose.onNodeWithText(texte(R.string.update_available_title)).assertIsDisplayed()

        compose.onNodeWithText(texte(R.string.update_action_later)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(texte(R.string.update_available_title)).assertDoesNotExist()
        quitterPuisRevenir()

        compose.onNodeWithText(texte(R.string.update_available_title)).assertIsDisplayed()
    }

    @Test
    fun `apres Plus tard, rien ne revient tant qu'on reste dans l'application`() {
        val github = FakeUpdateSource(FakeUpdateSource.available("1.16"))
        monter(github)

        compose.onNodeWithText(texte(R.string.update_action_later)).performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(60_000)

        compose.onNodeWithText(texte(R.string.update_available_title)).assertDoesNotExist()
        assertEquals(1, github.checks)
    }

    @Test
    fun `hors des trois onglets, la mise a jour trouvee attend sans rien afficher`() {
        val viewModel = monter(FakeUpdateSource(FakeUpdateSource.available("1.16")), surUnOnglet = false)

        quitterPuisRevenir()

        compose.onNodeWithText(texte(R.string.update_available_title)).assertDoesNotExist()
        assertTrue(viewModel.state.value is UpdateUiState.Available)
    }
}
