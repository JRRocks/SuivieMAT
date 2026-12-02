package com.scanlist.app

import com.scanlist.app.domain.names.AssignedName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssignedNameTest {

    @Test
    fun `les espaces de bord et les espaces en double sont retires`() {
        assertEquals("DURAND Paul", AssignedName.normalize("  DURAND   Paul \t"))
    }

    @Test
    fun `un nom vide ou fait d espaces n est pas un nom`() {
        assertNull(AssignedName.normalize(""))
        assertNull(AssignedName.normalize("   \t "))
        assertNull(AssignedName.normalize(null))
    }

    @Test
    fun `l espace insecable d un tableur compte comme un espace`() {
        assertEquals("DURAND Paul", AssignedName.normalize("DURAND Paul "))
    }

    @Test
    fun `les accents et la casse sont gardes tels que saisis`() {
        assertEquals("Léa d'Été", AssignedName.normalize("Léa d'Été"))
    }

    @Test
    fun `un nom trop long est coupe a la longueur maximale`() {
        val long = "A".repeat(AssignedName.MAX_LENGTH + 20)

        assertEquals(AssignedName.MAX_LENGTH, AssignedName.normalize(long)!!.length)
    }

    @Test
    fun `la coupe ne laisse pas d espace en fin de nom`() {
        val raw = "A".repeat(AssignedName.MAX_LENGTH - 1) + " suite"

        assertEquals("A".repeat(AssignedName.MAX_LENGTH - 1), AssignedName.normalize(raw))
    }
}
