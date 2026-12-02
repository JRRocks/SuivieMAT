package com.scanlist.app

import com.scanlist.app.data.csv.CsvText
import com.scanlist.app.data.csv.CsvText.Decoded
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

/**
 * Un fichier qui revient d'Excel n'est presque jamais en UTF-8 sans BOM. Les octets de
 * ces tests sont produits par la JVM a partir du texte, jamais ecrits a la main.
 */
class CsvTextTest {

    private val texte = "valeur;nom\r\nA-1;Zoé Lefèvre\r\n"
    private val windows1252: Charset = Charset.forName("windows-1252")

    private fun bytesOf(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `l utf 8 sans bom est lu tel quel`() {
        assertEquals(Decoded.Text(texte), CsvText.decode(texte.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `l utf 8 avec bom est lu sans le bom`() {
        val bytes = bytesOf(0xEF, 0xBB, 0xBF) + texte.toByteArray(Charsets.UTF_8)

        assertEquals(Decoded.Text(texte), CsvText.decode(bytes))
    }

    @Test
    fun `le windows 1252 d excel garde ses accents`() {
        val bytes = texte.toByteArray(windows1252)

        // Garde-fou du test lui-meme : ces octets ne sont pas de l'UTF-8 valide.
        assertEquals(true, String(bytes, Charsets.UTF_8).contains('�'))
        assertEquals(Decoded.Text(texte), CsvText.decode(bytes))
    }

    @Test
    fun `le texte unicode d excel en utf 16 est lu`() {
        val petitBoutiste = bytesOf(0xFF, 0xFE) + texte.toByteArray(Charsets.UTF_16LE)
        val grosBoutiste = bytesOf(0xFE, 0xFF) + texte.toByteArray(Charsets.UTF_16BE)

        assertEquals(Decoded.Text(texte), CsvText.decode(petitBoutiste))
        assertEquals(Decoded.Text(texte), CsvText.decode(grosBoutiste))
    }

    @Test
    fun `un classeur xlsx est reconnu et non lu comme du texte`() {
        val xlsx = bytesOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x06, 0x00) + "reste".toByteArray()

        assertEquals(Decoded.Spreadsheet, CsvText.decode(xlsx))
    }

    @Test
    fun `un ancien classeur xls est reconnu`() {
        val xls = bytesOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) + ByteArray(16)

        assertEquals(Decoded.Spreadsheet, CsvText.decode(xls))
    }

    @Test
    fun `un fichier vide ou blanc est illisible`() {
        assertEquals(Decoded.Unreadable, CsvText.decode(ByteArray(0)))
        assertEquals(Decoded.Unreadable, CsvText.decode("  \r\n ".toByteArray()))
    }

    @Test
    fun `un fichier binaire est illisible`() {
        val png = bytesOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D)

        assertEquals(Decoded.Unreadable, CsvText.decode(png))
    }

    @Test
    fun `les tabulations et les fins de ligne ne font pas un binaire`() {
        val tsv = "valeur\tnom\nA-1\tZoé\n"

        assertEquals(Decoded.Text(tsv), CsvText.decode(tsv.toByteArray(Charsets.UTF_8)))
    }
}
