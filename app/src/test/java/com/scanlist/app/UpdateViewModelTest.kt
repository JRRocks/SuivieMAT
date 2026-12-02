package com.scanlist.app

import com.scanlist.app.ui.update.UpdateUiState
import com.scanlist.app.ui.update.UpdateViewModel
import com.scanlist.app.update.UpdateCheck
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Quand l'application cherche sa mise a jour (decision 41) : a chaque ouverture et a
 * chaque retour, sans delai, et « Plus tard » ne vaut que jusqu'au retour suivant.
 *
 * Le vrai ViewModel, devant un GitHub de test qui compte les questions qu'on lui pose.
 * Le fil principal est remplace par un fil qui execute tout de suite : chaque appel a
 * fini son travail quand il rend la main, sauf si le test tient la reponse en attente.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateViewModelTest {

    @Before
    fun fil() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun rendreLeFil() = Dispatchers.resetMain()

    private fun proposee(vm: UpdateViewModel) = vm.state.value as? UpdateUiState.Available

    @Test
    fun `chaque ouverture interroge GitHub, sans attendre`() {
        val github = FakeUpdateSource()
        val vm = UpdateViewModel(github)

        vm.onAppOpened()
        vm.onAppOpened()
        vm.onAppOpened()

        assertEquals(3, github.checks)
    }

    @Test
    fun `une version plus recente est proposee des l'ouverture`() {
        val vm = UpdateViewModel(FakeUpdateSource(FakeUpdateSource.available("1.16")))

        vm.onAppOpened()

        assertEquals(UpdateUiState.Available(version = "1.16", megabytes = 20), vm.state.value)
    }

    @Test
    fun `une version publiee entre deux ouvertures est proposee au retour`() {
        val github = FakeUpdateSource()
        val vm = UpdateViewModel(github)
        vm.onAppOpened()
        assertEquals("temoin : rien a proposer tant que rien n'est publie", UpdateUiState.Idle, vm.state.value)

        github.answer = FakeUpdateSource.available("1.16")
        vm.onAppOpened()

        assertEquals("1.16", proposee(vm)?.version)
    }

    @Test
    fun `apres Plus tard, la meme version est reproposee au retour suivant`() {
        val vm = UpdateViewModel(FakeUpdateSource(FakeUpdateSource.available("1.16")))
        vm.onAppOpened()

        vm.dismiss()
        assertEquals("temoin : Plus tard referme la fenetre", UpdateUiState.Idle, vm.state.value)
        vm.onAppOpened()

        assertEquals("1.16", proposee(vm)?.version)
    }

    @Test
    fun `aucune recherche ne part tant que la mise a jour est proposee`() {
        val github = FakeUpdateSource(FakeUpdateSource.available())
        val vm = UpdateViewModel(github)
        vm.onAppOpened()

        vm.onAppOpened()

        assertEquals(1, github.checks)
    }

    @Test
    fun `aucune recherche ne part pendant un telechargement`() {
        val github = FakeUpdateSource(FakeUpdateSource.available())
        github.downloadGate = CompletableDeferred()
        val vm = UpdateViewModel(github)
        vm.onAppOpened()
        vm.download()
        assertTrue("temoin : le telechargement est en cours", vm.state.value is UpdateUiState.Downloading)

        vm.onAppOpened()

        assertEquals(1, github.checks)
        assertTrue(vm.state.value is UpdateUiState.Downloading)
    }

    @Test
    fun `deux retours coup sur coup ne font qu'une recherche`() {
        val github = FakeUpdateSource()
        github.checkGate = CompletableDeferred()
        val vm = UpdateViewModel(github)

        vm.onAppOpened()
        vm.onAppOpened()

        assertEquals(1, github.checks)
        // La premiere terminee, le retour suivant cherche de nouveau.
        github.checkGate!!.complete(Unit)
        github.checkGate = null
        vm.onAppOpened()
        assertEquals(2, github.checks)
    }

    @Test
    fun `hors connexion, l'ouverture ne dit rien`() {
        val vm = UpdateViewModel(FakeUpdateSource(UpdateCheck.Unreachable))

        vm.onAppOpened()

        assertEquals(UpdateUiState.Idle, vm.state.value)
        assertNull(vm.notice.value)
    }

    @Test
    fun `a jour, l'ouverture ne dit rien`() {
        val vm = UpdateViewModel(FakeUpdateSource())

        vm.onAppOpened()

        assertEquals(UpdateUiState.Idle, vm.state.value)
        assertNull(vm.notice.value)
    }

    @Test
    fun `la recherche demandee, elle, repond toujours`() {
        val vm = UpdateViewModel(FakeUpdateSource())

        vm.checkNow()

        assertEquals(R.string.update_up_to_date, vm.notice.value?.message)
    }

    @Test
    fun `hors connexion, la recherche demandee le dit`() {
        val vm = UpdateViewModel(FakeUpdateSource(UpdateCheck.Unreachable))

        vm.checkNow()

        assertEquals(R.string.update_check_failed, vm.notice.value?.message)
    }
}
