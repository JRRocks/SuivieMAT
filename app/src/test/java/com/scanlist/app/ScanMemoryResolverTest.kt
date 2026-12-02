package com.scanlist.app

import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.scan.RememberedFormula
import com.scanlist.app.domain.scan.ScanMemory
import com.scanlist.app.domain.scan.ScanMemoryResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les regles de la memoire du scan (decision 40) : quelle formule un dossier retrouve,
 * dans quel mode une comparaison s'ouvre, quelle formule merite d'etre retenue.
 */
class ScanMemoryResolverTest {

    private val formule = RememberedFormula("\\bM\\d{4}\\b")
    private val cartes = ScanMemory(ScanMode.OCR, mapOf(ScanMode.OCR to formule))

    @Test
    fun `un dossier retrouve la formule de sa derniere utilisation`() {
        assertEquals(formule, ScanMemoryResolver.formulaFor(ScanMode.OCR, cartes))
    }

    @Test
    fun `le groupe capture revient avec la formule`() {
        val memory = ScanMemory(ScanMode.OCR, mapOf(ScanMode.OCR to RememberedFormula("N° (\\d+)", 1)))
        assertEquals(RememberedFormula("N° (\\d+)", 1), ScanMemoryResolver.formulaFor(ScanMode.OCR, memory))
    }

    @Test
    fun `chaque mode garde sa propre formule`() {
        val filtre = RememberedFormula("\\d{13}")
        val memory = ScanMemory(ScanMode.BARCODE, mapOf(ScanMode.OCR to formule, ScanMode.BARCODE to filtre))

        assertEquals(filtre, ScanMemoryResolver.formulaFor(ScanMode.BARCODE, memory))
        assertEquals(formule, ScanMemoryResolver.formulaFor(ScanMode.OCR, memory))
        // La formule de l'OCR ne devient pas le filtre d'un mode qui n'en a jamais eu.
        assertNull(ScanMemoryResolver.formulaFor(ScanMode.QR_CODE, memory))
    }

    @Test
    fun `changer de mode ne fait pas perdre la formule`() {
        // Le dossier est passe en NFC : sa formule OCR l'attend toujours.
        val passeEnNfc = cartes.copy(mode = ScanMode.NFC)
        assertEquals(formule, ScanMemoryResolver.formulaFor(ScanMode.OCR, passeEnNfc))
    }

    @Test
    fun `un dossier qui n a rien retenu ne remet rien`() {
        assertNull(ScanMemoryResolver.formulaFor(ScanMode.OCR, null))
        assertNull(ScanMemoryResolver.formulaFor(ScanMode.OCR, ScanMemory(ScanMode.OCR)))
    }

    @Test
    fun `une formule vide ne se remet pas en ocr`() {
        // Rien ne se lit en OCR sans formule : l'ecran repart de la derniere enregistree.
        val videe = ScanMemory(ScanMode.OCR, mapOf(ScanMode.OCR to RememberedFormula("")))
        assertNull(ScanMemoryResolver.formulaFor(ScanMode.OCR, videe))
    }

    @Test
    fun `un filtre de codes vide se retient comme un filtre retire`() {
        val retire = ScanMemory(ScanMode.BARCODE, mapOf(ScanMode.BARCODE to RememberedFormula("")))
        assertEquals(RememberedFormula(""), ScanMemoryResolver.formulaFor(ScanMode.BARCODE, retire))
    }

    @Test
    fun `une comparaison sans formule a elle part de celle de son dossier`() {
        assertEquals(formule, ScanMemoryResolver.formulaFor(ScanMode.OCR, own = ScanMemory(null), inherited = cartes))
        // Meme apres un scan dans un autre mode : elle n'a toujours pas la sienne en OCR.
        assertEquals(
            formule,
            ScanMemoryResolver.formulaFor(ScanMode.OCR, own = ScanMemory(ScanMode.NFC), inherited = cartes),
        )
    }

    @Test
    fun `une comparaison qui a sa formule la garde`() {
        val sienne = RememberedFormula("\\d{6}")
        val own = ScanMemory(ScanMode.OCR, mapOf(ScanMode.OCR to sienne))
        assertEquals(sienne, ScanMemoryResolver.formulaFor(ScanMode.OCR, own = own, inherited = cartes))
    }

    @Test
    fun `une comparaison s ouvre dans son dernier mode sinon dans celui de son dossier`() {
        assertEquals(ScanMode.NFC, ScanMemoryResolver.compareLaunchMode(ScanMemory(ScanMode.NFC), cartes))
        assertEquals(ScanMode.OCR, ScanMemoryResolver.compareLaunchMode(ScanMemory(null), cartes))
    }

    @Test
    fun `une comparaison d un fichier jamais scannee n a pas de mode`() {
        assertNull(ScanMemoryResolver.compareLaunchMode(ScanMemory(null), null))
        assertNull(ScanMemoryResolver.compareLaunchMode(null, null))
    }

    @Test
    fun `a l ouverture une formule venue d ailleurs se retient`() {
        // Derniere formule enregistree, ou formule du dossier d'une comparaison.
        assertTrue(ScanMemoryResolver.toRememberAtOpening(formule, own = null))
        assertTrue(ScanMemoryResolver.toRememberAtOpening(formule, own = RememberedFormula("\\d{6}")))
        // Deja la sienne : rien a ecrire.
        assertFalse(ScanMemoryResolver.toRememberAtOpening(formule, own = formule))
    }

    @Test
    fun `a l ouverture un champ vide n efface rien`() {
        assertFalse(ScanMemoryResolver.toRememberAtOpening(RememberedFormula(""), own = null))
        assertFalse(ScanMemoryResolver.toRememberAtOpening(RememberedFormula(""), own = formule))
    }

    @Test
    fun `une formule en cours de frappe et encore fausse ne se retient pas`() {
        assertFalse(ScanMemoryResolver.worthRemembering("\\bM\\d{4"))
        assertFalse(ScanMemoryResolver.worthRemembering("(\\d+"))
        assertTrue(ScanMemoryResolver.worthRemembering("\\bM\\d{4}\\b"))
        assertTrue(ScanMemoryResolver.worthRemembering(""))
    }
}
