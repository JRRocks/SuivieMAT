package com.scanlist.app

import android.app.Application
import android.content.Context
import android.os.Looper
import android.os.Vibrator
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.prefs.SettingsDataStore
import com.scanlist.app.data.repository.CompareRepository
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.RegexRuleRepository
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.scanner.DetectedNfcTag
import com.scanlist.app.scanner.ScanFeedback
import com.scanlist.app.ui.navigation.Routes
import com.scanlist.app.ui.scan.ScanEvent
import com.scanlist.app.ui.scan.ScanViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Le scan du suivi de bout en bout, de la lecture a la base (decision 38) : le vrai
 * ViewModel de l'ecran de scan, une vraie base Room. Les lectures arrivent par la voie
 * NFC, la seule qui s'appelle sans camera ; les lectures repetees de la camera sont
 * couvertes par ScanConsensusTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ScanTrackingViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var folders: FolderRepository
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
        folders = FolderRepository(db.folderDao())
        scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        tracking = TrackingRepository(db.movementDao(), db.scanItemDao(), db.folderDao())
        folderId = db.folderDao().insert(
            FolderEntity(name = "Radios", defaultScanMode = ScanMode.OCR, createdAt = 1, updatedAt = 1),
        )
        // Deux articles en stock, un deja au nom de quelqu'un.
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

    private fun ecran(kind: MovementKind?): ScanViewModel {
        val arguments = mutableMapOf<String, Any?>(
            Routes.ARG_MODE to ScanMode.NFC.name,
            Routes.ARG_FOLDER_ID to folderId,
            Routes.ARG_SESSION_ID to Routes.NO_ID,
        )
        if (kind != null) arguments[Routes.ARG_TRACKING] = kind.name
        val vm = ScanViewModel(
            SavedStateHandle(arguments),
            scans,
            folders,
            RegexRuleRepository(db.regexRuleDao()),
            CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders),
            tracking,
            SettingsDataStore(context),
            ScanFeedback(context),
        )
        // L'ouverture de l'ecran : le nom du dossier arrive quand la base a repondu.
        attendre("ouverture") { vm.folderName.value != null }
        return vm
    }

    private fun lire(vm: ScanViewModel, value: String) = vm.onNfcTagRead(DetectedNfcTag(value, "UID"))

    /** Laisse tourner les coroutines du ViewModel jusqu'a ce que [condition] soit vraie. */
    private fun attendre(quoi: String, condition: () -> Boolean) {
        val limite = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > limite) throw AssertionError("$quoi : rien apres 10 s")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Laisse le temps a une ecriture qui ne doit pas avoir lieu de se produire quand meme. */
    private fun laisserPasser() {
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Vrai si le telephone a vibre depuis le debut du test (temoin : ScanFeedbackSilenceTest). */
    private fun aVibre(): Boolean {
        val vibreur = shadowOf(context.getSystemService(Vibrator::class.java))
        return vibreur.isVibrating || vibreur.milliseconds != 0L || vibreur.pattern != null
    }

    private fun noms(): List<String?> = runBlocking { scans.getItems(folderId).map { it.assignedName } }

    private fun journal(): List<MovementEntity> = runBlocking { tracking.getMovements(folderId) }

    private fun List<MovementEntity>.resume() = map { Triple(it.kind, it.value, it.name) }

    @Test
    fun `en perception rien ne se lit tant que le nom n est pas donne`() {
        val vm = ecran(MovementKind.PERCEPTION)

        assertTrue(vm.askingHolder.value)
        assertNull(vm.holder.value)
        lire(vm, radio1)
        laisserPasser()

        assertEquals(listOf(null, "MOREAU Léa", null), noms())
        assertTrue(journal().isEmpty())
        assertNull(vm.lastEvent.value)
    }

    @Test
    fun `un nom puis les articles a la chaine partent tous a ce nom`() {
        val vm = ecran(MovementKind.PERCEPTION)
        val avant = System.currentTimeMillis()

        vm.setHolder("  durand   Paul ")
        assertEquals("durand Paul", vm.holder.value)
        assertFalse(vm.askingHolder.value)
        lire(vm, radio1)
        attendre("premiere perception") { vm.tracked.value.size == 1 }
        assertEquals(ScanEvent.Perceived(radio1, 1), vm.lastEvent.value)
        lire(vm, radio3)
        attendre("seconde perception") { vm.tracked.value.size == 2 }
        val apres = System.currentTimeMillis()

        assertEquals(listOf("durand Paul", "MOREAU Léa", "durand Paul"), noms())
        assertEquals(
            listOf(
                Triple(MovementKind.PERCEPTION, radio1, "durand Paul"),
                Triple(MovementKind.PERCEPTION, radio3, "durand Paul"),
            ),
            journal().resume(),
        )
        assertTrue(journal().all { it.origin == MovementOrigin.SCAN })
        // La date est celle de la lecture.
        assertTrue(journal().all { it.movedAt in avant..apres })
        // Le tiroir montre le dernier mouvement en tete.
        assertEquals(listOf(radio3, radio1), vm.tracked.value.map { it.value })
        assertEquals(ScanEvent.Perceived(radio3, 1), vm.lastEvent.value)
    }

    @Test
    fun `changer de personne suspend la lecture puis attribue au nouveau nom`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")
        lire(vm, radio1)
        attendre("perception") { vm.tracked.value.size == 1 }

        vm.askHolder()
        assertTrue(vm.askingHolder.value)
        // Fenetre ouverte : un article qui passe dans le champ ne part a personne.
        lire(vm, radio3)
        laisserPasser()
        assertEquals(1, journal().size)

        vm.setHolder("DUBOIS Hugo")
        lire(vm, radio3)
        attendre("perception au nouveau nom") { vm.tracked.value.size == 2 }

        assertEquals(listOf("DURAND Paul", "MOREAU Léa", "DUBOIS Hugo"), noms())
        assertEquals(listOf("DUBOIS Hugo", "DURAND Paul"), vm.tracked.value.map { it.name })
    }

    @Test
    fun `fermer la fenetre sans nom met fin a la perception`() {
        val vm = ecran(MovementKind.PERCEPTION)

        // Faux : l'ecran doit se fermer, aucune perception n'a lieu sans nom.
        assertFalse(vm.dismissHolder())
        lire(vm, radio1)
        laisserPasser()
        assertTrue(journal().isEmpty())
    }

    @Test
    fun `fermer la fenetre de changement garde le nom en cours`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")

        vm.askHolder()
        assertTrue(vm.dismissHolder())
        lire(vm, radio1)
        attendre("perception") { vm.tracked.value.size == 1 }

        assertEquals("DURAND Paul", noms()[0])
    }

    @Test
    fun `un nom vide ne ferme pas la fenetre`() {
        val vm = ecran(MovementKind.PERCEPTION)

        vm.setHolder("   ")

        assertTrue(vm.askingHolder.value)
        assertNull(vm.holder.value)
    }

    @Test
    fun `un article deja percu ne change pas de main`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")

        lire(vm, radio2)
        laisserPasser()

        assertEquals("MOREAU Léa", noms()[1])
        assertTrue(journal().isEmpty())
        assertTrue(vm.tracked.value.isEmpty())
    }

    // ----------------------------------------- numero absent du dossier

    private val inconnu = "000 000 271 604 400 C"

    @Test
    fun `un numero absent du dossier attend une confirmation et rien n est ecrit`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")

        lire(vm, inconnu)
        attendre("fenetre de confirmation") { vm.pendingAddition.value != null }

        assertEquals(inconnu, vm.pendingAddition.value!!.value)
        assertEquals("DURAND Paul", vm.pendingAddition.value!!.name)
        assertEquals(3, noms().size)
        assertTrue(journal().isEmpty())
        // Fenetre ouverte : rien d'autre ne se lit.
        lire(vm, radio1)
        laisserPasser()
        assertEquals(listOf(null, "MOREAU Léa", null), noms())
    }

    @Test
    fun `confirmer ajoute le numero au dossier puis le fait percevoir`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")
        lire(vm, " 000 000  271 604 400 C ")
        attendre("fenetre de confirmation") { vm.pendingAddition.value != null }

        vm.confirmAddition()
        attendre("perception du numero ajoute") { vm.tracked.value.size == 1 }

        assertNull(vm.pendingAddition.value)
        val items = runBlocking { scans.getItems(folderId) }
        // Entre dans le dossier comme une capture : mis en forme, avec le mode du scan.
        val ajoute = items.single { it.value == inconnu }
        assertEquals(ScanMode.NFC, ajoute.mode)
        assertEquals("UID", ajoute.symbology)
        assertEquals("DURAND Paul", ajoute.assignedName)
        assertEquals(listOf(Triple(MovementKind.PERCEPTION, inconnu, "DURAND Paul")), journal().resume())
        assertEquals(ScanEvent.Perceived(inconnu, 1), vm.lastEvent.value)
        // La lecture a repris : l'article suivant part au meme nom.
        lire(vm, radio1)
        attendre("perception suivante") { vm.tracked.value.size == 2 }
        assertEquals("DURAND Paul", noms()[0])
    }

    @Test
    fun `annuler n ajoute rien et la lecture reprend`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")
        lire(vm, inconnu)
        attendre("fenetre de confirmation") { vm.pendingAddition.value != null }

        vm.dismissAddition()

        assertNull(vm.pendingAddition.value)
        laisserPasser()
        assertEquals(3, noms().size)
        assertTrue(journal().isEmpty())
        // Le numero encore dans le champ ne rouvre pas la fenetre a l'instant.
        lire(vm, inconnu)
        laisserPasser()
        assertNull(vm.pendingAddition.value)
        // Un article du dossier, lui, se lit de nouveau.
        lire(vm, radio1)
        attendre("perception") { vm.tracked.value.size == 1 }
    }

    @Test
    fun `l article ajoute part a la personne en cours au moment de la lecture`() {
        val vm = ecran(MovementKind.PERCEPTION)
        vm.setHolder("DURAND Paul")
        lire(vm, inconnu)
        attendre("fenetre de confirmation") { vm.pendingAddition.value != null }
        val lecture = vm.pendingAddition.value!!.at

        vm.confirmAddition()
        attendre("perception") { vm.tracked.value.size == 1 }

        // La date du mouvement est celle de la lecture, pas celle de l'appui.
        assertEquals(lecture, journal().single().movedAt)
        assertEquals("DURAND Paul", journal().single().name)
    }

    @Test
    fun `en reintegration un numero absent du dossier n ouvre aucune fenetre`() {
        val vm = ecran(MovementKind.REINTEGRATION)

        lire(vm, inconnu)
        laisserPasser()

        assertNull(vm.pendingAddition.value)
        assertEquals(3, noms().size)
    }

    @Test
    fun `une lecture refusee ne laisse aucun signe`() {
        val perception = ecran(MovementKind.PERCEPTION)
        perception.setHolder("DURAND Paul")
        lire(perception, radio2)
        laisserPasser()
        // Ni bandeau, ni fenetre, ni vibration : « un refus ne fait rien ».
        assertNull(perception.lastEvent.value)
        assertNull(perception.pendingAddition.value)
        assertFalse(aVibre())

        val reintegration = ecran(MovementKind.REINTEGRATION)
        lire(reintegration, radio1)
        lire(reintegration, inconnu)
        laisserPasser()
        assertNull(reintegration.lastEvent.value)
        assertFalse(aVibre())
    }

    @Test
    fun `en reintegration l article lu rentre en stock sans demander de nom`() {
        val vm = ecran(MovementKind.REINTEGRATION)

        assertFalse(vm.askingHolder.value)
        lire(vm, radio2)
        attendre("reintegration") { vm.tracked.value.size == 1 }

        assertEquals(listOf<String?>(null, null, null), noms())
        assertEquals(listOf(Triple(MovementKind.REINTEGRATION, radio2, "MOREAU Léa")), journal().resume())
        assertEquals(ScanEvent.Reintegrated(radio2, 1), vm.lastEvent.value)
        // Le tiroir garde le nom de celle qui a rendu l'article.
        assertEquals("MOREAU Léa", vm.tracked.value.single().name)
    }

    @Test
    fun `en reintegration un article en stock ou inconnu ne bouge pas`() {
        val vm = ecran(MovementKind.REINTEGRATION)

        lire(vm, radio1)
        lire(vm, "INCONNU")
        laisserPasser()

        assertEquals(listOf(null, "MOREAU Léa", null), noms())
        assertTrue(journal().isEmpty())
        assertEquals(3, noms().size)
    }

    @Test
    fun `changer de nom n a pas de sens en reintegration`() {
        val vm = ecran(MovementKind.REINTEGRATION)

        vm.askHolder()

        assertFalse(vm.askingHolder.value)
    }

    @Test
    fun `hors du suivi le scan remplit le dossier comme avant`() {
        val vm = ecran(null)

        assertFalse(vm.isTracking)
        assertFalse(vm.askingHolder.value)
        lire(vm, "000 000 271 604 400 C")
        attendre("capture") { vm.lastEvent.value != null }

        // Une ligne de plus, sans nom, et rien au journal.
        assertEquals(ScanEvent.Saved("000 000 271 604 400 C"), vm.lastEvent.value)
        assertEquals(4, noms().size)
        assertNull(noms().last())
        assertTrue(journal().isEmpty())
        assertTrue(vm.tracked.value.isEmpty())
    }
}
