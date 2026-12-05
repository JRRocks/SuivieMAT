package com.scanlist.app

import com.scanlist.app.domain.model.FolderKind
import com.scanlist.app.domain.model.MovementKind.PERCEPTION
import com.scanlist.app.domain.model.MovementKind.REINTEGRATION
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState.FOUND
import com.scanlist.app.domain.model.ReferenceState.MISSING
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ComparisonMerge
import com.scanlist.app.domain.share.FolderMerge
import com.scanlist.app.domain.share.HolderUpdate
import com.scanlist.app.domain.share.LocalItem
import com.scanlist.app.domain.share.LocalReference
import com.scanlist.app.domain.share.SharedComparison
import com.scanlist.app.domain.share.SharedFolder
import com.scanlist.app.domain.share.SharedItem
import com.scanlist.app.domain.share.SharedMovement
import com.scanlist.app.domain.share.SharedReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareMergeTest {

    private fun item(value: String, name: String? = null) =
        SharedItem(value, value, ScanMode.QR_CODE, null, 1, name)

    private fun move(value: String, kind: com.scanlist.app.domain.model.MovementKind, name: String, at: Long) =
        SharedMovement(value, kind, name, at, MovementOrigin.SCAN)

    private fun incoming(items: List<SharedItem>, movements: List<SharedMovement> = emptyList()) = SharedFolder(
        name = "Batteries",
        kind = FolderKind.SCAN,
        defaultScanMode = ScanMode.QR_CODE,
        createdAt = 0,
        ocrPattern = null,
        ocrGroupIndex = 0,
        qrPattern = null,
        barcodePattern = null,
        items = items,
        movements = movements,
    )

    @Test
    fun `les numeros nouveaux entrent, ceux deja la ne sont pas doubles`() {
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(1, "A", null), LocalItem(2, "B", null)),
            localMovements = emptyList(),
            incoming = incoming(listOf(item("B"), item("C"), item("C"))),
        )
        assertEquals(listOf("C"), plan.newItems.map { it.value })
        assertTrue(plan.holderUpdates.isEmpty())
    }

    @Test
    fun `un mouvement recu plus recent change le detenteur`() {
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(1, "A", null)),
            localMovements = listOf(move("A", PERCEPTION, "DURAND Paul", 100), move("A", REINTEGRATION, "DURAND Paul", 200)),
            incoming = incoming(
                listOf(item("A", "MOREAU Léa")),
                listOf(
                    move("A", PERCEPTION, "DURAND Paul", 100),
                    move("A", REINTEGRATION, "DURAND Paul", 200),
                    move("A", PERCEPTION, "MOREAU Léa", 300),
                ),
            ),
        )
        assertEquals(listOf(move("A", PERCEPTION, "MOREAU Léa", 300)), plan.newMovements)
        assertEquals(listOf(HolderUpdate(1, "A", "MOREAU Léa")), plan.holderUpdates)
    }

    @Test
    fun `un mouvement local plus recent garde son detenteur`() {
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(1, "A", null)),
            localMovements = listOf(move("A", PERCEPTION, "DURAND Paul", 100), move("A", REINTEGRATION, "DURAND Paul", 500)),
            incoming = incoming(listOf(item("A", "MOREAU Léa")), listOf(move("A", PERCEPTION, "MOREAU Léa", 300))),
        )
        // La ligne recue entre au journal, mais l'article reste en stock ici.
        assertEquals(1, plan.newMovements.size)
        assertTrue(plan.holderUpdates.isEmpty())
    }

    @Test
    fun `recevoir deux fois le meme dossier ne change rien`() {
        val moves = listOf(move("A", PERCEPTION, "DURAND Paul", 100))
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(1, "A", "DURAND Paul")),
            localMovements = moves,
            incoming = incoming(listOf(item("A", "DURAND Paul")), moves),
        )
        assertFalse(plan.hasChanges)
    }

    @Test
    fun `a instants egaux le telephone qui recoit l emporte`() {
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(1, "A", "DURAND Paul")),
            localMovements = listOf(move("A", PERCEPTION, "DURAND Paul", 100)),
            incoming = incoming(listOf(item("A")), listOf(move("A", REINTEGRATION, "DURAND Paul", 100))),
        )
        assertTrue(plan.holderUpdates.isEmpty())
    }

    @Test
    fun `un nom d avant le journal reste tant qu aucun mouvement recu ne le touche`() {
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(1, "A", "LEFEBVRE Jean")),
            localMovements = emptyList(),
            incoming = incoming(listOf(item("A"), item("B", "DUBOIS Hugo"))),
        )
        assertTrue(plan.holderUpdates.isEmpty())
        // Le numero nouveau arrive avec son nom, sans mouvement invente.
        assertEquals("DUBOIS Hugo", plan.newItems.single().assignedName)
        assertTrue(plan.newMovements.isEmpty())
    }

    @Test
    fun `un numero nouveau suit son mouvement le plus recent, journal d ici compris`() {
        val plan = FolderMerge.plan(
            localItems = emptyList(),
            // Le numero a ete retire du dossier ici, son journal est reste.
            localMovements = listOf(move("C", PERCEPTION, "MOREAU Léa", 900)),
            incoming = incoming(listOf(item("C", "DUBOIS Hugo")), listOf(move("C", PERCEPTION, "DUBOIS Hugo", 400))),
        )
        assertEquals("MOREAU Léa", plan.newItems.single().assignedName)
    }

    @Test
    fun `une reintegration recue remet l article en stock`() {
        val plan = FolderMerge.plan(
            localItems = listOf(LocalItem(7, "A", "DURAND Paul")),
            localMovements = listOf(move("A", PERCEPTION, "DURAND Paul", 100)),
            incoming = incoming(
                listOf(item("A")),
                listOf(move("A", PERCEPTION, "DURAND Paul", 100), move("A", REINTEGRATION, "DURAND Paul", 250)),
            ),
        )
        assertEquals(listOf(HolderUpdate(7, "A", null)), plan.holderUpdates)
    }

    // ------------------------------------------------------------------ comparaison

    private fun comparison(vararg refs: SharedReference) = SharedComparison("Comparaison Radios", 0, ScanMode.OCR, null, 0, refs.toList())

    @Test
    fun `en fusion ce qui est vert d un cote passe au vert`() {
        val plan = ComparisonMerge.plan(
            local = listOf(LocalReference("R1", FOUND), LocalReference("R2", MISSING), LocalReference("R3", MISSING), LocalReference("R4", MISSING)),
            incoming = comparison(
                SharedReference("R1", null, MISSING, null),
                SharedReference("R2", null, FOUND, 50),
                SharedReference("R3", null, MISSING, null),
                SharedReference("R9", null, FOUND, 60),
            ),
        )
        assertEquals(listOf("R2"), plan.turnedGreen.map { it.value })
        assertEquals(2, plan.remainingMissing)
        assertEquals(1, plan.ignored)
    }

    @Test
    fun `rien ne repasse au rouge`() {
        val plan = ComparisonMerge.plan(
            local = listOf(LocalReference("R1", FOUND)),
            incoming = comparison(SharedReference("R1", null, MISSING, null)),
        )
        assertTrue(plan.turnedGreen.isEmpty())
        assertEquals(0, plan.remainingMissing)
    }
}
