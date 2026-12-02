package com.scanlist.app.capture

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ScanRepository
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
import com.scanlist.app.ui.theme.ScanListTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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

        val fiche = FolderDetailViewModel(handle(id), folders, scans)
        afficher {
            FolderActionsScreen(
                onBack = {},
                onConsult = {},
                onExport = {},
                onResume = {},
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
                viewModel = FolderDetailViewModel(handle(id), folders, scans),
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
}
