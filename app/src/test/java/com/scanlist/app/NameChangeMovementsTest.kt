package com.scanlist.app

import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.tracking.MovementDraft
import com.scanlist.app.domain.tracking.NameChangeMovements
import com.scanlist.app.domain.tracking.StockDates
import org.junit.Assert.assertEquals
import org.junit.Test

/** Un nom pose ou retire a la main est un mouvement comme un autre (decision 38). */
class NameChangeMovementsTest {

    @Test
    fun `un nom pose sur un article en stock est une perception`() {
        assertEquals(
            listOf(MovementDraft(MovementKind.PERCEPTION, "DURAND Paul")),
            NameChangeMovements.of(null, "DURAND Paul"),
        )
    }

    @Test
    fun `un nom retire est une reintegration au nom de celui qui l avait`() {
        assertEquals(
            listOf(MovementDraft(MovementKind.REINTEGRATION, "DURAND Paul")),
            NameChangeMovements.of("DURAND Paul", null),
        )
    }

    @Test
    fun `un nom remplace rentre puis repart`() {
        assertEquals(
            listOf(
                MovementDraft(MovementKind.REINTEGRATION, "DURAND Paul"),
                MovementDraft(MovementKind.PERCEPTION, "MOREAU Léa"),
            ),
            NameChangeMovements.of("DURAND Paul", "MOREAU Léa"),
        )
    }

    @Test
    fun `un nom inchange n ecrit rien`() {
        assertEquals(emptyList<MovementDraft>(), NameChangeMovements.of("DURAND Paul", "DURAND Paul"))
        assertEquals(emptyList<MovementDraft>(), NameChangeMovements.of(null, null))
    }

    @Test
    fun `la date d un article est celle de son dernier mouvement`() {
        val dates = StockDates.lastMovementAt(
            listOf("A" to 2_000L, "B" to 5_000L, "A" to 9_000L, "A" to 4_000L),
        )

        assertEquals(mapOf("A" to 9_000L, "B" to 5_000L), dates)
    }

    @Test
    fun `un article qui n a jamais bouge n a pas de date`() {
        assertEquals(null, StockDates.lastMovementAt(listOf("A" to 1L))["B"])
    }
}
