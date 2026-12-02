package com.scanlist.app

import android.app.Application
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.scanlist.app.ui.scan.KeepScreenOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Depuis la decision 40, changer de mode remplace un ecran de scan par un autre
 * (`popUpTo` inclusif). Navigation Compose compose alors le nouvel ecran AVANT de
 * retirer l'ancien : ce que l'ancien defait en partant s'applique donc apres ce que
 * le nouveau vient de poser. Tout ce qu'un ecran de scan pose sur un objet partage
 * (la fenetre, la camera) doit y survivre.
 *
 * Trouve avant la livraison de la 1.15 : l'ecran pouvait se mettre en veille apres un
 * changement de mode, l'ancien ecran retirant en partant le drapeau que le nouveau
 * venait de poser. La camera, elle, ne se teste pas ici (pas de CameraX sans
 * appareil) : c'est `verif-suivi/` qui la regarde sur emulateur.
 *
 * Le graphe d'ici reprend les transitions et l'appel de navigation de
 * `ScanListNavHost`, sans ses ViewModels.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ScanScreenReplacementTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val journal = mutableListOf<String>()

    private fun monter() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(
                navController = nav,
                startDestination = ACCUEIL,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
            ) {
                composable(ACCUEIL) { Text("accueil") }
                composable(SCAN) { entry ->
                    val mode = entry.arguments?.getString("mode")
                    DisposableEffect(Unit) {
                        journal += "entre $mode"
                        onDispose { journal += "sort $mode" }
                    }
                    KeepScreenOn()
                    Text("scan $mode")
                }
            }
        }
        compose.waitForIdle()
    }

    private fun ouvrir(mode: String) {
        compose.runOnUiThread { nav.navigate("scan/$mode") }
        compose.waitForIdle()
    }

    private fun remplacerPar(mode: String) {
        compose.runOnUiThread {
            nav.navigate("scan/$mode") { popUpTo(SCAN) { inclusive = true } }
        }
        compose.waitForIdle()
    }

    private fun ecranGardeAllume(): Boolean =
        compose.activity.window.attributes.flags and
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0

    /**
     * La premisse des tests qui suivent, constatee le 2026-12-02 avec Navigation
     * Compose 2.8.2. Si une montee de version inverse cet ordre, ce test tombe : les
     * suivants passeraient alors sans plus rien prouver, et les protections qu'ils
     * gardent (`ScreenAwake`, la liberation de la camera dans `CameraPreview`)
     * seraient a reexaminer.
     */
    @Test
    fun `le nouvel ecran de scan arrive avant que l'ancien soit parti`() {
        monter()
        ouvrir("OCR")

        remplacerPar("QR_CODE")

        assertEquals(listOf("entre OCR", "entre QR_CODE", "sort OCR"), journal)
    }

    @Test
    fun `l'ecran reste allume apres un changement de mode`() {
        monter()
        ouvrir("OCR")
        assertTrue("temoin : un ecran de scan garde l'ecran allume", ecranGardeAllume())

        remplacerPar("QR_CODE")

        assertTrue(ecranGardeAllume())
    }

    @Test
    fun `l'ecran reste allume apres plusieurs changements de mode`() {
        monter()
        ouvrir("OCR")

        remplacerPar("QR_CODE")
        remplacerPar("BARCODE")
        remplacerPar("OCR")

        assertTrue(ecranGardeAllume())
    }

    @Test
    fun `la veille revient en quittant le scan, meme apres un changement de mode`() {
        monter()
        assertFalse("temoin : hors du scan, la veille est permise", ecranGardeAllume())
        ouvrir("OCR")
        remplacerPar("QR_CODE")

        compose.runOnUiThread { nav.popBackStack() }
        compose.waitForIdle()

        assertFalse(ecranGardeAllume())
    }

    private companion object {
        const val ACCUEIL = "accueil"
        const val SCAN = "scan/{mode}"
    }
}
