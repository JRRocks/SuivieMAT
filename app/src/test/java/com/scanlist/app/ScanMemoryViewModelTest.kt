package com.scanlist.app

import android.app.Application
import android.content.Context
import android.os.Looper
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
import com.scanlist.app.data.repository.RegexSaveResult
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.scan.RememberedFormula
import com.scanlist.app.domain.scan.ScanMemory
import com.scanlist.app.scanner.DetectedNfcTag
import com.scanlist.app.scanner.ScanFeedback
import com.scanlist.app.ui.navigation.Routes
import com.scanlist.app.ui.scan.ScanViewModel
import kotlinx.coroutines.flow.first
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
 * Chaque dossier retient son mode et sa formule (decision 40) : le vrai ViewModel de
 * l'ecran de scan sur une vraie base Room, ouvert puis rouvert comme le fait
 * « Reprendre le scan ».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ScanMemoryViewModelTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var folders: FolderRepository
    private lateinit var scans: ScanRepository
    private lateinit var rules: RegexRuleRepository
    private lateinit var compare: CompareRepository
    private lateinit var tracking: TrackingRepository
    private var cartes = 0L
    private var badges = 0L

    private val formuleCartes = "\\bM\\d{4}\\b"
    private val formuleRadios = "(\\d{3} ){5}[A-Z]"

    @Before
    fun preparer() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        folders = FolderRepository(db.folderDao())
        scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        rules = RegexRuleRepository(db.regexRuleDao())
        compare = CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders)
        tracking = TrackingRepository(db.movementDao(), db.scanItemDao(), db.folderDao())
        cartes = dossier("Cartes", ScanMode.OCR, "M4821")
        badges = dossier("Badges", ScanMode.NFC, "04A1B2C3")
    }

    @After
    fun fermer() {
        db.close()
    }

    private suspend fun dossier(name: String, mode: ScanMode, value: String): Long {
        val id = db.folderDao().insert(
            FolderEntity(name = name, defaultScanMode = mode, createdAt = 1, updatedAt = 1),
        )
        db.scanItemDao().insertIgnore(
            ScanItemEntity(folderId = id, value = value, rawValue = value, mode = mode, scannedAt = 1_000L),
        )
        return id
    }

    /** Ouvre l'ecran de scan, et attend que l'ouverture ait remis ce qui etait retenu. */
    private fun ouvrir(
        mode: ScanMode,
        folderId: Long = Routes.NO_ID,
        sessionId: Long = Routes.NO_ID,
        sens: MovementKind? = null,
        nom: String? = null,
    ): ScanViewModel {
        val arguments = mutableMapOf<String, Any?>(
            Routes.ARG_MODE to mode.name,
            Routes.ARG_FOLDER_ID to folderId,
            Routes.ARG_SESSION_ID to sessionId,
        )
        if (sens != null) arguments[Routes.ARG_TRACKING] = sens.name
        if (nom != null) arguments[Routes.ARG_HOLDER] = nom
        val vm = ScanViewModel(
            SavedStateHandle(arguments),
            scans,
            folders,
            rules,
            compare,
            tracking,
            SettingsDataStore(context),
            ScanFeedback(context),
        )
        attendre("ouverture") { vm.memoryReady.value }
        return vm
    }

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

    private fun retenu(folderId: Long): ScanMemory = runBlocking { folders.getById(folderId)!!.scanMemory() }

    private fun formule(folderId: Long, mode: ScanMode): String? = retenu(folderId).formulas[mode]?.pattern

    /** Tape une formule dans le dossier, et attend que le dossier l'ait retenue pour ce mode. */
    private fun taper(vm: ScanViewModel, folderId: Long, formule: String) {
        vm.setPattern(formule)
        attendre("formule retenue") { formule(folderId, vm.mode) == formule }
    }

    // ------------------------------------------------------------------ dossiers

    @Test
    fun `un dossier retrouve a sa reouverture la formule tapee sans etre enregistree`() {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)

        val rouvert = ouvrir(ScanMode.OCR, cartes)

        assertEquals(formuleCartes, rouvert.pattern.value)
        // Tapee et jamais enregistree : aucune formule de la bibliotheque n'est cochee.
        assertNull(rouvert.activeRuleId.value)
    }

    @Test
    fun `chaque dossier garde sa propre formule`() = runBlocking {
        val radios = dossier("Radios", ScanMode.OCR, "000 000 271 604 318 C")
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)
        taper(ouvrir(ScanMode.OCR, radios), radios, formuleRadios)

        assertEquals(formuleCartes, ouvrir(ScanMode.OCR, cartes).pattern.value)
        assertEquals(formuleRadios, ouvrir(ScanMode.OCR, radios).pattern.value)
    }

    @Test
    fun `une formule de la bibliotheque revient cochee`() = runBlocking {
        val saved = rules.save("Carte", formuleCartes, 0) as RegexSaveResult.Saved
        val premier = ouvrir(ScanMode.OCR, cartes)
        premier.applyRule(rules.getById(saved.id)!!)
        attendre("formule retenue") { formule(cartes, ScanMode.OCR) == formuleCartes }

        val rouvert = ouvrir(ScanMode.OCR, cartes)

        assertEquals(formuleCartes, rouvert.pattern.value)
        assertEquals(saved.id, rouvert.activeRuleId.value)
    }

    @Test
    fun `le groupe capture revient avec la formule`() {
        val premier = ouvrir(ScanMode.OCR, cartes)
        premier.setPattern("N° (\\d+)")
        premier.setGroupIndex(1)
        attendre("groupe retenu") { retenu(cartes).formulas[ScanMode.OCR] == RememberedFormula("N° (\\d+)", 1) }

        val rouvert = ouvrir(ScanMode.OCR, cartes)

        assertEquals("N° (\\d+)", rouvert.pattern.value)
        assertEquals(1, rouvert.groupIndex.value)
    }

    @Test
    fun `une formule fausse en cours de frappe n est pas retenue`() {
        val vm = ouvrir(ScanMode.OCR, cartes)
        taper(vm, cartes, formuleCartes)

        vm.setPattern("\\bM\\d{4")
        laisserPasser()

        assertEquals(formuleCartes, formule(cartes, ScanMode.OCR))
    }

    @Test
    fun `un dossier qui n a rien retenu repart de la derniere formule enregistree`() = runBlocking {
        val saved = rules.save("Radio", formuleRadios, 0) as RegexSaveResult.Saved
        // Choisie dans un autre dossier : c'est la derniere formule enregistree utilisee.
        val ailleurs = dossier("Radios", ScanMode.OCR, "000 000 271 604 318 C")
        ouvrir(ScanMode.OCR, ailleurs).applyRule(rules.getById(saved.id)!!)
        attendre("formule retenue") { formule(ailleurs, ScanMode.OCR) == formuleRadios }
        // La derniere formule utilisee est notee dans les reglages a part, sur le fil des
        // entrees-sorties, et ces reglages survivent d'un test a l'autre : ouvrir le
        // dossier avant que la note soit ecrite y lisait celle d'un test precedent. Le
        // test echouait ainsi une fois sur trois (constate le 2026-12-04).
        attendre("formule notee comme la derniere utilisee") {
            runBlocking { SettingsDataStore(context).lastRegexRuleId.first() } == saved.id
        }

        val vm = ouvrir(ScanMode.OCR, cartes)

        assertEquals(formuleRadios, vm.pattern.value)
        // Et le dossier la retient des cette ouverture : elle ne dependra plus de ce
        // qui se fera ailleurs entre-temps.
        assertEquals(RememberedFormula(formuleRadios, 0), retenu(cartes).formulas[ScanMode.OCR])
    }

    @Test
    fun `changer de mode n emporte pas la formule et ne la fait pas perdre`() {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)

        // Le meme dossier, rouvert en codes-barres : pas de filtre herite de l'OCR.
        val codes = ouvrir(ScanMode.BARCODE, cartes)
        assertEquals("", codes.pattern.value)
        assertEquals(ScanMode.BARCODE, retenu(cartes).mode)
        assertEquals(mapOf(ScanMode.OCR to RememberedFormula(formuleCartes)), retenu(cartes).formulas)

        // Un filtre pose en codes-barres est retenu a son tour, a cote de la formule OCR.
        taper(codes, cartes, "\\d{13}")
        assertEquals("\\d{13}", ouvrir(ScanMode.BARCODE, cartes).pattern.value)
        assertEquals(formuleCartes, ouvrir(ScanMode.OCR, cartes).pattern.value)
    }

    @Test
    fun `un detour par le nfc ne fait pas perdre la formule`() {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)

        ouvrir(ScanMode.NFC, cartes)
        assertEquals(ScanMode.NFC, retenu(cartes).mode)

        assertEquals(formuleCartes, ouvrir(ScanMode.OCR, cartes).pattern.value)
    }

    @Test
    fun `un dossier de puces retient son mode et n a pas de formule`() {
        val vm = ouvrir(ScanMode.NFC, badges)

        assertFalse(vm.hasFormula)
        assertEquals(ScanMemory(ScanMode.NFC), retenu(badges))
    }

    @Test
    fun `un nouveau scan fait naitre le dossier avec son mode et sa formule`() {
        val vm = ouvrir(ScanMode.OCR)
        vm.setPattern(formuleCartes)
        vm.toggleCapture()
        assertTrue(vm.capturing.value)

        // Cinq lectures identiques : le consensus de l'OCR, puis la premiere capture.
        repeat(5) { vm.onTextRecognized("CARTE N° M4821") }
        attendre("creation du dossier") { vm.folderId.value > 0 }

        val neuf = vm.folderId.value
        assertEquals(ScanMemory(ScanMode.OCR, mapOf(ScanMode.OCR to RememberedFormula(formuleCartes))), retenu(neuf))
        // Une formule changee ensuite est retenue par ce dossier tout neuf.
        taper(vm, neuf, "\\bM\\d{5}\\b")
    }

    @Test
    fun `une formule a parentheses enregistre le numero sans son espace`() {
        // Decision 42, de la lecture a la base : la meme formule lit l'etiquette ou la
        // lettre est separee des chiffres et celle ou ils sont colles.
        val vm = ouvrir(ScanMode.OCR)
        vm.setPattern("""\b(M)\s*(\d{4})\b""")
        vm.toggleCapture()

        repeat(5) { vm.onTextRecognized("CARTE N° M 4821") }
        attendre("creation du dossier") { vm.folderId.value > 0 }
        val dossier = vm.folderId.value
        attendre("premiere capture") { runBlocking { db.scanItemDao().getValues(dossier) }.isNotEmpty() }
        repeat(5) { vm.onTextRecognized("CARTE N° M7305") }
        attendre("seconde capture") { runBlocking { db.scanItemDao().getValues(dossier) }.size == 2 }
        // La premiere etiquette relue collee : la meme valeur, pas de seconde ligne.
        repeat(5) { vm.onTextRecognized("CARTE N° M4821") }
        laisserPasser()

        assertEquals(setOf("M4821", "M7305"), runBlocking { db.scanItemDao().getValues(dossier) }.toSet())
    }

    // --------------------------------------------------------------------- suivi

    @Test
    fun `le suivi en ocr reprend la formule du dossier`() {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)

        val reintegration = ouvrir(ScanMode.OCR, cartes, sens = MovementKind.REINTEGRATION)

        assertTrue(reintegration.hasFormula)
        assertEquals(formuleCartes, reintegration.pattern.value)
    }

    @Test
    fun `le suivi lit les codes sans filtre et laisse celui du dossier en place`() = runBlocking {
        val gilets = dossier("Gilets", ScanMode.BARCODE, "3612345678901")
        taper(ouvrir(ScanMode.BARCODE, gilets), gilets, "\\d{13}")

        val perception = ouvrir(ScanMode.BARCODE, gilets, sens = MovementKind.PERCEPTION)

        // Pas de filtre a l'ecran : il ne doit pas non plus s'appliquer en cachette.
        assertFalse(perception.hasFormula)
        assertEquals("", perception.pattern.value)
        assertEquals("\\d{13}", formule(gilets, ScanMode.BARCODE))
    }

    @Test
    fun `une perception rouverte dans un autre mode garde le nom en cours`() {
        val vm = ouvrir(ScanMode.NFC, badges, sens = MovementKind.PERCEPTION, nom = "MOREAU Léa")

        assertEquals("MOREAU Léa", vm.holder.value)
        assertFalse(vm.askingHolder.value)
        // La lecture est ouverte tout de suite : l'article part a ce nom.
        vm.onNfcTagRead(DetectedNfcTag("04A1B2C3", "UID"))
        attendre("perception") { runBlocking { tracking.getMovements(badges) }.isNotEmpty() }
        assertEquals("MOREAU Léa", runBlocking { scans.getItems(badges) }.single().assignedName)

        val route = vm.reopenRoute(ScanMode.OCR)
        assertTrue(route, route.startsWith("scan/OCR?folderId=$badges&sessionId=${Routes.NO_ID}&tracking=PERCEPTION"))
        assertTrue(route, route.endsWith("&holder=MOREAU%20L%C3%A9a"))
    }

    @Test
    fun `sans nom en cours une perception le demande toujours`() {
        val vm = ouvrir(ScanMode.NFC, badges, sens = MovementKind.PERCEPTION)

        assertNull(vm.holder.value)
        assertTrue(vm.askingHolder.value)
    }

    @Test
    fun `hors d une perception un nom passe en argument est ignore`() {
        val reintegration = ouvrir(ScanMode.NFC, badges, sens = MovementKind.REINTEGRATION, nom = "MOREAU Léa")
        assertNull(reintegration.holder.value)

        val dossier = ouvrir(ScanMode.NFC, badges, nom = "MOREAU Léa")
        assertNull(dossier.holder.value)
    }

    // --------------------------------------------------------------- comparaison

    private fun formuleDeLaComparaison(session: Long): String? =
        runBlocking { compare.scanMemory(session) }.own?.formulas?.get(ScanMode.OCR)?.pattern

    @Test
    fun `une comparaison faite d un dossier s ouvre dans son mode et avec sa formule`() = runBlocking {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)
        val session = compare.createFromFolder(cartes)!!

        assertEquals(ScanMode.OCR, compare.launchMode(session))
        val vm = ouvrir(ScanMode.OCR, sessionId = session)

        assertEquals(formuleCartes, vm.pattern.value)
        // Des cette ouverture, la comparaison a son mode et sa formule a elle.
        assertEquals(
            ScanMemory(ScanMode.OCR, mapOf(ScanMode.OCR to RememberedFormula(formuleCartes))),
            compare.scanMemory(session).own,
        )
    }

    @Test
    fun `une comparaison retient ensuite sa formule sans toucher a celle du dossier`() = runBlocking {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)
        val session = compare.createFromFolder(cartes)!!
        val vm = ouvrir(ScanMode.OCR, sessionId = session)

        vm.setPattern("\\bM\\d{5}\\b")
        attendre("formule de la comparaison") { formuleDeLaComparaison(session) == "\\bM\\d{5}\\b" }

        assertEquals(formuleCartes, formule(cartes, ScanMode.OCR))
        assertEquals("\\bM\\d{5}\\b", ouvrir(ScanMode.OCR, sessionId = session).pattern.value)
    }

    @Test
    fun `une comparaison d un fichier demande son mode puis le retient`() = runBlocking {
        val session = compare.createFromCsv("inventaire.csv", "M4821\nM4822\n")!!
        assertNull(compare.launchMode(session))

        ouvrir(ScanMode.BARCODE, sessionId = session)

        assertEquals(ScanMode.BARCODE, compare.launchMode(session))
    }

    @Test
    fun `une comparaison passee a un autre mode s y rouvre sans rien changer au dossier`() = runBlocking {
        taper(ouvrir(ScanMode.OCR, cartes), cartes, formuleCartes)
        val session = compare.createFromFolder(cartes)!!
        ouvrir(ScanMode.NFC, sessionId = session)

        // Le dossier, lui, reste en OCR : la comparaison a sa propre memoire.
        assertEquals(ScanMode.NFC, compare.launchMode(session))
        assertEquals(ScanMode.OCR, retenu(cartes).mode)
        // Revenue a l'OCR, elle n'a pas encore sa formule : celle du dossier sert.
        assertEquals(formuleCartes, ouvrir(ScanMode.OCR, sessionId = session).pattern.value)
    }
}
