package com.scanlist.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.csv.ScanCsvBuilder
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.ui.folders.NameImportViewModel
import com.scanlist.app.ui.navigation.Routes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.charset.Charset

/**
 * L'import des noms de bout en bout, du fichier choisi a la base : lecture par le
 * ContentResolver, resume, confirmation, ecriture. Seul le selecteur de fichiers
 * d'Android n'est pas la.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NameImportViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var scans: ScanRepository
    private var folderId = 0L

    @Before
    fun preparer() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        folderId = db.folderDao().insert(FolderEntity(name = "Radios", createdAt = 1, updatedAt = 1))
        listOf(
            "000 000 271 604 318 C" to "DURAND Paul",
            "000 000 271 604 325 C" to "LEFEBVRE Jean-Baptiste",
            "000 000 271 604 349 C" to null,
        ).forEachIndexed { index, (value, name) ->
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

    private fun viewModel() = NameImportViewModel(
        SavedStateHandle(mapOf(Routes.ARG_FOLDER_ID to folderId)),
        context,
        scans,
    )

    private fun fichier(nom: String, octets: ByteArray): Uri {
        val uri = Uri.parse("content://documents.test/document/$nom")
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(octets))
        return uri
    }

    /** Laisse tourner les coroutines du ViewModel jusqu'a ce que [condition] soit vraie. */
    private fun attendre(quoi: String, condition: () -> Boolean) {
        val limite = System.currentTimeMillis() + 10_000
        while (!condition()) {
            if (System.currentTimeMillis() > limite) throw AssertionError("$quoi : rien apres 10 s")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun noms(): List<String?> = runBlocking {
        scans.getItems(folderId).map { it.assignedName }
    }

    /** Le fichier du dossier tel qu'un tableur le rend : noms changes, Windows-1252. */
    private fun fichierComplete(): ByteArray = runBlocking {
        val lignes = ScanCsvBuilder.build(scans.getItems(folderId))
            .removePrefix("﻿")
            .trimEnd()
            .split("\r\n")
            .toMutableList()
        lignes[2] = lignes[2].replace("LEFEBVRE Jean-Baptiste", "MARTIN Zoé")
        lignes[3] = lignes[3].replace("349 C;;", "349 C;MOREAU Léa;")
        lignes += "000 000 271 604 402 C;DUBOIS Hugo;;;"
        lignes.joinToString("\r\n", postfix = "\r\n").toByteArray(Charset.forName("windows-1252"))
    }

    @Test
    fun `un fichier complete ouvre le resume puis ecrit les noms a la confirmation`() {
        val vm = viewModel()

        vm.open(fichier("Radios.csv", fichierComplete()))
        attendre("resume") { vm.review.value != null }

        val review = vm.review.value!!
        assertEquals("Radios.csv", review.fileName)
        assertEquals(listOf("MOREAU Léa"), review.plan.toAdd.map { it.newName })
        assertEquals(listOf("MARTIN Zoé"), review.plan.toReplace.map { it.newName })
        assertEquals(listOf("000 000 271 604 402 C"), review.plan.unknownValues)
        // Rien n'est ecrit avant l'appui sur « Importer ».
        assertEquals(listOf("DURAND Paul", "LEFEBVRE Jean-Baptiste", null), noms())

        vm.confirm()
        attendre("import") { vm.imported.value != null }

        assertEquals(2, vm.imported.value)
        assertNull(vm.review.value)
        assertEquals(listOf("DURAND Paul", "MARTIN Zoé", "MOREAU Léa"), noms())
        // Le numero absent du dossier n'y est pas entre.
        assertEquals(3, noms().size)
    }

    @Test
    fun `annuler le resume n ecrit rien`() {
        val vm = viewModel()
        vm.open(fichier("Radios.csv", fichierComplete()))
        attendre("resume") { vm.review.value != null }

        vm.dismiss()

        assertNull(vm.review.value)
        assertEquals(listOf("DURAND Paul", "LEFEBVRE Jean-Baptiste", null), noms())
    }

    @Test
    fun `un classeur excel est refuse avec son message`() {
        val vm = viewModel()

        vm.open(fichier("Radios.xlsx", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)))
        attendre("refus") { vm.error.value != null }

        assertEquals(R.string.names_import_spreadsheet, vm.error.value)
        assertNull(vm.review.value)
    }

    @Test
    fun `un fichier sans colonne nom est refuse`() {
        val vm = viewModel()

        vm.open(fichier("ancien.csv", "valeur;mode;symbologie;date_scan\r\nA-1;OCR;;\r\n".toByteArray()))
        attendre("refus") { vm.error.value != null }

        assertEquals(R.string.names_import_no_column, vm.error.value)
    }

    @Test
    fun `un fichier vide ou introuvable est refuse sans planter`() {
        val vide = viewModel()
        vide.open(fichier("vide.csv", ByteArray(0)))
        attendre("refus du fichier vide") { vide.error.value != null }
        assertEquals(R.string.names_import_unreadable, vide.error.value)

        val introuvable = viewModel()
        introuvable.open(Uri.parse("content://documents.test/document/absent.csv"))
        attendre("refus du fichier introuvable") { introuvable.error.value != null }
        assertEquals(R.string.names_import_unreadable, introuvable.error.value)
    }

    @Test
    fun `le fichier d un autre dossier ne change rien et montre ses numeros inconnus`() {
        val vm = viewModel()

        vm.open(fichier("Gilets.csv", "valeur;nom\r\nG-1;MOREAU Léa\r\nG-2;\r\n".toByteArray()))
        attendre("resume") { vm.review.value != null }

        val plan = vm.review.value!!.plan
        assertEquals(false, plan.hasChanges)
        assertEquals(listOf("G-1", "G-2"), plan.unknownValues)
    }
}
