package com.scanlist.app.capture

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.WindowManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.names.NameChange
import com.scanlist.app.domain.names.NameImportPlan
import com.scanlist.app.ui.folders.FolderActionsScreen
import com.scanlist.app.ui.folders.FolderDetailScreen
import com.scanlist.app.ui.folders.FolderDetailViewModel
import com.scanlist.app.ui.folders.NameImportDialog
import com.scanlist.app.ui.folders.NameImportReview
import com.scanlist.app.ui.folders.NameImportViewModel
import com.scanlist.app.ui.navigation.Routes
import androidx.compose.ui.test.hasText
import com.scanlist.app.data.prefs.SettingsDataStore
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.export.ExportManager
import com.scanlist.app.ui.folders.ExportViewModel
import com.scanlist.app.ui.folders.FolderExportScreen
import com.scanlist.app.ui.tracking.TrackingHistoryScreen
import com.scanlist.app.ui.tracking.TrackingScreen
import com.scanlist.app.ui.tracking.TrackingViewModel
import com.scanlist.app.data.repository.CompareRepository
import com.scanlist.app.data.repository.RegexRuleRepository
import com.scanlist.app.scanner.DetectedNfcTag
import com.scanlist.app.scanner.ScanFeedback
import com.scanlist.app.ui.scan.ScanScreen
import com.scanlist.app.ui.scan.ScanViewModel
import com.scanlist.app.ui.theme.ScanListTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Les ecrans reels du dossier, dessines en PNG sous app/build/captures/ : vrais
 * composables, vrai theme, vraies polices, vraie base. C'est ce qui se compare aux
 * apercus valides (docs/previews/noms) quand aucun emulateur n'est sous la main.
 *
 * L'ecran simule est celui du telephone de reference : 384 dp de large, 450 dpi, police
 * a 115 %, theme sombre. Donnees inventees : un PNG se partage.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-450dpi", application = Application::class)
class FolderCapturesTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var folders: FolderRepository
    private lateinit var scans: ScanRepository
    private lateinit var tracking: TrackingRepository

    private var sombre by mutableStateOf(true)
    private var ecran by mutableIntStateOf(0)
    private var contenu by mutableStateOf<(@Composable () -> Unit)?>(null)

    @Before
    fun preparer() {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        folders = FolderRepository(db.folderDao())
        scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        tracking = TrackingRepository(db.movementDao(), db.scanItemDao(), db.folderDao())
    }

    @After
    fun fermer() {
        db.close()
    }

    private fun instant(text: String): Long =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).parse(text)!!.time

    /** Le dossier de l'apercu : deux numeros nommes, dont un nom long, et un sans nom. */
    private fun dossierExemple(): Long = runBlocking {
        val id = db.folderDao().insert(
            FolderEntity(
                name = "Radios",
                defaultScanMode = ScanMode.OCR,
                createdAt = instant("2026-12-02 08:15:00"),
                updatedAt = instant("2026-12-02 08:22:49"),
            ),
        )
        listOf(
            Triple("000 000 271 604 318 C", "DURAND Paul", "2026-12-02 08:22:49"),
            Triple("000 000 271 604 325 C", "LEFEBVRE Jean-Baptiste", "2026-12-02 08:15:50"),
            Triple("000 000 271 604 349 C", null, "2026-12-02 08:14:12"),
        ).forEach { (value, name, time) ->
            db.scanItemDao().insertIgnore(
                ScanItemEntity(
                    folderId = id,
                    value = value,
                    rawValue = value,
                    mode = ScanMode.OCR,
                    scannedAt = instant(time),
                    assignedName = name,
                ),
            )
        }
        // Des noms connus d'un autre dossier : ils sont proposes a la saisie.
        val autre = db.folderDao().insert(
            FolderEntity(name = "Gilets", createdAt = 1, updatedAt = 1),
        )
        listOf("MOREAU Léa", "DUBOIS Hugo").forEachIndexed { index, name ->
            db.scanItemDao().insertIgnore(
                ScanItemEntity(
                    folderId = autre,
                    value = "G-$index",
                    rawValue = "G-$index",
                    mode = ScanMode.QR_CODE,
                    scannedAt = 1,
                    assignedName = name,
                ),
            )
        }
        id
    }

    private fun handle(folderId: Long) = SavedStateHandle(mapOf(Routes.ARG_FOLDER_ID to folderId))

    private fun cadre() {
        compose.setContent {
            val densite = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densite.density, 1.15f)) {
                ScanListTheme(darkTheme = sombre) {
                    // key(ecran) : chaque afficher() repart d'un ecran neuf.
                    key(ecran) {
                        Box(Modifier.fillMaxSize().testTag("capture")) { contenu?.invoke() }
                    }
                }
            }
        }
    }

    private fun afficher(bloc: @Composable () -> Unit) {
        contenu = bloc
        ecran++
        compose.waitForIdle()
    }

    private fun present(texte: String) =
        compose.onAllNodesWithText(texte).fetchSemanticsNodes().isNotEmpty()

    private fun attendreQue(quoi: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(15_000, condition)
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("$quoi : rien apres 15 s", e)
        }
    }

    private fun attendre(texte: String) = attendreQue("'$texte'") { present(texte) }

    private fun dessiner(vue: View): Bitmap {
        val image = Bitmap.createBitmap(vue.width, vue.height, Bitmap.Config.ARGB_8888)
        vue.draw(Canvas(image))
        return image
    }

    private fun ecrire(image: Bitmap, nom: String) {
        File("build/captures").mkdirs()
        File("build/captures/$nom.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun capturer(nom: String) {
        compose.waitForIdle()
        val zone = compose.onNodeWithTag("capture").fetchSemanticsNode().boundsInWindow
        val plein = dessiner(compose.activity.window.decorView)
        ecrire(
            Bitmap.createBitmap(
                plein,
                zone.left.toInt(),
                zone.top.toInt(),
                zone.width.toInt(),
                zone.height.toInt().coerceAtMost(plein.height - zone.top.toInt()),
            ),
            nom,
        )
    }

    /**
     * Un menu deroulant vit dans sa propre fenetre, posee sur l'ecran : il est dessine a
     * part, puis remis a la place ou le systeme l'a pose.
     */
    private fun capturerAvecMenu(nom: String) {
        compose.waitForIdle()
        val ecranVue = compose.activity.window.decorView
        val global = Class.forName("android.view.WindowManagerGlobal")
        val vues = global.getDeclaredField("mViews").apply { isAccessible = true }
            .get(global.getMethod("getInstance").invoke(null)) as List<*>
        val menu = vues.filterIsInstance<View>().last { it !== ecranVue }
        val place = menu.layoutParams as WindowManager.LayoutParams

        val zone = compose.onNodeWithTag("capture").fetchSemanticsNode().boundsInWindow
        val plein = dessiner(ecranVue)
        Canvas(plein).drawBitmap(dessiner(menu), place.x.toFloat(), place.y.toFloat(), null)
        ecrire(
            Bitmap.createBitmap(
                plein,
                zone.left.toInt(),
                zone.top.toInt(),
                zone.width.toInt(),
                zone.height.toInt().coerceAtMost(plein.height - zone.top.toInt()),
            ),
            nom,
        )
    }

    /** Une fenetre de dialogue vit dans sa propre fenetre : elle se dessine a part. */
    private fun capturerFenetre(nom: String) {
        compose.waitForIdle()
        compose.onNode(isDialog()).assertExists()
        ecrire(dessiner(ShadowDialog.getLatestDialog().window!!.decorView), nom)
    }

    @Test
    fun `fiche du dossier consulter et fenetres des noms`() {
        val id = dossierExemple()
        cadre()

        val fiche = FolderDetailViewModel(handle(id), folders, scans, tracking)
        afficher {
            FolderActionsScreen(
                onBack = {},
                onConsult = {},
                onExport = {},
                onResume = {},
                onTracking = {},
                viewModel = fiche,
                importViewModel = NameImportViewModel(handle(id), context, scans),
            )
        }
        attendre("DURAND Paul")
        capturer("01-fiche-sombre")

        // La fenetre de saisie n'est pas rendue ici : sous Robolectric, un champ de texte
        // dans une fenetre de dialogue empeche Compose d'atteindre le repos (constate le
        // 2026-12-02, meme sur une fenetre reduite a un champ). Elle se verifie sur
        // l'emulateur (verif-noms/). Le nom est donc pose par le meme appel que la
        // fenetre, et c'est l'ecran qui doit le montrer.
        val sansNom = fiche.items.value.first { it.assignedName == null }
        fiche.assignName(sansNom, "  MOREAU   Léa ")
        attendreQue("nom pose") { !present("Ajouter un nom") && present("MOREAU Léa") }
        capturer("02-fiche-apres-attribution")

        sombre = false
        capturer("03-fiche-claire")
        sombre = true

        afficher {
            FolderDetailScreen(
                onBack = {},
                onLaunchCompare = {},
                viewModel = FolderDetailViewModel(handle(id), folders, scans, tracking),
            )
        }
        attendre("LEFEBVRE Jean-Baptiste")
        capturer("04-consulter")

        afficher {
            NameImportDialog(
                review = NameImportReview(
                    fileName = "Radios_2026-12-02_0830.csv",
                    plan = NameImportPlan(
                        toAdd = listOf(NameChange(3, "000 000 271 604 349 C", null, "MOREAU Léa")),
                        toReplace = listOf(
                            NameChange(2, "000 000 271 604 325 C", "LEFEBVRE Jean-Baptiste", "MARTIN Zoé"),
                        ),
                        unknownValues = listOf("000 000 271 604 402 C"),
                    ),
                ),
                onConfirm = {},
                onDismiss = {},
            )
        }
        attendre("Importer des noms")
        capturerFenetre("05-resume-import")
    }

    // ------------------------------------------------- suivi (decision 38)

    /**
     * Le dossier des apercus du suivi (docs/previews/suivi) : cinq numeros, trois percus
     * et deux en stock, dont un sorti puis rentre. Les mouvements passent par le meme
     * chemin qu'un scan : le moteur tranche, le depot ecrit.
     */
    private fun dossierSuivi(): Long = runBlocking {
        val id = db.folderDao().insert(
            FolderEntity(
                name = "Radios",
                defaultScanMode = ScanMode.OCR,
                createdAt = instant("2026-12-02 08:15:00"),
                updatedAt = instant("2026-12-02 08:15:00"),
            ),
        )
        // Du plus recent au plus ancien : c'est l'ordre de Consulter, et celui du suivi.
        val numeros = listOf(
            "000 000 271 604 318 C",
            "000 000 271 604 325 C",
            "000 000 271 604 332 C",
            "000 000 271 604 349 C",
            "000 000 271 604 356 C",
        )
        numeros.forEachIndexed { index, value ->
            db.scanItemDao().insertIgnore(
                ScanItemEntity(
                    folderId = id,
                    value = value,
                    rawValue = value,
                    mode = ScanMode.OCR,
                    scannedAt = instant("2026-12-02 08:15:00") - index * 10_000L,
                ),
            )
        }
        val moteur = tracking.loadEngine(id)
        tracking.persist(id, moteur.perceive(numeros[0], "DURAND Paul"), at = instant("2026-12-02 08:22:49"))
        tracking.persist(id, moteur.perceive(numeros[1], "DURAND Paul"), at = instant("2026-12-02 08:23:02"))
        tracking.persist(id, moteur.perceive(numeros[3], "DUBOIS Hugo"), at = instant("2026-12-02 08:24:10"))
        tracking.persist(id, moteur.perceive(numeros[2], "MOREAU Léa"), at = instant("2026-12-02 08:25:40"))
        tracking.persist(id, moteur.reintegrate(numeros[3]), at = instant("2026-12-02 09:10:15"))
        id
    }

    private fun suivi(id: Long) = TrackingViewModel(handle(id), folders, scans, tracking)

    @Test
    fun `fiche suivi historique et export d un dossier suivi`() {
        val id = dossierSuivi()
        cadre()

        afficher {
            FolderActionsScreen(
                onBack = {},
                onConsult = {},
                onExport = {},
                onResume = {},
                onTracking = {},
                viewModel = FolderDetailViewModel(handle(id), folders, scans, tracking),
                importViewModel = NameImportViewModel(handle(id), context, scans),
            )
        }
        attendre("3 perçus")
        capturer("11-fiche-avec-suivi")

        afficher {
            TrackingScreen(
                onBack = {},
                onHistory = {},
                onExport = {},
                onPerception = {},
                onReintegration = {},
                viewModel = suivi(id),
            )
        }
        attendre("2 en stock")
        attendre("MOREAU Léa")
        capturer("12-suivi")

        sombre = false
        capturer("13-suivi-clair")
        sombre = true

        afficher { TrackingHistoryScreen(onBack = {}, viewModel = suivi(id)) }
        attendre("DUBOIS Hugo")
        capturer("14-historique")


        afficher {
            FolderExportScreen(
                onBack = {},
                onEmailPrefs = {},
                detailViewModel = FolderDetailViewModel(handle(id), folders, scans, tracking),
                viewModel = ExportViewModel(
                    handle(id),
                    folders,
                    scans,
                    tracking,
                    SettingsDataStore(context),
                    ExportManager(context),
                ),
            )
        }
        attendre("Nom des fichiers")
        attendreQue("les deux noms de fichiers") {
            compose.onAllNodes(hasText("Radios inventaire", substring = true)).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasText("Radios journal", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        capturer("16-export-suivi")
    }

    @Test
    fun `un dossier jamais suivi garde son export et son historique vide`() {
        val id = dossierExemple()
        cadre()

        afficher {
            FolderExportScreen(
                onBack = {},
                onEmailPrefs = {},
                detailViewModel = FolderDetailViewModel(handle(id), folders, scans, tracking),
                viewModel = ExportViewModel(
                    handle(id),
                    folders,
                    scans,
                    tracking,
                    SettingsDataStore(context),
                    ExportManager(context),
                ),
            )
        }
        attendre("Nom du fichier d'export")
        attendre("3 ligne(s) à exporter")
        capturer("17-export-simple")

        afficher { TrackingHistoryScreen(onBack = {}, viewModel = suivi(id)) }
        attendre("Aucun mouvement")
        capturer("18-historique-vide")

        // Les noms poses avant le journal : percus, mais sans date.
        afficher {
            TrackingScreen(
                onBack = {},
                onHistory = {},
                onExport = {},
                onPerception = {},
                onReintegration = {},
                viewModel = suivi(id),
            )
        }
        attendre("1 en stock")
        capturer("19-suivi-noms-anciens")
    }

    private fun scanDuSuivi(id: Long, sens: MovementKind) = scan(id, sens = sens)

    /** L'ecran de scan en NFC, pour un dossier, son suivi ou une comparaison. */
    private fun scan(id: Long = Routes.NO_ID, sens: MovementKind? = null, session: Long = Routes.NO_ID) = ScanViewModel(
        SavedStateHandle(
            mapOf(
                Routes.ARG_MODE to ScanMode.NFC.name,
                Routes.ARG_FOLDER_ID to id,
                Routes.ARG_SESSION_ID to session,
                Routes.ARG_TRACKING to sens?.name,
            ),
        ),
        scans,
        folders,
        RegexRuleRepository(db.regexRuleDao()),
        CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders),
        tracking,
        SettingsDataStore(context),
        ScanFeedback(context),
    )

    /**
     * L'ecran de scan du suivi, en mode NFC : c'est le seul qui se dessine sans camera,
     * et l'en-tete, le tiroir et le bandeau sont les memes dans les quatre modes. Les
     * lectures arrivent par le meme appel que celui du lecteur NFC.
     */
    @Test
    fun `scan du suivi en perception puis en reintegration`() {
        val id = dossierSuivi()
        cadre()

        val perception = scanDuSuivi(id, MovementKind.PERCEPTION)
        // La fenetre du nom ne se rend pas ici (champ de texte dans une fenetre, voir
        // plus haut) : le nom est donne par le meme appel qu'elle.
        perception.setHolder("DUBOIS Hugo")
        afficher { ScanScreen(mode = ScanMode.NFC, onBack = {}, onReopen = {}, viewModel = perception) }
        attendre("DUBOIS Hugo")
        attendre("Changer")
        capturer("21-scan-perception-avant")

        perception.onNfcTagRead(DetectedNfcTag("000 000 271 604 349 C", "UID"))
        attendreBandeau("Perçu : 000 000 271 604 349 C")
        capturer("22-scan-perception")
        compose.mainClock.autoAdvance = true

        // Un numero absent du dossier : la fenetre de confirmation, sans champ de saisie,
        // se rend ici.
        perception.onNfcTagRead(DetectedNfcTag("000 000 271 604 400 C", "UID"))
        attendreQue("fenetre d'ajout") { perception.pendingAddition.value != null }
        attendre("Ajouter ce numéro ?")
        capturerFenetre("24-numero-absent")
        perception.dismissAddition()

        val reintegration = scanDuSuivi(id, MovementKind.REINTEGRATION)
        afficher { ScanScreen(mode = ScanMode.NFC, onBack = {}, onReopen = {}, viewModel = reintegration) }
        attendre("Réintégration")
        reintegration.onNfcTagRead(DetectedNfcTag("000 000 271 604 318 C", "UID"))
        attendreBandeau("Réintégré : 000 000 271 604 318 C")
        capturer("23-scan-reintegration")
        compose.mainClock.autoAdvance = true
    }

    /** L'etat du ViewModel ne fait pas tourner le fil principal : `waitForIdle` s'en charge. */
    private fun attendreLecture(quoi: String, condition: () -> Boolean) = attendreQue(quoi) {
        compose.waitForIdle()
        condition()
    }

    /** Les deux dernieres lectures se voient dans le tiroir replie, la derniere en tete. */
    private fun verifierDeuxDernieres(derniere: String, precedente: String) {
        compose.waitForIdle()
        compose.onNodeWithText(derniere).assertIsDisplayed()
        compose.onNodeWithText(precedente).assertIsDisplayed()
        val haut = { texte: String ->
            compose.onNodeWithText(texte).fetchSemanticsNode().positionInRoot.y
        }
        assertTrue("$derniere doit etre au-dessus de $precedente", haut(derniere) < haut(precedente))
    }

    /**
     * Decision 48, demandee depuis l'ecran de scan : la liste restait accrochee a la
     * ligne qu'elle montrait, et chaque lecture arrivait au-dessus, hors de vue. Douze
     * lectures : tant que la liste tient dans l'ecran, le defaut ne se montre pas.
     */
    @Test
    fun `les deux dernieres captures restent visibles a chaque lecture`() {
        val id = runBlocking {
            db.folderDao().insert(
                FolderEntity(name = "Plaques", defaultScanMode = ScanMode.NFC, createdAt = 1, updatedAt = 1),
            )
        }
        cadre()
        val vm = scan(id)
        afficher { ScanScreen(mode = ScanMode.NFC, onBack = {}, onReopen = {}, viewModel = vm) }
        attendre("Plaques")
        val lire = { numero: Int ->
            vm.onNfcTagRead(DetectedNfcTag("M$numero", "UID"))
            attendreLecture("M$numero") { vm.items.value.any { it.value == "M$numero" } }
        }

        lire(2000)
        for (numero in 2001..2011) {
            lire(numero)
            verifierDeuxDernieres("M$numero", "M${numero - 1}")
        }
        capturer("25-deux-dernieres-captures")

        // La liste deployee et parcourue jusqu'aux plus anciennes, puis repliee.
        compose.onNodeWithText("Tout voir").performClick()
        attendre("Replier")
        capturer("26-captures-depliees")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        compose.onNodeWithText("M2000").assertIsDisplayed()
        compose.onNodeWithText("Replier").performClick()
        attendre("Tout voir")
        verifierDeuxDernieres("M2011", "M2010")

        // Une lecture qui arrive pendant qu'on parcourt la liste y ramene aussi.
        compose.onNodeWithText("Tout voir").performClick()
        attendre("Replier")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        lire(2012)
        verifierDeuxDernieres("M2012", "M2011")
    }

    /** Le meme tiroir porte les mouvements du suivi : meme regle. */
    @Test
    fun `les deux derniers articles percus restent visibles a chaque lecture`() {
        val id = runBlocking {
            val dossier = db.folderDao().insert(
                FolderEntity(name = "Plaques", defaultScanMode = ScanMode.NFC, createdAt = 1, updatedAt = 1),
            )
            for (numero in 2000..2011) {
                db.scanItemDao().insertIgnore(
                    ScanItemEntity(
                        folderId = dossier,
                        value = "M$numero",
                        rawValue = "M$numero",
                        mode = ScanMode.NFC,
                        scannedAt = numero.toLong(),
                    ),
                )
            }
            dossier
        }
        cadre()
        val vm = scanDuSuivi(id, MovementKind.PERCEPTION)
        vm.setHolder("DUBOIS Hugo")
        afficher { ScanScreen(mode = ScanMode.NFC, onBack = {}, onReopen = {}, viewModel = vm) }
        attendre("DUBOIS Hugo")

        for (numero in 2000..2011) {
            vm.onNfcTagRead(DetectedNfcTag("M$numero", "UID"))
            attendreLecture("M$numero") { vm.tracked.value.any { it.value == "M$numero" } }
            if (numero > 2000) verifierDeuxDernieres("M$numero", "M${numero - 1}")
        }
    }

    /**
     * La pastille du mode et son menu (decision 40), sur un dossier de puces : le NFC
     * est le seul mode qui se dessine sans camera, et l'en-tete est le meme dans les
     * quatre.
     */
    @Test
    fun `scan d un dossier la pastille du mode et son menu`() {
        val id = runBlocking {
            val created = db.folderDao().insert(
                FolderEntity(
                    name = "Badges",
                    defaultScanMode = ScanMode.NFC,
                    createdAt = instant("2026-12-02 08:15:00"),
                    updatedAt = instant("2026-12-02 08:22:49"),
                ),
            )
            listOf("04A1B2C3D4E5F6", "04A1B2C3D4E5F7").forEachIndexed { index, value ->
                db.scanItemDao().insertIgnore(
                    ScanItemEntity(
                        folderId = created,
                        value = value,
                        rawValue = value,
                        mode = ScanMode.NFC,
                        scannedAt = instant("2026-12-02 08:2$index:00"),
                    ),
                )
            }
            created
        }
        cadre()

        var route: String? = null
        val dossier = scan(id)
        afficher {
            ScanScreen(mode = ScanMode.NFC, onBack = {}, onReopen = { route = it }, viewModel = dossier)
        }
        attendre("Badges")
        attendre("NFC/RFID")
        capturer("31-scan-dossier-pastille")

        sombre = false
        capturer("32-scan-dossier-pastille-clair")
        sombre = true

        // Un appui sur la pastille ouvre le menu des quatre modes, le mode en cours coche.
        compose.onNodeWithText("NFC/RFID").performClick()
        attendre("Code-barres")
        attendre("Code 2D")
        capturerAvecMenu("33-menu-des-modes")

        // Un appui sur un autre mode demande de rouvrir ce meme dossier dans ce mode.
        compose.onNodeWithText("OCR").performClick()
        attendreQue("la demande de changement de mode") { route != null }
        assertEquals(Routes.scanIntoFolder(ScanMode.OCR, id), route)

        // La meme pastille sous le nom d'une comparaison.
        val session = runBlocking {
            CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders).createFromFolder(id)!!
        }
        val comparaison = scan(session = session)
        afficher {
            ScanScreen(mode = ScanMode.NFC, onBack = {}, onReopen = {}, viewModel = comparaison)
        }
        attendre("Comparaison Badges")
        attendre("NFC/RFID")
        capturer("34-scan-comparaison")
    }

    /**
     * Attente sans ecran pose : rien ne fait tourner le fil principal a la place du test,
     * c'est a lui de le faire, pour les coroutines du ViewModel.
     */
    private fun attendreHorsEcran(quoi: String, condition: () -> Boolean) {
        val limite = System.currentTimeMillis() + 15_000
        while (!condition()) {
            if (System.currentTimeMillis() > limite) throw AssertionError("$quoi : rien apres 15 s")
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /**
     * Decision 42 : une formule a parentheses enregistre le numero sans son espace. Les
     * lectures passent par le vrai ecran de scan en OCR (la camera remplacee par le texte
     * qu'elle aurait rendu), puis la fiche du dossier ne dessine que ce qui est en base.
     */
    @Test
    fun `une formule a parentheses enregistre le numero sans espace, vu sur la fiche`() {
        val lecture = ScanViewModel(
            SavedStateHandle(mapOf(Routes.ARG_MODE to ScanMode.OCR.name)),
            scans,
            folders,
            RegexRuleRepository(db.regexRuleDao()),
            CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders),
            tracking,
            SettingsDataStore(context),
            ScanFeedback(context),
        )
        attendreHorsEcran("ouverture du scan") { lecture.memoryReady.value }
        lecture.setPattern("""\b(M)\s*(\d{4})\b""")
        lecture.toggleCapture()
        // Cinq lectures identiques : le consensus de l'OCR. Lettre separee, puis collee.
        repeat(5) { lecture.onTextRecognized("CARTE N° M 4821") }
        attendreHorsEcran("premiere capture") { lecture.folderId.value > 0 }
        val id = lecture.folderId.value
        attendreHorsEcran("premiere valeur") { runBlocking { db.scanItemDao().getValues(id) }.size == 1 }
        repeat(5) { lecture.onTextRecognized("CARTE N° M7305") }
        attendreHorsEcran("seconde valeur") { runBlocking { db.scanItemDao().getValues(id) }.size == 2 }

        cadre()
        afficher {
            FolderActionsScreen(
                onBack = {},
                onConsult = {},
                onExport = {},
                onResume = {},
                onTracking = {},
                viewModel = FolderDetailViewModel(handle(id), folders, scans, tracking),
                importViewModel = NameImportViewModel(handle(id), context, scans),
            )
        }
        attendre("M4821")
        attendre("M7305")
        capturer("35-fiche-formule-a-parentheses")
    }

    /**
     * Attend le bandeau de la derniere lecture, horloge de Compose a l'arret : il
     * s'efface seul apres un delai, et l'attente ordinaire fait avancer ce delai d'un
     * trait — le bandeau disparaitrait avant d'etre vu. L'horloge reste a l'arret au
     * retour, le temps de la capture ; a l'appelant de la relancer.
     */
    private fun attendreBandeau(texte: String) {
        compose.mainClock.autoAdvance = false
        val limite = System.currentTimeMillis() + 15_000
        while (!present(texte)) {
            if (System.currentTimeMillis() > limite) throw AssertionError("'$texte' : rien apres 15 s")
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeByFrame()
            Thread.sleep(10)
        }
    }
}
