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
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.prefs.SettingsDataStore
import com.scanlist.app.data.repository.CompareRepository
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.RegexRuleRepository
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVibrator

/**
 * Une lecture qui ne change rien ne fait rien (decision 39) : ni son, ni vibration. Le
 * vrai ViewModel de l'ecran de scan et le vrai ScanFeedback, la vibration etant relevee
 * sur le vibreur du telephone simule.
 *
 * Chaque silence a son temoin : un test voisin prouve que la meme mesure voit bien la
 * vibration d'un scan reussi. Sans lui, un test qui ne saurait rien voir passerait
 * toujours.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ScanFeedbackSilenceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var folders: FolderRepository
    private lateinit var scans: ScanRepository
    private lateinit var compare: CompareRepository
    private var folderId = 0L
    private var sessionId = 0L

    private val connu = "000 000 271 604 318 C"
    private val nouveau = "000 000 271 604 400 C"

    @Before
    fun preparer() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        folders = FolderRepository(db.folderDao())
        scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        compare = CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders)
        folderId = db.folderDao().insert(
            FolderEntity(name = "Radios", defaultScanMode = ScanMode.NFC, createdAt = 1, updatedAt = 1),
        )
        db.scanItemDao().insertIgnore(
            ScanItemEntity(
                folderId = folderId,
                value = connu,
                rawValue = connu,
                mode = ScanMode.NFC,
                scannedAt = 1_000L,
            ),
        )
        // La liste de reference de la comparaison : le seul numero du dossier.
        sessionId = compare.createFromFolder(folderId)!!
        ShadowVibrator.reset()
    }

    @After
    fun fermer() {
        db.close()
    }

    private fun ecran(comparaison: Boolean): ScanViewModel {
        val vm = ScanViewModel(
            SavedStateHandle(
                mapOf(
                    Routes.ARG_MODE to ScanMode.NFC.name,
                    Routes.ARG_FOLDER_ID to if (comparaison) Routes.NO_ID else folderId,
                    Routes.ARG_SESSION_ID to if (comparaison) sessionId else Routes.NO_ID,
                ),
            ),
            scans,
            folders,
            RegexRuleRepository(db.regexRuleDao()),
            compare,
            TrackingRepository(db.movementDao(), db.scanItemDao(), db.folderDao()),
            SettingsDataStore(context),
            ScanFeedback(context),
        )
        attendre("ouverture") {
            if (comparaison) vm.sessionName.value != null else vm.folderName.value != null
        }
        return vm
    }

    /** Lit [value] et attend que l'ecran en ait tire son verdict. */
    private fun lire(vm: ScanViewModel, value: String): ScanEvent? {
        vm.onNfcTagRead(DetectedNfcTag(value, "UID"))
        attendre("verdict de $value") { vm.lastEvent.value != null }
        return vm.lastEvent.value
    }

    private fun attendre(quoi: String, condition: () -> Boolean) {
        val limite = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > limite) throw AssertionError("$quoi : rien apres 10 s")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Vrai si le telephone a vibre, d'une impulsion ou d'un motif, depuis la remise a zero. */
    private fun aVibre(): Boolean {
        val vibreur = shadowOf(context.getSystemService(Vibrator::class.java))
        return vibreur.isVibrating || vibreur.milliseconds != 0L || vibreur.pattern != null
    }

    @Test
    fun `temoin - un numero enregistre vibre`() {
        assertEquals(ScanEvent.Saved(nouveau), lire(ecran(comparaison = false), nouveau))
        assertTrue(aVibre())
    }

    @Test
    fun `un doublon ne vibre pas`() {
        assertEquals(ScanEvent.Duplicate(connu), lire(ecran(comparaison = false), connu))
        assertFalse(aVibre())
    }

    @Test
    fun `temoin - en comparaison une entree validee vibre`() {
        assertEquals(ScanEvent.Matched(connu), lire(ecran(comparaison = true), connu))
        assertTrue(aVibre())
    }

    @Test
    fun `en comparaison une entree deja validee ne vibre pas`() {
        // Un premier passage la valide, et vibre : la mesure repart de zero ensuite.
        assertEquals(ScanEvent.Matched(connu), lire(ecran(comparaison = true), connu))
        ShadowVibrator.reset()

        assertEquals(ScanEvent.AlreadyMatched(connu), lire(ecran(comparaison = true), connu))
        assertFalse(aVibre())
    }

    @Test
    fun `en comparaison une valeur hors liste ne vibre pas`() {
        assertEquals(ScanEvent.OutOfList(nouveau), lire(ecran(comparaison = true), nouveau))
        assertFalse(aVibre())
    }
}
