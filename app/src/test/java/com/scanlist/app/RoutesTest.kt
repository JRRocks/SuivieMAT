package com.scanlist.app

import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.ui.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Navigation retient le premier ecran dont le modele de route correspond a la route
 * demandee, pas forcement celui qui porte exactement ce nom. Une route fixe qu'un
 * modele a parametres avale envoie donc sur le mauvais ecran : c'est ce qui ouvrait
 * l'application sur un scan sans retour quand Nouveau scan s'appelait "scan/new".
 */
class RoutesTest {

    private val routes: List<String> = Routes::class.java.declaredFields
        .filter { it.type == String::class.java && !it.name.startsWith("ARG_") }
        .map { it.isAccessible = true; it.get(null) as String }

    /** Modele de route en expression reguliere : {arg} = un segment, requete ignoree. */
    private fun patternOf(route: String): Regex =
        Regex(
            route.substringBefore('?')
                .split('/')
                .joinToString("/") { if (it.startsWith("{")) "[^/]+" else Regex.escape(it) },
        )

    @Test
    fun `aucune route n en avale une autre`() {
        val collisions = routes.flatMap { route ->
            routes
                .filter { other ->
                    other != route && patternOf(other).matches(route.substringBefore('?'))
                }
                .map { other -> "$route correspond aussi a $other" }
        }
        assertTrue(collisions.joinToString("\n"), collisions.isEmpty())
    }

    @Test
    fun `l ecran d ouverture ne ressemble pas a un ecran de scan`() {
        assertTrue(!patternOf(Routes.SCAN).matches(Routes.NEW_SCAN_MODE))
    }

    /**
     * Changer de mode rouvre le meme scan (decision 40) : la route garde le dossier, la
     * comparaison et le sens du suivi, et le nom en cours voyage sans se casser sur ses
     * espaces et ses accents.
     */
    @Test
    fun `la route d un changement de mode garde le contexte du scan`() {
        assertEquals(
            Routes.scanIntoFolder(ScanMode.NFC, 12),
            Routes.scanAgain(ScanMode.NFC, folderId = 12, sessionId = Routes.NO_ID, tracking = null, holder = null),
        )
        assertEquals(
            Routes.scanIntoSession(ScanMode.OCR, 7),
            Routes.scanAgain(ScanMode.OCR, folderId = Routes.NO_ID, sessionId = 7, tracking = null, holder = null),
        )
        assertEquals(
            Routes.scanNew(ScanMode.BARCODE),
            Routes.scanAgain(ScanMode.BARCODE, Routes.NO_ID, Routes.NO_ID, tracking = null, holder = null),
        )
        assertEquals(
            Routes.scanTracking(ScanMode.OCR, 12, MovementKind.REINTEGRATION),
            Routes.scanAgain(ScanMode.OCR, 12, Routes.NO_ID, MovementKind.REINTEGRATION, holder = null),
        )
    }

    @Test
    fun `le nom en cours voyage en clair pour navigation`() {
        val route = Routes.scanAgain(ScanMode.OCR, 12, Routes.NO_ID, MovementKind.PERCEPTION, "MOREAU Léa")
        assertTrue(route, route.endsWith("&tracking=PERCEPTION&holder=MOREAU%20L%C3%A9a"))
        // Ni espace ni « + » : Navigation ne relit pas « + » comme un espace.
        val name = route.substringAfter("&holder=")
        assertTrue(name, ' ' !in name && '+' !in name)
        assertEquals("MOREAU Léa", java.net.URLDecoder.decode(name, "UTF-8"))
    }
}
