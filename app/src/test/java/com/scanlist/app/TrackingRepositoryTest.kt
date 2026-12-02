package com.scanlist.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.names.NameRow
import com.scanlist.app.domain.tracking.StockOutcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Le stock et son journal s'ecrivent ensemble, par quelque chemin que le nom arrive :
 * un scan depuis l'ecran Suivi, un nom pose a la main, un fichier de noms importe
 * (decision 38). Sur une vraie base Room, en memoire.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TrackingRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var scans: ScanRepository
    private lateinit var tracking: TrackingRepository
    private var folderId = 0L

    private val radio1 = "000 000 271 604 318 C"
    private val radio2 = "000 000 271 604 325 C"
    private val radio3 = "000 000 271 604 349 C"

    @Before
    fun preparer() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        tracking = TrackingRepository(db.movementDao(), db.scanItemDao(), db.folderDao())
        folderId = db.folderDao().insert(FolderEntity(name = "Radios", createdAt = 1, updatedAt = 1))
        // Un article en stock, un deja nomme avant le journal, un autre en stock.
        listOf(radio1 to null, radio2 to "MOREAU Léa", radio3 to null)
            .forEachIndexed { index, (value, name) ->
                db.scanItemDao().insertIgnore(
                    ScanItemEntity(
                        folderId = folderId,
                        value = value,
                        rawValue = value,
                        mode = ScanMode.OCR,
                        scannedAt = 1_000L * (index + 1),
                        assignedName = name,
                    ),
                )
            }
    }

    @After
    fun fermer() {
        db.close()
    }

    private suspend fun noms(): List<String?> = db.scanItemDao().getByFolder(folderId).map { it.assignedName }

    private suspend fun journal(): List<MovementEntity> = tracking.getMovements(folderId)

    private fun List<MovementEntity>.resume() = map { Triple(it.kind, it.value, it.name) }

    @Test
    fun `une perception pose le nom et ecrit une ligne au journal`() = runBlocking {
        val engine = tracking.loadEngine(folderId)

        val ecrit = tracking.persist(folderId, engine.perceive(radio1, "DURAND Paul"), at = 5_000)

        assertTrue(ecrit)
        assertEquals(listOf("DURAND Paul", "MOREAU Léa", null), noms())
        assertEquals(listOf(Triple(MovementKind.PERCEPTION, radio1, "DURAND Paul")), journal().resume())
        assertEquals(5_000L, journal().single().movedAt)
        assertEquals(MovementOrigin.SCAN, journal().single().origin)
        // Le dossier remonte dans les listes par date.
        assertEquals(5_000L, db.folderDao().getById(folderId)!!.updatedAt)
    }

    @Test
    fun `une reintegration retire le nom et garde celui qui rendait`() = runBlocking {
        val engine = tracking.loadEngine(folderId)

        tracking.persist(folderId, engine.reintegrate(radio2), at = 6_000)

        assertEquals(listOf<String?>(null, null, null), noms())
        assertEquals(listOf(Triple(MovementKind.REINTEGRATION, radio2, "MOREAU Léa")), journal().resume())
    }

    @Test
    fun `un refus ou un numero inconnu n ecrivent rien`() = runBlocking {
        val engine = tracking.loadEngine(folderId)

        val refus = listOf(
            engine.perceive(radio2, "DURAND Paul"),
            engine.reintegrate(radio1),
            engine.perceive("INCONNU", "DURAND Paul"),
            engine.reintegrate("INCONNU"),
            engine.perceive("   ", "DURAND Paul"),
        )

        assertEquals(
            listOf(
                StockOutcome.AlreadyOut(radio2, "MOREAU Léa"),
                StockOutcome.AlreadyIn(radio1),
                StockOutcome.Unknown("INCONNU"),
                StockOutcome.Unknown("INCONNU"),
                StockOutcome.Ignored,
            ),
            refus,
        )
        refus.forEach { assertFalse(tracking.persist(folderId, it)) }
        assertEquals(listOf(null, "MOREAU Léa", null), noms())
        assertTrue(journal().isEmpty())
        assertEquals(1L, db.folderDao().getById(folderId)!!.updatedAt)
    }

    @Test
    fun `le moteur part de l etat enregistre`() = runBlocking {
        tracking.persist(folderId, tracking.loadEngine(folderId).perceive(radio1, "DURAND Paul"))

        // Un nouveau scan recharge le stock : l'article percu tout a l'heure l'est toujours.
        val engine = tracking.loadEngine(folderId)

        assertEquals(StockOutcome.AlreadyOut(radio1, "DURAND Paul"), engine.perceive(radio1, "DUBOIS Hugo"))
        assertEquals(1, engine.inStockCount)
        assertEquals(2, engine.outCount)
    }

    @Test
    fun `un nom pose a la main s ecrit au journal`() = runBlocking {
        val item = db.scanItemDao().getByFolder(folderId).first { it.value == radio1 }

        scans.assignName(item, "  durand   Paul ")

        assertEquals("durand Paul", noms()[0])
        assertEquals(listOf(Triple(MovementKind.PERCEPTION, radio1, "durand Paul")), journal().resume())
        assertEquals(MovementOrigin.MANUAL, journal().single().origin)
    }

    @Test
    fun `un nom retire a la main est une reintegration`() = runBlocking {
        val item = db.scanItemDao().getByFolder(folderId).first { it.value == radio2 }

        scans.assignName(item, "")

        assertEquals(null, noms()[1])
        assertEquals(listOf(Triple(MovementKind.REINTEGRATION, radio2, "MOREAU Léa")), journal().resume())
    }

    @Test
    fun `un nom remplace a la main ecrit la reintegration puis la perception`() = runBlocking {
        val item = db.scanItemDao().getByFolder(folderId).first { it.value == radio2 }

        scans.assignName(item, "DUBOIS Hugo")

        assertEquals("DUBOIS Hugo", noms()[1])
        assertEquals(
            listOf(
                Triple(MovementKind.REINTEGRATION, radio2, "MOREAU Léa"),
                Triple(MovementKind.PERCEPTION, radio2, "DUBOIS Hugo"),
            ),
            journal().resume(),
        )
    }

    @Test
    fun `un nom inchange n ecrit rien`() = runBlocking {
        val item = db.scanItemDao().getByFolder(folderId).first { it.value == radio2 }

        scans.assignName(item, " MOREAU  Léa ")

        assertTrue(journal().isEmpty())
        assertEquals(1L, db.folderDao().getById(folderId)!!.updatedAt)
    }

    @Test
    fun `un import de noms ecrit un mouvement par nom pose`() = runBlocking {
        val plan = scans.planNameImport(
            folderId,
            listOf(
                NameRow(radio1, "DURAND Paul"),
                NameRow(radio2, "DUBOIS Hugo"),
                // Une case vide ne retire rien, donc n'ecrit rien.
                NameRow(radio3, ""),
            ),
        )

        assertEquals(2, scans.applyNameImport(folderId, plan))

        assertEquals(listOf("DURAND Paul", "DUBOIS Hugo", null), noms())
        assertEquals(
            setOf(
                Triple(MovementKind.PERCEPTION, radio1, "DURAND Paul"),
                Triple(MovementKind.REINTEGRATION, radio2, "MOREAU Léa"),
                Triple(MovementKind.PERCEPTION, radio2, "DUBOIS Hugo"),
            ),
            journal().resume().toSet(),
        )
        assertTrue(journal().all { it.origin == MovementOrigin.IMPORT })
    }

    @Test
    fun `l historique se lit du plus recent au plus ancien`() = runBlocking {
        val engine = tracking.loadEngine(folderId)
        tracking.persist(folderId, engine.perceive(radio1, "DURAND Paul"), at = 5_000)
        tracking.persist(folderId, engine.reintegrate(radio2), at = 6_000)
        tracking.persist(folderId, engine.reintegrate(radio1), at = 7_000)

        assertEquals(listOf(7_000L, 6_000L, 5_000L), tracking.observeMovements(folderId).first().map { it.movedAt })
        assertEquals(listOf(5_000L, 6_000L, 7_000L), journal().map { it.movedAt })
        assertEquals(3, tracking.observeMovementCount(folderId).first())
        assertEquals(3, tracking.movementCount(folderId))
    }

    @Test
    fun `supprimer un numero garde son historique`() = runBlocking {
        tracking.persist(folderId, tracking.loadEngine(folderId).perceive(radio1, "DURAND Paul"))
        val item = db.scanItemDao().getByFolder(folderId).first { it.value == radio1 }

        scans.delete(item)

        assertEquals(listOf(Triple(MovementKind.PERCEPTION, radio1, "DURAND Paul")), journal().resume())
    }

    @Test
    fun `supprimer le dossier supprime son journal`() = runBlocking {
        tracking.persist(folderId, tracking.loadEngine(folderId).perceive(radio1, "DURAND Paul"))
        // Un autre dossier, pour verifier que seul le journal du dossier supprime part.
        val autre = db.folderDao().insert(FolderEntity(name = "Gilets", createdAt = 1, updatedAt = 1))
        db.scanItemDao().insertIgnore(
            ScanItemEntity(folderId = autre, value = "G-1", rawValue = "G-1", mode = ScanMode.QR_CODE, scannedAt = 1),
        )
        tracking.persist(autre, tracking.loadEngine(autre).perceive("G-1", "DUBOIS Hugo"))

        FolderRepository(db.folderDao()).deleteById(folderId)

        assertTrue(journal().isEmpty())
        assertEquals(1, tracking.movementCount(autre))
    }

    @Test
    fun `celui qui a tout rendu reste propose a la saisie`() = runBlocking {
        val engine = tracking.loadEngine(folderId)
        tracking.persist(folderId, engine.perceive(radio1, "DURAND Paul"))
        tracking.persist(folderId, engine.reintegrate(radio1))

        val proposes = scans.observeAssignedNames().first()

        // DURAND Paul ne detient plus rien, mais il figure au journal.
        assertEquals(setOf("MOREAU Léa", "DURAND Paul"), proposes.toSet())
        assertEquals(proposes.size, proposes.toSet().size)
    }
}
