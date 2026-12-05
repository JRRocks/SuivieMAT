package com.scanlist.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.csv.FolderCsv
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.CompareRepository
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ShareArrival
import com.scanlist.app.data.repository.ShareDestination
import com.scanlist.app.data.repository.ShareRepository
import com.scanlist.app.domain.model.CompareSourceKind
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ShareCodec
import com.scanlist.app.domain.share.SharedComparison
import com.scanlist.app.domain.share.SharedPayload
import com.scanlist.app.domain.share.SharedReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ce qui arrive d'un fichier ou d'un autre telephone, ecrit dans une vraie base Room en
 * memoire (decisions 44 a 46) : rien n'est perdu, rien n'est efface du journal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShareRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var folders: FolderRepository
    private lateinit var share: ShareRepository
    private lateinit var compares: CompareRepository

    @Before
    fun preparer() {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java).allowMainThreadQueries().build()
        folders = FolderRepository(db.folderDao())
        share = ShareRepository(db.folderDao(), db.scanItemDao(), db.movementDao(), db.comparisonDao(), db.shareDao(), folders)
        compares = CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders)
    }

    @After
    fun fermer() {
        db.close()
    }

    /** Un dossier « Batteries » : deux numeros, l'un percu par DURAND Paul a 100. */
    private fun dossierLocal(): Long = runBlocking {
        val id = db.folderDao().insert(
            FolderEntity(name = "Batteries", defaultScanMode = ScanMode.BARCODE, createdAt = 1, updatedAt = 1, barcodePattern = "^BAT"),
        )
        db.scanItemDao().insertIgnore(ScanItemEntity(folderId = id, value = "BAT-1", rawValue = "BAT-1", mode = ScanMode.BARCODE, scannedAt = 10, assignedName = "DURAND Paul"))
        db.scanItemDao().insertIgnore(ScanItemEntity(folderId = id, value = "BAT-2", rawValue = "BAT-2", mode = ScanMode.BARCODE, scannedAt = 11))
        db.movementDao().insertAll(
            listOf(MovementEntity(folderId = id, value = "BAT-1", kind = MovementKind.PERCEPTION, name = "DURAND Paul", movedAt = 100, origin = MovementOrigin.SCAN)),
        )
        id
    }

    @Test
    fun `un fichier importe devient un dossier, ses noms ecrits avec leur ligne de journal`() = runBlocking {
        val rows = (FolderCsv.parse("valeur;nom;mode\nBAT  7;  dubois   hugo ;Code-barres\nBAT 8;;Code-barres\nBAT  7;x;Code-barres\n") as FolderCsv.Result.Rows).rows
        val review = share.reviewCsv("inventaire-magasin.csv", rows)
        assertEquals("inventaire-magasin", review.folderName)
        assertEquals(2, review.itemCount)
        assertEquals(1, review.namedCount)

        val id = share.importCsv(review)
        val folder = db.folderDao().getById(id)!!
        assertEquals("inventaire-magasin", folder.name)
        assertEquals(ScanMode.BARCODE, folder.defaultScanMode)
        val items = db.scanItemDao().getByFolder(id).sortedBy { it.value }
        assertEquals(listOf("BAT 7", "BAT 8"), items.map { it.value })
        val holder = items.first().assignedName
        assertNotNull(holder)
        val journal = db.movementDao().getByFolder(id)
        assertEquals(1, journal.size)
        assertEquals(MovementKind.PERCEPTION, journal.single().kind)
        assertEquals(MovementOrigin.IMPORT, journal.single().origin)
        assertEquals(holder, journal.single().name)
    }

    @Test
    fun `un dossier recu sous un nom pris arrive a cote, a l identique`() = runBlocking {
        val local = dossierLocal()
        val payload = share.outgoingFolder(local)!!
        // Il passe par les octets, comme sur la liaison.
        val received = (ShareCodec.decode(ShareCodec.encode(payload)) as ShareCodec.Decoded.Ok).payload

        val arrival = share.arrival(received) as ShareArrival.Folder
        assertEquals(local, arrival.existingId)
        assertEquals("Batteries (2)", arrival.newName)

        val copy = (share.receiveAsNew(arrival) as ShareDestination.Folder).folderId
        val folder = db.folderDao().getById(copy)!!
        assertEquals("Batteries (2)", folder.name)
        assertEquals(ScanMode.BARCODE, folder.defaultScanMode)
        assertEquals("^BAT", folder.barcodePattern)
        assertEquals(
            db.scanItemDao().getByFolder(local).map { it.value to it.assignedName },
            db.scanItemDao().getByFolder(copy).map { it.value to it.assignedName },
        )
        assertEquals(1, db.movementDao().getByFolder(copy).size)
        // L'original n'a pas bouge.
        assertEquals(2, db.scanItemDao().getByFolder(local).size)
    }

    @Test
    fun `une fusion ajoute les numeros et le journal, et le dernier mouvement gagne`() = runBlocking {
        val local = dossierLocal()
        val other = (share.outgoingFolder(local)!!).folder.let { folder ->
            folder.copy(
                items = folder.items + folder.items.first().copy(value = "BAT-3", rawValue = "BAT-3", assignedName = null),
                movements = folder.movements + listOf(
                    com.scanlist.app.domain.share.SharedMovement("BAT-1", MovementKind.REINTEGRATION, "DURAND Paul", 200, MovementOrigin.SCAN),
                    com.scanlist.app.domain.share.SharedMovement("BAT-2", MovementKind.PERCEPTION, "MOREAU Léa", 300, MovementOrigin.SCAN),
                ),
            )
        }
        val arrival = share.arrival(SharedPayload.Folder(other)) as ShareArrival.Folder
        val plan = arrival.merge!!
        assertEquals(1, plan.newItems.size)
        assertEquals(2, plan.newMovements.size)
        assertEquals(2, plan.holderUpdates.size)

        share.merge(arrival)
        val items = db.scanItemDao().getByFolder(local).associate { it.value to it.assignedName }
        assertEquals(mapOf("BAT-1" to null, "BAT-2" to "MOREAU Léa", "BAT-3" to null), items)
        val journal = db.movementDao().getByFolder(local)
        assertEquals(3, journal.size)
        // La ligne d'origine est toujours la, en tete.
        assertEquals(100L, journal.first().movedAt)

        // Recevoir une seconde fois la meme chose ne change plus rien.
        val again = share.arrival(SharedPayload.Folder(other)) as ShareArrival.Folder
        assertTrue(!again.merge!!.hasChanges)
    }

    @Test
    fun `une comparaison recue en fusion fait passer ses verts`() = runBlocking {
        val local = dossierLocal()
        val sessionId = compares.createFromFolder(local)!!
        val incoming = SharedComparison(
            name = db.comparisonDao().getSession(sessionId)!!.name,
            createdAt = 5,
            scanMode = ScanMode.BARCODE,
            ocrPattern = null,
            ocrGroupIndex = 0,
            references = listOf(
                SharedReference("BAT-1", null, ReferenceState.FOUND, 777),
                SharedReference("BAT-2", null, ReferenceState.MISSING, null),
            ),
        )
        val arrival = share.arrival(SharedPayload.Comparison(incoming)) as ShareArrival.Comparison
        assertEquals(sessionId, arrival.existingId)
        assertEquals(1, arrival.merge!!.turnedGreen.size)
        assertEquals(1, arrival.merge!!.remainingMissing)

        share.merge(arrival)
        val states = db.comparisonDao().getReferences(sessionId).associate { it.value to it.state }
        assertEquals(mapOf("BAT-1" to ReferenceState.FOUND, "BAT-2" to ReferenceState.MISSING), states)
    }

    @Test
    fun `une comparaison recue arrive seule dans Comparer, avec ses rouges et ses verts`() = runBlocking {
        val incoming = SharedComparison(
            name = "Comparaison Radios",
            createdAt = 5,
            scanMode = ScanMode.OCR,
            ocrPattern = "R-\\d{4}",
            ocrGroupIndex = 0,
            references = listOf(
                SharedReference("R-4801", "Rack A", ReferenceState.FOUND, 777),
                SharedReference("R-4802", null, ReferenceState.MISSING, null),
            ),
        )
        val arrival = share.arrival(SharedPayload.Comparison(incoming)) as ShareArrival.Comparison
        assertNull(arrival.existingId)
        val sessionId = (share.receiveAsNew(arrival) as ShareDestination.Comparison).sessionId
        val session = db.comparisonDao().getSession(sessionId)!!
        assertEquals("Comparaison Radios", session.name)
        assertEquals(CompareSourceKind.LOCAL_FOLDER, session.sourceKind)
        assertEquals(ScanMode.OCR, session.scanMode)
        assertEquals("R-\\d{4}", session.ocrPattern)
        val refs = db.comparisonDao().getReferences(sessionId).associate { it.value to (it.state to it.matchedAt) }
        assertEquals(mapOf("R-4801" to (ReferenceState.FOUND to 777L), "R-4802" to (ReferenceState.MISSING to null)), refs)
        // Une seconde reception du meme nom propose « (2) ».
        assertEquals("Comparaison Radios (2)", (share.arrival(SharedPayload.Comparison(incoming)) as ShareArrival.Comparison).newName)
    }
}
