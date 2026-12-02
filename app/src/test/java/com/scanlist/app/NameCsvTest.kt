package com.scanlist.app

import com.scanlist.app.data.csv.NameCsv
import com.scanlist.app.data.csv.NameCsv.Result
import com.scanlist.app.data.csv.ScanCsvBuilder
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.names.NameImport
import com.scanlist.app.domain.names.NameRow
import com.scanlist.app.domain.names.NamedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class NameCsvTest {

    private fun rows(text: String): List<NameRow> = (NameCsv.parse(text) as Result.Rows).rows

    private fun item(id: Long, value: String, name: String? = null) = ScanItemEntity(
        id = id,
        folderId = 1,
        value = value,
        rawValue = value,
        mode = ScanMode.OCR,
        scannedAt = id * 1_000,
        assignedName = name,
    )

    @Test
    fun `le fichier exporte par l application est relu par son en-tete`() {
        val csv = ScanCsvBuilder.build(
            listOf(item(1, "000 000 271 604 318 C", "DURAND Paul"), item(2, "000 000 271 604 349 C")),
        )

        assertEquals(
            listOf(
                NameRow("000 000 271 604 318 C", "DURAND Paul"),
                NameRow("000 000 271 604 349 C", ""),
            ),
            rows(csv),
        )
    }

    @Test
    fun `la colonne nom est retrouvee meme deplacee dans le tableur`() {
        val csv = "mode;Nom;valeur\nOCR;DURAND Paul;A-1\nOCR;;A-2\n"

        assertEquals(listOf(NameRow("A-1", "DURAND Paul"), NameRow("A-2", "")), rows(csv))
    }

    @Test
    fun `un intitule de colonne accentue ou en capitales est reconnu`() {
        assertEquals(listOf(NameRow("A-1", "Zoé")), rows("Valeur;NOM Prénom\nA-1;Zoé\n"))
        assertEquals(listOf(NameRow("A-1", "Zoé")), rows("Numéro;Détenteur\nA-1;Zoé\n"))
    }

    @Test
    fun `une colonne nombre n est pas prise pour la colonne nom`() {
        assertEquals(Result.NoNameColumn, NameCsv.parse("valeur;nombre\nA-1;3\n"))
    }

    @Test
    fun `un export d avant la colonne nom est refuse faute de colonne`() {
        val ancien = "valeur;mode;symbologie;date_scan\nA-1;OCR;;2026-12-02 08:22:49\n"

        assertEquals(Result.NoNameColumn, NameCsv.parse(ancien))
    }

    @Test
    fun `sans en-tete la deuxieme colonne porte le nom`() {
        assertEquals(
            listOf(NameRow("A-1", "DURAND Paul"), NameRow("A-2", "MOREAU Léa")),
            rows("A-1;DURAND Paul\nA-2;MOREAU Léa\n"),
        )
    }

    @Test
    fun `une seule colonne sans en-tete ne porte aucun nom`() {
        assertEquals(Result.NoNameColumn, NameCsv.parse("A-1\nA-2\n"))
    }

    @Test
    fun `un fichier separe par des virgules ou des tabulations est lu`() {
        assertEquals(listOf(NameRow("A-1", "DURAND Paul")), rows("valeur,nom\nA-1,DURAND Paul\n"))
        assertEquals(listOf(NameRow("A-1", "DURAND Paul")), rows("valeur\tnom\nA-1\tDURAND Paul\n"))
    }

    @Test
    fun `les lignes sans numero sont ignorees`() {
        assertEquals(listOf(NameRow("A-1", "DURAND Paul")), rows("valeur;nom\n;Orphelin\nA-1;DURAND Paul\n;;\n"))
    }

    @Test
    fun `un fichier reduit a son en-tete est vide`() {
        assertEquals(Result.Empty, NameCsv.parse("valeur;nom;mode\n"))
        assertEquals(Result.Empty, NameCsv.parse(""))
    }

    @Test
    fun `un nom contenant le separateur est relu entier`() {
        assertEquals(listOf(NameRow("A-1", "DURAND; Paul")), rows("valeur;nom\nA-1;\"DURAND; Paul\"\n"))
    }

    @Test
    fun `un classeur excel est signale comme tel et non lu de travers`() {
        val xlsx = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "[Content_Types].xml".toByteArray()

        assertEquals(Result.Spreadsheet, NameCsv.read(xlsx))
    }

    @Test
    fun `un fichier vide ou binaire ne donne aucune ligne`() {
        assertEquals(Result.Empty, NameCsv.read(ByteArray(0)))
        assertEquals(Result.Empty, NameCsv.read(byteArrayOf(0x00, 0x01, 0x02, 0x03)))
    }

    @Test
    fun `l aller retour par excel en windows 1252 pose les bons noms`() {
        // Le chemin complet : export, noms tapes dans Excel, enregistrement en
        // « CSV (separateur : point-virgule) », reimport.
        val dossier = listOf(
            item(1, "000 000 271 604 318 C", "DURAND Paul"),
            item(2, "000 000 271 604 325 C", "LEFEBVRE Jean-Baptiste"),
            item(3, "000 000 271 604 349 C"),
        )
        val exporte = ScanCsvBuilder.build(dossier).removePrefix("﻿")
        val lignes = exporte.trimEnd().split("\r\n").toMutableList()
        assertTrue(lignes[2].startsWith("000 000 271 604 325 C;LEFEBVRE Jean-Baptiste;"))
        assertTrue(lignes[3].startsWith("000 000 271 604 349 C;;"))
        lignes[2] = lignes[2].replace("LEFEBVRE Jean-Baptiste", "MARTIN Zoé")
        lignes[3] = lignes[3].replace("349 C;;", "349 C;MOREAU Léa;")
        lignes += "000 000 271 604 402 C;DUBOIS Hugo;;;"
        val octets = lignes.joinToString("\r\n", postfix = "\r\n").toByteArray(Charset.forName("windows-1252"))

        val plan = NameImport.plan(
            dossier.map { NamedItem(it.id, it.value, it.assignedName) },
            (NameCsv.read(octets) as Result.Rows).rows,
        )

        assertEquals(listOf(3L to "MOREAU Léa"), plan.toAdd.map { it.itemId to it.newName })
        assertEquals(listOf(2L to "MARTIN Zoé"), plan.toReplace.map { it.itemId to it.newName })
        assertEquals(listOf("000 000 271 604 402 C"), plan.unknownValues)
    }
}
