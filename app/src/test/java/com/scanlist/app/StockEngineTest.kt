package com.scanlist.app

import com.scanlist.app.domain.tracking.StockArticle
import com.scanlist.app.domain.tracking.StockEngine
import com.scanlist.app.domain.tracking.StockOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Les regles du suivi (decision 38), telles que l'utilisateur les a posees : une
 * perception attribue un article en stock a quelqu'un, le nom est obligatoire ; une
 * reintegration ne vaut que pour un article percu ; un article deja percu ne change pas
 * de main.
 */
class StockEngineTest {

    private val radio1 = "000 000 271 604 318 C"
    private val radio2 = "000 000 271 604 325 C"

    private fun engine(vararg articles: StockArticle) = StockEngine(articles.toList())

    private fun stock() = engine(
        StockArticle(1, radio1, null),
        StockArticle(2, radio2, "MOREAU Léa"),
    )

    @Test
    fun `un article en stock part au nom donne`() {
        assertEquals(
            StockOutcome.Perceived(1, radio1, "DURAND Paul"),
            stock().perceive(radio1, "DURAND Paul"),
        )
    }

    @Test
    fun `un article deja percu est refuse et garde son detenteur`() {
        val engine = stock()

        assertEquals(StockOutcome.AlreadyOut(radio2, "MOREAU Léa"), engine.perceive(radio2, "DURAND Paul"))
        // Rien n'a bouge : il rentre toujours au nom de celle qui l'avait.
        assertEquals(StockOutcome.Reintegrated(2, radio2, "MOREAU Léa"), engine.reintegrate(radio2))
    }

    @Test
    fun `une perception sans nom ne fait rien`() {
        val engine = stock()

        assertEquals(StockOutcome.Ignored, engine.perceive(radio1, null))
        assertEquals(StockOutcome.Ignored, engine.perceive(radio1, "   "))
        // L'article est reste en stock.
        assertEquals(StockOutcome.AlreadyIn(radio1), engine.reintegrate(radio1))
    }

    @Test
    fun `le nom est mis en forme comme a la saisie`() {
        assertEquals(
            StockOutcome.Perceived(1, radio1, "DURAND Paul"),
            stock().perceive(radio1, "  DURAND   Paul "),
        )
    }

    @Test
    fun `un numero absent du dossier est signale inconnu en perception`() {
        assertEquals(
            StockOutcome.Unknown("000 000 271 604 400 C"),
            stock().perceive(" 000 000  271 604 400 C", "DURAND Paul"),
        )
    }

    @Test
    fun `un article percu rentre en stock et rend le nom de celui qui l avait`() {
        assertEquals(StockOutcome.Reintegrated(2, radio2, "MOREAU Léa"), stock().reintegrate(radio2))
    }

    @Test
    fun `un article deja en stock ne se reintegre pas`() {
        assertEquals(StockOutcome.AlreadyIn(radio1), stock().reintegrate(radio1))
    }

    @Test
    fun `un numero absent du dossier est signale inconnu en reintegration`() {
        assertEquals(StockOutcome.Unknown("XYZ"), stock().reintegrate("XYZ"))
    }

    @Test
    fun `deux lectures coup sur coup ne donnent qu une perception`() {
        val engine = stock()

        assertEquals(StockOutcome.Perceived(1, radio1, "DURAND Paul"), engine.perceive(radio1, "DURAND Paul"))
        assertEquals(StockOutcome.AlreadyOut(radio1, "DURAND Paul"), engine.perceive(radio1, "DURAND Paul"))
    }

    @Test
    fun `deux lectures coup sur coup ne donnent qu une reintegration`() {
        val engine = stock()

        assertEquals(StockOutcome.Reintegrated(2, radio2, "MOREAU Léa"), engine.reintegrate(radio2))
        assertEquals(StockOutcome.AlreadyIn(radio2), engine.reintegrate(radio2))
    }

    @Test
    fun `un article rentre peut repartir au nom d un autre`() {
        val engine = stock()

        engine.reintegrate(radio2)

        assertEquals(StockOutcome.Perceived(2, radio2, "DURAND Paul"), engine.perceive(radio2, "DURAND Paul"))
    }

    @Test
    fun `les espaces parasites d une lecture sont ignores`() {
        assertEquals(
            StockOutcome.Perceived(1, radio1, "DURAND Paul"),
            stock().perceive("  000 000   271 604 318 C ", "DURAND Paul"),
        )
    }

    @Test
    fun `la casse d une lecture ocr est toleree`() {
        val engine = engine(StockArticle(1, "Bat-0001", null))

        // Le numero rendu est celui du dossier, pas celui de la lecture.
        assertEquals(StockOutcome.Perceived(1, "Bat-0001", "DURAND Paul"), engine.perceive("BAT-0001", "DURAND Paul"))
    }

    @Test
    fun `deux numeros qui ne different que par la casse ne sont jamais confondus`() {
        val engine = engine(StockArticle(1, "bat-1", null), StockArticle(2, "BAT-1", null))

        // L'ecriture exacte designe son article ; une ecriture intermediaire, aucun.
        assertEquals(StockOutcome.Perceived(2, "BAT-1", "DURAND Paul"), engine.perceive("BAT-1", "DURAND Paul"))
        assertEquals(StockOutcome.Unknown("Bat-1"), engine.perceive("Bat-1", "DURAND Paul"))
        assertEquals(StockOutcome.AlreadyIn("bat-1"), engine.reintegrate("bat-1"))
    }

    @Test
    fun `une valeur vide ne fait rien`() {
        assertEquals(StockOutcome.Ignored, stock().perceive("   ", "DURAND Paul"))
        assertEquals(StockOutcome.Ignored, stock().reintegrate(""))
    }

    @Test
    fun `un numero ajoute au dossier devient percevable`() {
        val engine = stock()
        val nouveau = "000 000 271 604 400 C"

        engine.add(StockArticle(3, nouveau, null))

        assertEquals(StockOutcome.Perceived(3, nouveau, "DURAND Paul"), engine.perceive(nouveau, "DURAND Paul"))
    }

    @Test
    fun `ajouter un numero deja connu ne change pas son detenteur`() {
        val engine = stock()

        engine.add(StockArticle(9, radio2, null))

        assertEquals(StockOutcome.AlreadyOut(radio2, "MOREAU Léa"), engine.perceive(radio2, "DURAND Paul"))
    }

    @Test
    fun `les comptes suivent les mouvements`() {
        val engine = stock()
        assertEquals(1, engine.inStockCount)
        assertEquals(1, engine.outCount)

        engine.perceive(radio1, "DURAND Paul")
        assertEquals(0, engine.inStockCount)
        assertEquals(2, engine.outCount)

        engine.reintegrate(radio2)
        engine.reintegrate(radio1)
        assertEquals(2, engine.inStockCount)
        assertEquals(0, engine.outCount)
    }
}
