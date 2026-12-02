package com.scanlist.app

import com.scanlist.app.domain.names.NameSuggestions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameSuggestionsTest {

    private val connus = listOf("MOREAU Léa", "DURAND Paul", "leduc Marc", "DUBOIS Hugo", "Élodie B.")

    @Test
    fun `sans saisie tous les noms sortent par ordre alphabetique`() {
        assertEquals(
            listOf("DUBOIS Hugo", "DURAND Paul", "Élodie B.", "leduc Marc", "MOREAU Léa"),
            NameSuggestions.suggest(connus, ""),
        )
    }

    @Test
    fun `la saisie filtre sans tenir compte de la casse ni des accents`() {
        assertEquals(listOf("Élodie B."), NameSuggestions.suggest(connus, "elod"))
        assertEquals(listOf("MOREAU Léa"), NameSuggestions.suggest(connus, "LEA"))
    }

    @Test
    fun `les noms qui commencent par la saisie passent devant`() {
        // « du » est au debut de DUBOIS et de DURAND, au milieu de leduc.
        assertEquals(
            listOf("DUBOIS Hugo", "DURAND Paul", "leduc Marc"),
            NameSuggestions.suggest(connus, "du"),
        )
    }

    @Test
    fun `le nom deja ecrit a l identique n est pas repropose`() {
        assertTrue(NameSuggestions.suggest(connus, "DURAND Paul").isEmpty())
        assertTrue(NameSuggestions.suggest(connus, " DURAND  Paul ").isEmpty())
    }

    @Test
    fun `une saisie sans correspondance ne propose rien`() {
        assertTrue(NameSuggestions.suggest(connus, "zz").isEmpty())
    }

    @Test
    fun `le nombre de propositions est limite`() {
        val beaucoup = (1..30).map { "Nom %02d".format(it) }

        assertEquals(NameSuggestions.LIMIT, NameSuggestions.suggest(beaucoup, "").size)
        assertEquals("Nom 01", NameSuggestions.suggest(beaucoup, "").first())
    }

    @Test
    fun `un nom present deux fois n est propose qu une fois`() {
        assertEquals(listOf("DURAND Paul"), NameSuggestions.suggest(listOf("DURAND Paul", "DURAND Paul"), ""))
    }
}
