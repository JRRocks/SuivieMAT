package com.scanlist.app

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ShareArrival
import com.scanlist.app.data.repository.ShareDestination
import com.scanlist.app.data.repository.ShareRepository
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ShareFrames
import com.scanlist.app.scanner.DetectedCode
import com.scanlist.app.share.LinkFailure
import com.scanlist.app.share.PhoneLink
import com.scanlist.app.share.ReceiveEvent
import com.scanlist.app.share.SendEvent
import com.scanlist.app.ui.navigation.Routes
import com.scanlist.app.ui.share.ArrivalChoice
import com.scanlist.app.ui.share.ReceivePhase
import com.scanlist.app.ui.share.ReceiveViewModel
import com.scanlist.app.ui.share.SendPhase
import com.scanlist.app.ui.share.SendViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Deux telephones simules sur la meme machine : les vrais ecrans du partage (leurs
 * ViewModels), deux bases Room distinctes, et a la place de la radio un « air » qui
 * porte les morceaux de l'un a l'autre. Seule la liaison des services Google manque :
 * elle ne se verifie que sur deux vrais telephones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShareFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var phoneA: ScanListDatabase
    private lateinit var phoneB: ScanListDatabase

    /** Ce qui circule entre les deux telephones : le jeton annonce, puis les morceaux. */
    private class Air {
        val advertised = MutableStateFlow<Pair<String, List<ByteArray>>?>(null)
        val ack = CompletableDeferred<Unit>()
        var cutAfterFirstFrame = false
    }

    private class FakeLink(private val air: Air) : PhoneLink {
        override fun send(token: String, frames: List<ByteArray>): Flow<SendEvent> = flow {
            air.advertised.value = token to frames
            emit(SendEvent.Waiting)
            air.ack.await()
            emit(SendEvent.Sending(1f))
            emit(SendEvent.Sent)
        }

        override fun receive(token: String): Flow<ReceiveEvent> = flow {
            emit(ReceiveEvent.Searching)
            val (advertised, frames) = air.advertised.filterNotNull().first()
            // Un autre jeton : jamais relie, comme avec la vraie liaison.
            if (advertised != token) return@flow
            val assembler = ShareFrames.Assembler()
            frames.forEachIndexed { index, frame ->
                if (air.cutAfterFirstFrame && index == 1) {
                    emit(ReceiveEvent.Failed(LinkFailure.DISCONNECTED))
                    return@flow
                }
                when (val step = assembler.accept(frame)) {
                    is ShareFrames.Assembler.Step.Progress -> emit(ReceiveEvent.Receiving(step.received.toFloat() / step.count))
                    is ShareFrames.Assembler.Step.Complete -> {
                        air.ack.complete(Unit)
                        emit(ReceiveEvent.Received(step.block))
                    }
                    ShareFrames.Assembler.Step.Ignored -> Unit
                }
            }
        }
    }

    @Before
    fun preparer() {
        phoneA = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java).allowMainThreadQueries().build()
        phoneB = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun fermer() {
        phoneA.close()
        phoneB.close()
    }

    private fun repository(db: ScanListDatabase) =
        ShareRepository(db.folderDao(), db.scanItemDao(), db.movementDao(), db.comparisonDao(), db.shareDao(), FolderRepository(db.folderDao()))

    private fun attendre(quoi: String, condition: () -> Boolean) {
        val limite = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > limite) throw AssertionError("$quoi : rien apres 10 s")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Des numeros peu compressibles : 2 000 suffisent a remplir plusieurs morceaux. */
    private fun valeur(i: Int) = "BAT-" + java.util.UUID.nameUUIDFromBytes("$i".toByteArray())

    /** Sur A : « Batteries », 2 000 numeros dont 400 nommes, et leur journal. */
    private fun dossierSurA(count: Int = 2000): Long = runBlocking {
        val id = phoneA.folderDao().insert(
            FolderEntity(name = "Batteries", defaultScanMode = ScanMode.BARCODE, createdAt = 1, updatedAt = 1, barcodePattern = "^BAT"),
        )
        phoneA.scanItemDao().insertAllIgnore(
            List(count) { i ->
                ScanItemEntity(
                    folderId = id,
                    value = valeur(i),
                    rawValue = valeur(i),
                    mode = ScanMode.BARCODE,
                    scannedAt = 1000L + i,
                    assignedName = if (i < count / 5) "NOM${i % 40} Prénom" else null,
                )
            },
        )
        phoneA.movementDao().insertAll(
            List(count / 5) { i ->
                MovementEntity(
                    folderId = id,
                    value = valeur(i),
                    kind = MovementKind.PERCEPTION,
                    name = "NOM${i % 40} Prénom",
                    movedAt = 5000L + i,
                    origin = MovementOrigin.SCAN,
                )
            },
        )
        id
    }

    private fun envoyer(air: Air, folderId: Long): SendViewModel {
        val sender = SendViewModel(SavedStateHandle(mapOf(Routes.ARG_FOLDER_ID to folderId)), repository(phoneA), FakeLink(air))
        attendre("code affiche") { sender.state.value.invite != null }
        sender.start()
        attendre("annonce") { air.advertised.value != null }
        return sender
    }

    @Test
    fun `un dossier passe d un telephone a l autre, a l identique`() {
        val air = Air()
        val folderId = dossierSurA()
        val sender = envoyer(air, folderId)
        // Les gros dossiers partent en plusieurs morceaux.
        assertTrue(air.advertised.value!!.second.size > 1)

        val receiver = ReceiveViewModel(repository(phoneB), FakeLink(air))
        // La camera voit d'abord une etiquette : rien ne se passe.
        receiver.onCodes(listOf(DetectedCode("BAT-2024-0001", "CODE_128")))
        assertEquals(ReceivePhase.Aiming, receiver.phase.value)
        receiver.onCodes(listOf(DetectedCode(sender.state.value.invite!!, "QR_CODE")))

        attendre("resume") { receiver.phase.value is ReceivePhase.Arrival }
        attendre("envoye") { sender.state.value.phase == SendPhase.Sent }
        val arrival = (receiver.phase.value as ReceivePhase.Arrival).arrival as ShareArrival.Folder
        assertEquals(null, arrival.existingId)

        // Rien n'est ecrit avant « Importer ».
        assertEquals(0, runBlocking { phoneB.folderDao().observeAll().first().size })
        receiver.confirm(ArrivalChoice.NEW)
        attendre("dossier ecrit") { receiver.destination.value != null }
        val newId = (receiver.destination.value as ShareDestination.Folder).folderId

        runBlocking {
            assertEquals(
                phoneA.scanItemDao().getByFolder(folderId).map { Triple(it.value, it.assignedName, it.scannedAt) }.sortedBy { it.first },
                phoneB.scanItemDao().getByFolder(newId).map { Triple(it.value, it.assignedName, it.scannedAt) }.sortedBy { it.first },
            )
            assertEquals(
                phoneA.movementDao().getByFolder(folderId).map { listOf(it.value, it.kind, it.name, it.movedAt, it.origin) },
                phoneB.movementDao().getByFolder(newId).map { listOf(it.value, it.kind, it.name, it.movedAt, it.origin) },
            )
            val received = phoneB.folderDao().getById(newId)!!
            assertEquals("Batteries", received.name)
            assertEquals(ScanMode.BARCODE, received.defaultScanMode)
            assertEquals("^BAT", received.barcodePattern)
        }
    }

    @Test
    fun `une liaison coupee avant la fin n ecrit rien`() {
        val air = Air().apply { cutAfterFirstFrame = true }
        val sender = envoyer(air, dossierSurA())
        val receiver = ReceiveViewModel(repository(phoneB), FakeLink(air))
        receiver.onCodes(listOf(DetectedCode(sender.state.value.invite!!, "QR_CODE")))
        attendre("coupure") { receiver.phase.value is ReceivePhase.Cut }
        assertEquals(0, runBlocking { phoneB.folderDao().observeAll().first().size })
        // « Recommencer » : la camera cherche de nouveau.
        receiver.retry()
        assertEquals(ReceivePhase.Aiming, receiver.phase.value)
    }

    @Test
    fun `un code d une autre version demande de mettre a jour, sans liaison`() {
        val receiver = ReceiveViewModel(repository(phoneB), FakeLink(Air()))
        receiver.onCodes(listOf(DetectedCode("SUIVIEMAT;2;ABCDEFGHJKMN;D;Batteries", "QR_CODE")))
        assertTrue(receiver.phase.value is ReceivePhase.OtherVersion)
    }

    @Test
    fun `recu sous un nom deja pris, la fusion se choisit et rien n est double`() {
        val air = Air()
        val folderId = dossierSurA(count = 50)
        // B a deja recu ce dossier une premiere fois.
        runBlocking {
            val first = repository(phoneB).arrival(repository(phoneA).outgoingFolder(folderId)!!)
            repository(phoneB).receiveAsNew(first)
        }
        val sender = envoyer(air, folderId)
        val receiver = ReceiveViewModel(repository(phoneB), FakeLink(air))
        receiver.onCodes(listOf(DetectedCode(sender.state.value.invite!!, "QR_CODE")))
        attendre("resume") { receiver.phase.value is ReceivePhase.Arrival }
        val arrival = (receiver.phase.value as ReceivePhase.Arrival).arrival as ShareArrival.Folder
        assertEquals("Batteries (2)", arrival.newName)
        assertTrue(!arrival.merge!!.hasChanges)

        receiver.confirm(ArrivalChoice.MERGE)
        attendre("fusion ecrite") { receiver.destination.value != null }
        runBlocking {
            val id = (receiver.destination.value as ShareDestination.Folder).folderId
            assertEquals(50, phoneB.scanItemDao().getByFolder(id).size)
            assertEquals(10, phoneB.movementDao().getByFolder(id).size)
            assertEquals(1, phoneB.folderDao().observeAll().first().size)
        }
    }
}
