package com.scanlist.app.ui.navigation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.scanlist.app.R
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.ui.common.LocalSnackbarHostState
import com.scanlist.app.ui.compare.CompareHomeScreen
import com.scanlist.app.ui.compare.CompareScanModeScreen
import com.scanlist.app.ui.compare.CompareSessionScreen
import com.scanlist.app.ui.compare.CompareStartViewModel
import com.scanlist.app.ui.folders.FolderActionsScreen
import com.scanlist.app.ui.folders.FolderDetailScreen
import com.scanlist.app.ui.folders.FolderExportScreen
import com.scanlist.app.ui.folders.FolderListScreen
import com.scanlist.app.ui.scan.NewScanModeScreen
import com.scanlist.app.ui.scan.ScanScreen
import com.scanlist.app.ui.settings.EmailPrefsScreen
import com.scanlist.app.ui.share.ReceiveScreen
import com.scanlist.app.ui.share.SendScreen
import com.scanlist.app.data.repository.ShareDestination
import com.scanlist.app.ui.tracking.TrackingHistoryScreen
import com.scanlist.app.ui.tracking.TrackingScreen
import com.scanlist.app.ui.update.UpdateHost
import com.scanlist.app.ui.update.UpdateViewModel

/**
 * Graphe de navigation, sous la barre de navigation du bas.
 *
 * Depuis la decision 28, les trois branches du menu principal sont des onglets et
 * l'application s'ouvre sur Nouveau scan.
 */
@Composable
fun ScanListNavHost(
    navController: NavHostController = rememberNavController(),
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentTab = TopLevelDestination.fromRoute(backStackEntry?.destination?.route)

    // Porte par l'Activity et non par un ecran : la recherche de mise a jour part au
    // lancement, et sa fenetre doit survivre aux changements d'onglet.
    val updateViewModel: UpdateViewModel = hiltViewModel()
    UpdateHost(viewModel = updateViewModel, promptAllowed = currentTab != null)

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                // La barre absorbe deja la hauteur de la barre systeme : sans cela,
                // chaque ecran racine la compterait une seconde fois au-dessus d'elle.
                .then(
                    if (currentTab != null) {
                        Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                    } else {
                        Modifier
                    },
                ),
        ) {
            ScanListGraph(navController, updateViewModel)
        }

        if (currentTab != null) {
            MainNavigationBar(
                current = currentTab,
                onSelect = { destination ->
                    // Comportement standard d'Android : un onglet n'empile pas d'ecrans,
                    // le retour systeme ramene a Nouveau scan puis quitte l'application.
                    navController.navigate(destination.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
        }
    }
}

/**
 * Les destinations, une par entree de la hierarchie de menus ; voir [Routes] pour la
 * correspondance ligne a ligne.
 */
@Composable
private fun ScanListGraph(navController: NavHostController, updateViewModel: UpdateViewModel) {
    // Fourni par MainActivity : un seul hote de snackbar pour tout le graphe.
    val snackbarHostState = LocalSnackbarHostState.current

    // Aucune transition entre ecrans, sur demande de l'utilisateur : sans cela,
    // Navigation Compose applique un fondu de 700 ms a chaque changement de menu.
    NavHost(
        navController = navController,
        startDestination = Routes.NEW_SCAN_MODE,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
    ) {

        // ----------------------------------------------------- Branche Dossiers
        composable(Routes.FOLDERS) {
            FolderListScreen(
                subtitle = stringResource(R.string.menu_folders_subtitle),
                onFolderSelected = { navController.navigate(Routes.folderActions(it)) },
                onReceive = { navController.navigate(Routes.SHARE_RECEIVE) },
            )
        }

        composable(
            route = Routes.FOLDER_ACTIONS,
            arguments = listOf(navArgument(Routes.ARG_FOLDER_ID) { type = NavType.LongType }),
        ) { entry ->
            val folderId = entry.folderId()
            FolderActionsScreen(
                onBack = navController::popBackStack,
                onConsult = { navController.navigate(Routes.folderDetail(folderId)) },
                onExport = { navController.navigate(Routes.folderExport(folderId)) },
                onResume = { mode -> navController.navigate(Routes.scanIntoFolder(mode, folderId)) },
                onTracking = { navController.navigate(Routes.folderTracking(folderId)) },
                onSend = { navController.navigate(Routes.shareFolder(folderId)) },
            )
        }

        // ---------------------------------- Suivi d'un dossier (decision 38)
        composable(
            route = Routes.FOLDER_TRACKING,
            arguments = listOf(navArgument(Routes.ARG_FOLDER_ID) { type = NavType.LongType }),
        ) { entry ->
            val folderId = entry.folderId()
            TrackingScreen(
                onBack = navController::popBackStack,
                onHistory = { navController.navigate(Routes.folderTrackingHistory(folderId)) },
                onExport = { navController.navigate(Routes.folderExport(folderId)) },
                // Pas d'ecran de choix : la camera s'ouvre dans le dernier mode du
                // dossier, et se quitte vers l'etat du stock, mis a jour (decision 40).
                onPerception = { mode ->
                    navController.navigate(
                        Routes.scanTracking(mode, folderId, MovementKind.PERCEPTION),
                    )
                },
                onReintegration = { mode ->
                    navController.navigate(
                        Routes.scanTracking(mode, folderId, MovementKind.REINTEGRATION),
                    )
                },
            )
        }

        composable(
            route = Routes.FOLDER_TRACKING_HISTORY,
            arguments = listOf(navArgument(Routes.ARG_FOLDER_ID) { type = NavType.LongType }),
        ) {
            TrackingHistoryScreen(onBack = navController::popBackStack)
        }

        composable(
            route = Routes.FOLDER_DETAIL,
            arguments = listOf(navArgument(Routes.ARG_FOLDER_ID) { type = NavType.LongType }),
        ) {
            val compareViewModel: CompareStartViewModel = hiltViewModel()
            FolderDetailScreen(
                onBack = navController::popBackStack,
                onLaunchCompare = { folderId ->
                    compareViewModel.createFromFolder(folderId) { sessionId ->
                        navController.navigate(Routes.compareSession(sessionId))
                    }
                },
            )
        }

        composable(
            route = Routes.FOLDER_EXPORT,
            arguments = listOf(navArgument(Routes.ARG_FOLDER_ID) { type = NavType.LongType }),
        ) {
            FolderExportScreen(
                onBack = navController::popBackStack,
                onEmailPrefs = { navController.navigate(Routes.EMAIL_PREFS) },
            )
        }

        // ------------------------- Partage entre deux telephones (decisions 44 a 46)
        composable(
            route = Routes.SHARE_SEND,
            arguments = listOf(
                navArgument(Routes.ARG_FOLDER_ID) {
                    type = NavType.LongType
                    defaultValue = Routes.NO_ID
                },
                navArgument(Routes.ARG_SESSION_ID) {
                    type = NavType.LongType
                    defaultValue = Routes.NO_ID
                },
            ),
        ) {
            SendScreen(onBack = navController::popBackStack)
        }

        composable(Routes.SHARE_RECEIVE) {
            ReceiveScreen(
                onBack = navController::popBackStack,
                // Ce qui vient d'arriver s'ouvre a la place de l'ecran de reception :
                // le retour mene a la liste, pas a une camera.
                onArrived = { destination ->
                    val route = when (destination) {
                        is ShareDestination.Folder -> Routes.folderActions(destination.folderId)
                        is ShareDestination.Comparison -> Routes.compareSession(destination.sessionId)
                    }
                    navController.navigate(route) {
                        popUpTo(Routes.SHARE_RECEIVE) { inclusive = true }
                    }
                },
            )
        }

        // ----------------------------------------------------- Branche Comparer
        composable(Routes.COMPARE_SOURCE) {
            val viewModel: CompareStartViewModel = hiltViewModel()
            val error by viewModel.error.collectAsStateWithLifecycle()

            // Le SAF renvoie un URI a lecture unique : la session est creee dans la foulee.
            val pickCsv = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    viewModel.createFromCsv(uri) { sessionId ->
                        navController.navigate(Routes.compareSession(sessionId))
                    }
                }
            }

            // Le texte est resolu en composition : stringResource n'est pas appelable
            // depuis l'effet lui-meme.
            val errorText = error?.let { stringResource(it) }

            LaunchedEffect(errorText) {
                errorText?.let {
                    snackbarHostState.showSnackbar(it)
                    viewModel.clearError()
                }
            }

            CompareHomeScreen(
                onImportCsv = {
                    // text/comma-separated-values et text/plain couvrent les exports
                    // de tableurs qui ne declarent pas text/csv.
                    pickCsv.launch(
                        arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"),
                    )
                },
                onNewFromFolder = { folderId ->
                    viewModel.createFromFolder(folderId) { sessionId ->
                        navController.navigate(Routes.compareSession(sessionId))
                    }
                },
                onOpenSession = { sessionId ->
                    navController.navigate(Routes.compareSession(sessionId))
                },
                onReceive = { navController.navigate(Routes.SHARE_RECEIVE) },
            )
        }

        composable(
            route = Routes.COMPARE_SESSION,
            arguments = listOf(navArgument(Routes.ARG_SESSION_ID) { type = NavType.LongType }),
        ) { entry ->
            val sessionId = entry.sessionId()
            CompareSessionScreen(
                onBack = navController::popBackStack,
                onSend = { navController.navigate(Routes.shareSession(sessionId)) },
                onLaunchScan = { mode ->
                    navController.navigate(
                        if (mode != null) {
                            Routes.scanIntoSession(mode, sessionId)
                        } else {
                            Routes.compareScanMode(sessionId)
                        },
                    )
                },
            )
        }

        composable(
            route = Routes.COMPARE_SCAN_MODE,
            arguments = listOf(navArgument(Routes.ARG_SESSION_ID) { type = NavType.LongType }),
        ) { entry ->
            val sessionId = entry.sessionId()
            CompareScanModeScreen(
                onBack = navController::popBackStack,
                onModeSelected = { mode ->
                    navController.navigate(Routes.scanIntoSession(mode, sessionId)) {
                        // Le choix du mode ne se fait qu'une fois par comparaison : il
                        // ne reste pas dans la pile, la camera se quitte vers la liste.
                        popUpTo(Routes.COMPARE_SCAN_MODE) { inclusive = true }
                    }
                },
            )
        }

        // ------------------------------- Branche Nouveau scan (ecran d'ouverture)
        composable(Routes.NEW_SCAN_MODE) {
            val checkingUpdate by updateViewModel.checking.collectAsStateWithLifecycle()
            NewScanModeScreen(
                onModeSelected = { mode -> navController.navigate(Routes.scanNew(mode)) },
                appVersion = updateViewModel.installedVersion,
                checkingUpdate = checkingUpdate,
                onCheckUpdate = updateViewModel::checkNow,
            )
        }

        // ------------------------------------------------------- Ecran de scan
        composable(
            route = Routes.SCAN,
            arguments = listOf(
                navArgument(Routes.ARG_MODE) { type = NavType.StringType },
                navArgument(Routes.ARG_FOLDER_ID) {
                    type = NavType.LongType
                    defaultValue = Routes.NO_ID
                },
                navArgument(Routes.ARG_SESSION_ID) {
                    type = NavType.LongType
                    defaultValue = Routes.NO_ID
                },
                // Absent hors du suivi : un scan de dossier ou une comparaison.
                navArgument(Routes.ARG_TRACKING) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                // Absent sauf quand une perception se rouvre dans un autre mode.
                navArgument(Routes.ARG_HOLDER) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { entry ->
            // Le dossier, la session et le sens du suivi sont lus par le ViewModel dans
            // son SavedStateHandle : l'ecran n'a besoin que du mode, qui pilote sa mise
            // en page.
            val mode = ScanMode.fromNameOrNull(entry.arguments?.getString(Routes.ARG_MODE))
                ?: ScanMode.QR_CODE
            ScanScreen(
                mode = mode,
                onBack = navController::popBackStack,
                // Changer de mode rouvre le meme scan a la place de celui-ci : un seul
                // ecran de scan dans la pile, le retour mene toujours d'ou l'on vient.
                onReopen = { route ->
                    navController.navigate(route) { popUpTo(Routes.SCAN) { inclusive = true } }
                },
            )
        }

        // ------------------------------------------------------------ Reglages
        composable(Routes.EMAIL_PREFS) {
            EmailPrefsScreen(onBack = navController::popBackStack)
        }
    }
}

private fun androidx.navigation.NavBackStackEntry.folderId(): Long =
    arguments?.getLong(Routes.ARG_FOLDER_ID) ?: Routes.NO_ID

private fun androidx.navigation.NavBackStackEntry.sessionId(): Long =
    arguments?.getLong(Routes.ARG_SESSION_ID) ?: Routes.NO_ID
