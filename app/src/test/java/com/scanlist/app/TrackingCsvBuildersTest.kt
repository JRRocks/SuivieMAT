package com.scanlist.app

import com.scanlist.app.data.csv.CsvCodec
import com.scanlist.app.data.csv.InventoryCsvBuilder
import com.scanlist.app.data.csv.JournalCsvBuilder
import com.scanlist.app.data.csv.NameCsv
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ScanMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/** Les deux fichiers d'un dossier suivi : l'inventaire et le journal (decision 38). */
class TrackingCsvBuildersTest {

    /** Meme format que les fichiers : le test ne depend pas du fuseau de la machine. */
    private fun instant(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).parse(text)!!.time

    private fun item(value: String, scannedAt: Long, name: String? = null) = ScanItemEntity(
        folderId = 1,
        value = value,
        rawValue = value,
        mode = ScanMode.OCR,
        scannedAt = scannedAt,
        assignedName = name,
    )

    private fun movement(id: Long, kind: MovementKind, value: String, name: String, at: Long) =
        MovementEntity(
            id = id,
            folderId = 1,
            value = value,
            kind = kind,
            name = name,
            movedAt = at,
            origin = MovementOrigin.SCAN,
        )

    @Test
    fun `l inventaire porte l etat le nom et la date de chaque article`() {
        val rows = InventoryCsvBuilder.rows(
            items = listOf(
                item("R-318", 1_000, "DURAND Paul"),
                item("R-349", 2_000),
                item("R-356", 3_000),
            ),
            lastMovementAt = mapOf(
                "R-318" to instant("2026-12-02 08:22:49"),
                "R-349" to instant("2026-12-02 09:10:15"),
            ),
        )

        assertEquals(
            listOf(
                listOf("valeur", "etat", "nom", "date"),
                listOf("R-318", "PERCU", "DURAND Paul", "2026-12-02 08:22:49"),
                // Rentre : la date dit quand.
                listOf("R-349", "EN STOCK", "", "2026-12-02 09:10:15"),
                // Jamais bouge : pas de date.
                listOf("R-356", "EN STOCK", "", ""),
            ),
            rows,
        )
    }

    @Test
    fun `un nom pose avant le journal est percu sans date`() {
        val rows = InventoryCsvBuilder.rows(listOf(item("R-318", 1_000, "DURAND Paul")), emptyMap())

        assertEquals(listOf("R-318", "PERCU", "DURAND Paul", ""), rows[1])
    }

    @Test
    fun `l inventaire sort dans l ordre du scan`() {
        val rows = InventoryCsvBuilder.rows(
            listOf(item("C", 3_000), item("A", 1_000), item("B", 2_000)),
            emptyMap(),
        )

        assertEquals(listOf("A", "B", "C"), rows.drop(1).map { it[0] })
    }

    @Test
    fun `l inventaire se relit par l import des noms`() {
        val csv = InventoryCsvBuilder.build(
            listOf(item("R-318", 1_000, "DURAND Paul"), item("R-349", 2_000)),
            emptyMap(),
        )

        // Lu comme le telephone le lirait : octets, BOM compris.
        val names = (NameCsv.read(csv.toByteArray(Charsets.UTF_8)) as NameCsv.Result.Rows).rows

        assertEquals(
            listOf("R-318" to "DURAND Paul", "R-349" to ""),
            names.map { it.value to it.name.orEmpty() },
        )
    }

    @Test
    fun `le journal sort du premier mouvement au dernier`() {
        val rows = JournalCsvBuilder.rows(
            listOf(
                movement(3, MovementKind.REINTEGRATION, "R-349", "DUBOIS Hugo", instant("2026-12-02 09:10:15")),
                movement(1, MovementKind.PERCEPTION, "R-318", "DURAND Paul", instant("2026-12-02 08:22:49")),
                movement(2, MovementKind.PERCEPTION, "R-349", "DUBOIS Hugo", instant("2026-12-02 08:24:10")),
            ),
        )

        assertEquals(
            listOf(
                listOf("date", "mouvement", "valeur", "nom"),
                listOf("2026-12-02 08:22:49", "PERCEPTION", "R-318", "DURAND Paul"),
                listOf("2026-12-02 08:24:10", "PERCEPTION", "R-349", "DUBOIS Hugo"),
                listOf("2026-12-02 09:10:15", "REINTEGRATION", "R-349", "DUBOIS Hugo"),
            ),
            rows,
        )
    }

    @Test
    fun `a la meme date le journal garde l ordre d ecriture`() {
        val at = instant("2026-12-02 10:00:00")
        val rows = JournalCsvBuilder.rows(
            listOf(
                movement(8, MovementKind.PERCEPTION, "R-318", "MOREAU Léa", at),
                movement(7, MovementKind.REINTEGRATION, "R-318", "DURAND Paul", at),
            ),
        )

        assertEquals(listOf("REINTEGRATION", "PERCEPTION"), rows.drop(1).map { it[1] })
    }

    @Test
    fun `un journal vide ne porte que son en-tete`() {
        assertEquals(listOf(JournalCsvBuilder.HEADER), JournalCsvBuilder.rows(emptyList()))
    }

    @Test
    fun `les deux fichiers s ouvrent dans un tableur francais`() {
        val inventaire = InventoryCsvBuilder.build(listOf(item("R-318", 1_000, "LEFÈVRE Zoé")), emptyMap())
        val journal = JournalCsvBuilder.build(
            listOf(movement(1, MovementKind.PERCEPTION, "R;318", "LEFÈVRE Zoé", instant("2026-12-02 08:00:00"))),
        )

        // BOM, point-virgule, fin de ligne Windows : ce qu'Excel attend.
        assertTrue(inventaire.startsWith(CsvCodec.BOM + "valeur;etat;nom;date\r\n"))
        assertTrue(inventaire.endsWith("R-318;PERCU;LEFÈVRE Zoé;\r\n"))
        assertTrue(journal.startsWith(CsvCodec.BOM + "date;mouvement;valeur;nom\r\n"))
        // Un numero qui contient le separateur est protege par des guillemets.
        assertTrue(journal.endsWith("2026-12-02 08:00:00;PERCEPTION;\"R;318\";LEFÈVRE Zoé\r\n"))
    }
}
