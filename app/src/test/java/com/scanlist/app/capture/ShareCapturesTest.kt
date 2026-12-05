package com.scanlist.app.capture

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.WindowManager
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
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.scanlist.app.data.csv.FolderCsv
import com.scanlist.app.data.db.ScanListDatabase
import com.scanlist.app.data.db.entity.FolderEntity
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.data.prefs.SettingsDataStore
import com.scanlist.app.data.repository.CompareRepository
import com.scanlist.app.data.repository.FolderRepository
import com.scanlist.app.data.repository.ScanRepository
import com.scanlist.app.data.repository.ShareRepository
import com.scanlist.app.data.repository.TrackingRepository
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.MovementOrigin
import com.scanlist.app.domain.model.ReferenceState
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ShareCodec
import com.scanlist.app.domain.share.ShareInvite
import com.scanlist.app.domain.share.ShareInvites
import com.scanlist.app.domain.share.SharedComparison
import com.scanlist.app.domain.share.SharedPayload
import com.scanlist.app.domain.share.SharedReference
import com.scanlist.app.export.ExportManager
import com.scanlist.app.scanner.DetectedCode
import com.scanlist.app.share.LinkFailure
import com.scanlist.app.share.NearbyPermissions
import com.scanlist.app.share.PhoneLink
import com.scanlist.app.share.ReceiveEvent
import com.scanlist.app.share.SendEvent
import com.scanlist.app.ui.compare.CompareHomeScreen
import com.scanlist.app.ui.compare.CompareHomeViewModel
import com.scanlist.app.ui.compare.CompareSessionScreen
import com.scanlist.app.ui.compare.CompareSessionViewModel
import com.scanlist.app.ui.folders.FolderActionsScreen
import com.scanlist.app.ui.folders.FolderDetailViewModel
import com.scanlist.app.ui.folders.FolderImportViewModel
import com.scanlist.app.ui.folders.FolderListScreen
import com.scanlist.app.ui.folders.FolderListViewModel
import com.scanlist.app.ui.folders.NameImportViewModel
import com.scanlist.app.ui.navigation.Routes
import com.scanlist.app.ui.share.FolderImportDialog
import com.scanlist.app.ui.share.ReceiveScreen
import com.scanlist.app.ui.share.ReceiveViewModel
import com.scanlist.app.ui.share.SendScreen
import com.scanlist.app.ui.share.SendViewModel
import com.scanlist.app.ui.theme.ScanListTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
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

/**
 * Les ecrans reels de l'import et du partage (decisions 44 a 46), dessines en PNG sous
 * app/build/captures/partage/ pour etre poses a cote des apercus valides
 * (docs/previews/partage/). Meme telephone que les autres captures : 384 dp, 450 dpi,
 * police a 115 %, theme sombre. Donnees inventees.
 *
 * La liaison est remplacee par un script : ce test regarde les ecrans, pas la radio.
 * La camera n'est pas autorisee ici (ML Kit n'existe pas sous Robolectric) : sa place
 * reste noire.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-450dpi", application = Application::class)
class ShareCapturesTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: ScanListDatabase
    private lateinit var folders: FolderRepository
    private lateinit var share: ShareRepository
    private lateinit var compares: CompareRepository

    private var ecran by mutableIntStateOf(0)
    private var contenu by mutableStateOf<(@Composable () -> Unit)?>(null)

    private val maintenant = System.currentTimeMillis()
    private val heure = 3_600_000L

    private class ScriptedLink : PhoneLink {
        val sendEvents = MutableStateFlow<SendEvent>(SendEvent.Waiting)
        val receiveEvents = MutableStateFlow<ReceiveEvent>(ReceiveEvent.Searching)
        override fun send(token: String, frames: List<ByteArray>): Flow<SendEvent> = sendEvents
        override fun receive(token: String): Flow<ReceiveEvent> = receiveEvents
    }

    @Before
    fun preparer() {
        db = Room.inMemoryDatabaseBuilder(context, ScanListDatabase::class.java).allowMainThreadQueries().build()
        folders = FolderRepository(db.folderDao())
        share = ShareRepository(db.folderDao(), db.scanItemDao(), db.movementDao(), db.comparisonDao(), db.shareDao(), folders)
        compares = CompareRepository(db.comparisonDao(), db.folderDao(), db.scanItemDao(), folders)
        shadowOf(context as Application).grantPermissions(*NearbyPermissions.required)
    }

    @After
    fun fermer() {
        db.close()
    }

    private fun batteries(): Long = runBlocking {
        val id = db.folderDao().insert(
            FolderEntity(name = "Batteries", defaultScanMode = ScanMode.BARCODE, createdAt = maintenant - 26 * heure, updatedAt = maintenant - heure, barcodePattern = "^BAT"),
        )
        listOf("BAT-2024-0148" to "DURAND Paul", "BAT-2024-0147" to null, "BAT-2024-0146" to "MOREAU Léa", "BAT-2024-0145" to null)
            .forEachIndexed { i, (value, name) ->
                db.scanItemDao().insertIgnore(
                    ScanItemEntity(folderId = id, value = value, rawValue = value, mode = ScanMode.BARCODE, scannedAt = maintenant - heure - i * 60_000L, assignedName = name),
                )
            }
        db.movementDao().insertAll(
            listOf("DURAND Paul" to "BAT-2024-0148", "MOREAU Léa" to "BAT-2024-0146").map { (name, value) ->
                MovementEntity(folderId = id, value = value, kind = MovementKind.PERCEPTION, name = name, movedAt = maintenant - heure, origin = MovementOrigin.SCAN)
            },
        )
        id
    }

    private fun radios(): Long = runBlocking {
        val id = db.folderDao().insert(FolderEntity(name = "Radios", defaultScanMode = ScanMode.OCR, createdAt = maintenant - 3 * heure, updatedAt = maintenant - 3 * heure))
        (1..12).forEach { i ->
            db.scanItemDao().insertIgnore(ScanItemEntity(folderId = id, value = "R-${4800 + i}", rawValue = "R-${4800 + i}", mode = ScanMode.OCR, scannedAt = maintenant - 3 * heure))
        }
        id
    }

    private fun cadre() {
        compose.setContent {
            val densite = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(densite.density, 1.15f)) {
                ScanListTheme(darkTheme = true) {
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

    private fun attendre(texte: String) =
        compose.waitUntil(15_000) { compose.onAllNodesWithText(texte, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun dessiner(vue: View): Bitmap {
        val image = Bitmap.createBitmap(vue.width, vue.height, Bitmap.Config.ARGB_8888)
        vue.draw(Canvas(image))
        return image
    }

    private fun ecrire(image: Bitmap, nom: String) {
        File("build/captures/partage").mkdirs()
        File("build/captures/partage/$nom.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun zone(plein: Bitmap): Bitmap {
        val zone = compose.onNodeWithTag("capture").fetchSemanticsNode().boundsInWindow
        return Bitmap.createBitmap(
            plein, zone.left.toInt(), zone.top.toInt(), zone.width.toInt(),
            zone.height.toInt().coerceAtMost(plein.height - zone.top.toInt()),
        )
    }

    private fun capturer(nom: String) {
        compose.waitForIdle()
        ecrire(zone(dessiner(compose.activity.window.decorView)), nom)
    }

    /** Une feuille ou un menu vit dans sa propre fenetre : dessinee a part, puis remise en place. */
    private fun capturerAvecFenetre(nom: String) {
        compose.waitForIdle()
        val ecranVue = compose.activity.window.decorView
        val global = Class.forName("android.view.WindowManagerGlobal")
        val vues = global.getDeclaredField("mViews").apply { isAccessible = true }
            .get(global.getMethod("getInstance").invoke(null)) as List<*>
        val fenetre = vues.filterIsInstance<View>().last { it !== ecranVue }
        val place = fenetre.layoutParams as WindowManager.LayoutParams
        val plein = dessiner(ecranVue)
        Canvas(plein).drawBitmap(dessiner(fenetre), place.x.toFloat(), place.y.toFloat(), null)
        ecrire(zone(plein), nom)
    }

    private fun capturerDialogue(nom: String) {
        compose.waitForIdle()
        compose.onNode(isDialog()).assertExists()
        ecrire(dessiner(ShadowDialog.getLatestDialog().window!!.decorView), nom)
    }

    @Test
    fun `onglets, fiche et comparaison`() {
        val id = batteries()
        val radiosId = radios()
        val session = runBlocking {
            val s = compares.createFromFolder(radiosId)!!
            listOf("R-4801", "R-4802", "R-4805").forEach { db.comparisonDao().markReference(s, it, ReferenceState.FOUND, maintenant) }
            s
        }
        cadre()

        afficher {
            FolderListScreen(
                subtitle = "Consulter, exporter ou reprendre un scan",
                onFolderSelected = {},
                viewModel = FolderListViewModel(folders),
                importViewModel = FolderImportViewModel(context, share),
            )
        }
        attendre("Batteries")
        capturer("01-dossiers")
        compose.onNodeWithContentDescription("Importer").performClick()
        attendre("Autre téléphone")
        capturerAvecFenetre("02-dossiers-feuille")

        afficher {
            CompareHomeScreen(onImportCsv = {}, onNewFromFolder = {}, onOpenSession = {}, viewModel = CompareHomeViewModel(folders, compares))
        }
        attendre("Radios")
        capturer("03-comparer")

        val scans = ScanRepository(db.scanItemDao(), db.folderDao(), db.movementDao())
        val tracking = TrackingRepository(db.movementDao(), db.scanItemDao(), db.folderDao())
        afficher {
            FolderActionsScreen(
                onBack = {}, onConsult = {}, onExport = {}, onResume = {}, onTracking = {},
                viewModel = FolderDetailViewModel(SavedStateHandle(mapOf(Routes.ARG_FOLDER_ID to id)), folders, scans, tracking),
                importViewModel = NameImportViewModel(SavedStateHandle(mapOf(Routes.ARG_FOLDER_ID to id)), context, scans),
            )
        }
        attendre("DURAND Paul")
        capturer("04-fiche")
        compose.onNodeWithText("Importer / exporter").performClick()
        attendre("Envoyer à un téléphone")
        capturerAvecFenetre("05-fiche-feuille")

        afficher {
            CompareSessionScreen(
                onBack = {}, onLaunchScan = {},
                viewModel = CompareSessionViewModel(
                    SavedStateHandle(mapOf(Routes.ARG_SESSION_ID to session)), compares, folders,
                    SettingsDataStore(context), ExportManager(context),
                ),
            )
        }
        attendre("R-4803")
        compose.onNodeWithContentDescription("Exporter").performClick()
        attendre("Envoyer à un téléphone")
        capturerAvecFenetre("06-comparaison-menu")
    }

    @Test
    fun `le telephone qui envoie`() {
        val id = batteries()
        val link = ScriptedLink()
        val sender = SendViewModel(SavedStateHandle(mapOf(Routes.ARG_FOLDER_ID to id)), share, link)
        cadre()
        afficher { SendScreen(onBack = {}, viewModel = sender) }
        attendre("En attente")
        capturer("07-envoi-attente")
        link.sendEvents.value = SendEvent.Sending(0.64f)
        attendre("Envoi · 64")
        capturer("08-envoi-en-cours")
        link.sendEvents.value = SendEvent.Sent
        attendre("Envoyé")
        capturer("09-envoye")
    }

    @Test
    fun `le telephone qui recoit`() {
        val id = batteries()
        val payload = runBlocking { share.outgoingFolder(id)!! }
        val invite = ShareInvites.encode(ShareInvite(ShareInvites.newToken(), ShareInvite.Kind.FOLDER, "Batteries"))
        val link = ScriptedLink()
        val receiver = ReceiveViewModel(share, link)
        cadre()
        afficher { ReceiveScreen(onBack = {}, onArrived = {}, viewModel = receiver) }
        attendre("Vise le code")
        capturer("10-reception-visee")

        receiver.onCodes(listOf(DetectedCode(invite, "QR_CODE")))
        link.receiveEvents.value = ReceiveEvent.Receiving(0.64f)
        attendre("Réception · 64")
        capturer("11-reception-en-cours")

        // Le meme nom existe deja ici : la fenetre propose nouveau dossier ou fusion.
        link.receiveEvents.value = ReceiveEvent.Received(ShareCodec.encode(payload))
        attendre("existe déjà")
        capturerDialogue("12-arrivee-meme-nom")
        compose.onNodeWithText("Fusionner").performClick()
        capturerDialogue("13-arrivee-fusion-cochee")
    }

    @Test
    fun `les fenetres d arrivee et d import`() {
        val payload = SharedPayload.Comparison(
            SharedComparison(
                "Comparaison Radios", 0, ScanMode.OCR, "R-\\d{4}", 0,
                (1..12).map { SharedReference("R-${4800 + it}", null, if (it <= 5) ReferenceState.FOUND else ReferenceState.MISSING, if (it <= 5) 1L else null) },
            ),
        )
        val link = ScriptedLink()
        val receiver = ReceiveViewModel(share, link)
        cadre()
        afficher { ReceiveScreen(onBack = {}, onArrived = {}, viewModel = receiver) }
        receiver.onCodes(listOf(DetectedCode(ShareInvites.encode(ShareInvite(ShareInvites.newToken(), ShareInvite.Kind.COMPARISON, "Comparaison Radios")), "QR_CODE")))
        link.receiveEvents.value = ReceiveEvent.Received(ShareCodec.encode(payload))
        attendre("Comparaison reçue")
        capturerDialogue("14-arrivee-comparaison")

        val rows = (FolderCsv.parse("valeur;nom\n" + (1..85).joinToString("\n") { "M-${1000 + it};" + if (it <= 12) "NOM$it Prénom" else "" }) as FolderCsv.Result.Rows).rows
        val review = runBlocking { share.reviewCsv("inventaire-magasin.csv", rows) }
        afficher { FolderImportDialog(review = review, onConfirm = {}, onDismiss = {}) }
        attendre("Importer un fichier")
        capturerDialogue("15-import-fichier")
    }

    @Test
    fun `quand ca ne passe pas`() {
        val link = ScriptedLink()
        val receiver = ReceiveViewModel(share, link)
        cadre()
        afficher { ReceiveScreen(onBack = {}, onArrived = {}, viewModel = receiver) }
        receiver.onCodes(listOf(DetectedCode(ShareInvites.encode(ShareInvite(ShareInvites.newToken(), ShareInvite.Kind.FOLDER, "Batteries")), "QR_CODE")))
        link.receiveEvents.value = ReceiveEvent.Failed(LinkFailure.DISCONNECTED)
        attendre("La liaison s’est coupée")
        capturer("16-coupee")

        receiver.retry()
        link.receiveEvents.value = ReceiveEvent.Failed(LinkFailure.RADIO)
        receiver.onCodes(listOf(DetectedCode(ShareInvites.encode(ShareInvite(ShareInvites.newToken(), ShareInvite.Kind.FOLDER, "Batteries")), "QR_CODE")))
        attendre("Allume le Bluetooth")
        capturer("17-radios")

        receiver.retry()
        receiver.onCodes(listOf(DetectedCode("SUIVIEMAT;2;ABCDEFGHJKMN;D;Batteries", "QR_CODE")))
        attendre("pas la même version")
        capturer("18-versions")
    }
}
