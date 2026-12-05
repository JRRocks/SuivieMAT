package com.scanlist.app

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.scanlist.app.data.csv.FolderCsv
import com.scanlist.app.data.repository.ShareRepository
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ShareInvite
import com.scanlist.app.domain.share.ShareInvites
import com.scanlist.app.share.QrCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

class FolderCsvTest {

    private fun rows(text: String) = (FolderCsv.parse(text) as FolderCsv.Result.Rows).rows

    @Test
    fun `l export d un dossier se relit avec ses noms, son mode et ses dates`() {
        val read = rows(
            "﻿valeur;nom;mode;symbologie;date_scan\r\n" +
                "BAT-2024-0001;DURAND Paul;Code-barres;CODE_128;2026-08-20 10:42:13\r\n" +
                "BAT-2024-0002;;Code-barres;CODE_128;2026-08-20 10:42:15\r\n",
        )
        assertEquals(listOf("BAT-2024-0001", "BAT-2024-0002"), read.map { it.value })
        assertEquals("DURAND Paul", read[0].name)
        assertNull(read[1].name)
        assertEquals(ScanMode.BARCODE, read[0].mode)
        assertEquals("CODE_128", read[0].symbology)
        val expected = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).parse("2026-08-20 10:42:13")!!.time
        assertEquals(expected, read[0].scannedAt)
    }

    @Test
    fun `l inventaire d un dossier suivi donne ses detenteurs`() {
        val read = rows("valeur;etat;nom;date\nBAT-1;PERCU;MOREAU Léa;2026-12-02 08:22:49\nBAT-2;EN STOCK;;\n")
        assertEquals(listOf("MOREAU Léa", null), read.map { it.name })
        // La date de l'inventaire est celle d'un mouvement, pas d'un scan.
        assertNull(read[0].scannedAt)
    }

    @Test
    fun `une simple liste de numeros suffit, avec ou sans en-tete`() {
        assertEquals(listOf("A1", "A2"), rows("numero\nA1\nA2\n").map { it.value })
        assertEquals(listOf("A1", "A2"), rows("A1\nA2\n").map { it.value })
        assertEquals(listOf("DUBOIS Hugo", null), rows("A1;DUBOIS Hugo\nA2\n").map { it.name })
    }

    @Test
    fun `les colonnes se trouvent par leur en-tete, ou qu elles soient`() {
        val read = rows("Nom;Mode;Numéro\nDURAND Paul;OCR;M4821\n")
        assertEquals("M4821", read.single().value)
        assertEquals("DURAND Paul", read.single().name)
        assertEquals(ScanMode.OCR, read.single().mode)
    }

    @Test
    fun `un fichier d Excel en Windows-1252 garde ses accents`() {
        val bytes = "valeur;nom\nBAT-1;MOREAU Léa\n".toByteArray(charset("windows-1252"))
        val read = (FolderCsv.read(bytes) as FolderCsv.Result.Rows).rows
        assertEquals("MOREAU Léa", read.single().name)
    }

    @Test
    fun `un classeur ou un fichier vide sont reconnus`() {
        val xlsx = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        assertEquals(FolderCsv.Result.Spreadsheet, FolderCsv.read(xlsx))
        assertEquals(FolderCsv.Result.Empty, FolderCsv.parse(""))
        assertEquals(FolderCsv.Result.Empty, FolderCsv.parse("valeur;nom\n;\n"))
    }

    @Test
    fun `le dossier prend le nom du fichier, sans son extension`() {
        assertEquals("inventaire-magasin", ShareRepository.folderNameOf("inventaire-magasin.csv"))
        assertEquals("Batteries inventaire 2026-12-05", ShareRepository.folderNameOf("Batteries inventaire 2026-12-05.CSV"))
        assertEquals("Import", ShareRepository.folderNameOf(".csv"))
    }

    @Test
    fun `le QR code d un partage se relit tel quel`() {
        val text = ShareInvites.encode(ShareInvite(ShareInvites.newToken(), ShareInvite.Kind.COMPARISON, "Comparaison Radios é"))
        val matrix = QrCodes.matrix(text)
        val scale = 6
        val quiet = 4
        val side = (matrix.width + 2 * quiet) * scale
        val pixels = IntArray(side * side) { index ->
            val x = index % side / scale - quiet
            val y = index / side / scale - quiet
            val dark = x in 0 until matrix.width && y in 0 until matrix.height && matrix.get(x, y)
            if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val decoded = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels))))
        assertEquals(text, decoded.text)
        assertEquals(ShareInvites.Read.Ok::class, ShareInvites.read(decoded.text)::class)
    }
}
