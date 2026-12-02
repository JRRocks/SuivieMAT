package com.scanlist.app

import com.scanlist.app.domain.names.NameChange
import com.scanlist.app.domain.names.NameImport
import com.scanlist.app.domain.names.NameRow
import com.scanlist.app.domain.names.NamedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le rapprochement d'un fichier de noms avec un dossier. C'est lui qui decide sur quel
 * materiel un nom se pose : une erreur ici designerait la mauvaise personne.
 */
class NameImportTest {

    private val dossier = listOf(
        NamedItem(1, "000 000 271 604 318 C", "DURAND Paul"),
        NamedItem(2, "000 000 271 604 325 C", "LEFEBVRE Jean-Baptiste"),
        NamedItem(3, "000 000 271 604 349 C", null),
    )

    @Test
    fun `un numero sans nom recoit le nom du fichier`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("000 000 271 604 349 C", "MOREAU Léa")))

        assertEquals(
            listOf(NameChange(3, "000 000 271 604 349 C", null, "MOREAU Léa")),
            plan.toAdd,
        )
        assertTrue(plan.toReplace.isEmpty())
        assertTrue(plan.unknownValues.isEmpty())
    }

    @Test
    fun `un nom different est remplace par celui du fichier`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("000 000 271 604 325 C", "MARTIN Zoé")))

        assertEquals(
            listOf(NameChange(2, "000 000 271 604 325 C", "LEFEBVRE Jean-Baptiste", "MARTIN Zoé")),
            plan.toReplace,
        )
        assertTrue(plan.toAdd.isEmpty())
    }

    @Test
    fun `un nom identique ne change rien`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("000 000 271 604 318 C", "DURAND Paul")))

        assertFalse(plan.hasChanges)
        assertTrue(plan.unknownValues.isEmpty())
    }

    @Test
    fun `un nom identique aux espaces pres ne change rien`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("000 000 271 604 318 C", " DURAND  Paul ")))

        assertFalse(plan.hasChanges)
    }

    @Test
    fun `une case vide n efface pas un nom deja present`() {
        val plan = NameImport.plan(
            dossier,
            listOf(NameRow("000 000 271 604 318 C", ""), NameRow("000 000 271 604 325 C", null)),
        )

        assertFalse(plan.hasChanges)
        assertTrue(plan.unknownValues.isEmpty())
    }

    @Test
    fun `un numero absent du dossier est ignore et signale`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("000 000 271 604 402 C", "DUBOIS Hugo")))

        assertFalse(plan.hasChanges)
        assertEquals(listOf("000 000 271 604 402 C"), plan.unknownValues)
    }

    @Test
    fun `un numero absent est signale meme sans nom`() {
        // Tout un fichier d'inconnus sans nom, c'est le fichier d'un autre dossier :
        // l'utilisateur doit le voir, pas lire « rien a importer ».
        val plan = NameImport.plan(dossier, listOf(NameRow("AUTRE-1", ""), NameRow("AUTRE-2", null)))

        assertEquals(listOf("AUTRE-1", "AUTRE-2"), plan.unknownValues)
    }

    @Test
    fun `un numero absent n est signale qu une fois`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("AUTRE", "A"), NameRow("AUTRE", "B")))

        assertEquals(listOf("AUTRE"), plan.unknownValues)
    }

    @Test
    fun `les espaces en trop autour et dans le numero sont ignores`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("  000 000  271 604 349 C ", "MOREAU Léa")))

        assertEquals(listOf(3L), plan.toAdd.map { it.itemId })
    }

    @Test
    fun `la casse du numero est toleree quand une seule ligne correspond`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("000 000 271 604 349 c", "MOREAU Léa")))

        assertEquals(listOf(3L), plan.toAdd.map { it.itemId })
    }

    @Test
    fun `les zeros de tete perdus par un tableur sont toleres`() {
        val arva = listOf(NamedItem(10, "01234", null), NamedItem(11, "56789", null))

        val plan = NameImport.plan(arva, listOf(NameRow("1234", "MOREAU Léa")))

        assertEquals(listOf(NameChange(10, "01234", null, "MOREAU Léa")), plan.toAdd)
        assertTrue(plan.unknownValues.isEmpty())
    }

    @Test
    fun `la correspondance exacte passe avant la tolerance`() {
        val items = listOf(NamedItem(10, "01234", null), NamedItem(11, "1234", null))

        val plan = NameImport.plan(items, listOf(NameRow("1234", "MOREAU Léa")))

        assertEquals(listOf(11L), plan.toAdd.map { it.itemId })
    }

    @Test
    fun `un numero ambigu apres tolerance est signale absent plutot que devine`() {
        val items = listOf(NamedItem(10, "01234", null), NamedItem(11, "001234", null))

        val plan = NameImport.plan(items, listOf(NameRow("1234", "MOREAU Léa")))

        assertFalse(plan.hasChanges)
        assertEquals(listOf("1234"), plan.unknownValues)
    }

    @Test
    fun `deux numeros qui ne different que par la casse ne sont pas confondus`() {
        val items = listOf(NamedItem(10, "ab-1", null), NamedItem(11, "AB-1", null))

        val plan = NameImport.plan(items, listOf(NameRow("Ab-1", "MOREAU Léa")))

        assertFalse(plan.hasChanges)
        assertEquals(listOf("Ab-1"), plan.unknownValues)
    }

    @Test
    fun `un numero repete garde le premier nom renseigne`() {
        val plan = NameImport.plan(
            dossier,
            listOf(
                NameRow("000 000 271 604 349 C", ""),
                NameRow("000 000 271 604 349 C", "MOREAU Léa"),
                NameRow("000 000 271 604 349 C", "DUBOIS Hugo"),
            ),
        )

        assertEquals(listOf("MOREAU Léa"), plan.toAdd.map { it.newName })
    }

    @Test
    fun `une ligne sans numero est ignoree`() {
        val plan = NameImport.plan(dossier, listOf(NameRow("   ", "MOREAU Léa")))

        assertFalse(plan.hasChanges)
        assertTrue(plan.unknownValues.isEmpty())
    }

    @Test
    fun `le fichier complet du scenario valide donne un ajout un remplacement et un absent`() {
        // Le scenario montre a l'utilisateur avant le code (apercu Q4, 2026-12-02).
        val plan = NameImport.plan(
            dossier,
            listOf(
                NameRow("000 000 271 604 318 C", "DURAND Paul"),
                NameRow("000 000 271 604 325 C", "MARTIN Zoé"),
                NameRow("000 000 271 604 349 C", "MOREAU Léa"),
                NameRow("000 000 271 604 402 C", "DUBOIS Hugo"),
            ),
        )

        assertEquals(listOf("MOREAU Léa"), plan.toAdd.map { it.newName })
        assertEquals(listOf("MARTIN Zoé"), plan.toReplace.map { it.newName })
        assertEquals(listOf("000 000 271 604 402 C"), plan.unknownValues)
        assertEquals(listOf(3L, 2L), plan.changes.map { it.itemId })
    }
}
