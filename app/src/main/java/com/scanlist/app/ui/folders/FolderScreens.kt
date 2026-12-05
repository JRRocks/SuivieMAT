package com.scanlist.app.ui.folders

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scanlist.app.R
import com.scanlist.app.data.db.entity.FolderSummary
import com.scanlist.app.data.db.entity.ScanItemEntity
import com.scanlist.app.domain.folders.FolderTimeline
import com.scanlist.app.domain.model.FolderKind
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.ui.common.EmptyState
import com.scanlist.app.ui.common.HeaderCounter
import com.scanlist.app.ui.common.LocalSnackbarHostState
import com.scanlist.app.ui.share.ChoiceSheet
import com.scanlist.app.ui.share.FolderImportDialog
import com.scanlist.app.ui.share.ImportExportButton
import com.scanlist.app.ui.share.ShareIcons
import com.scanlist.app.ui.share.SheetChoice
import com.scanlist.app.ui.common.MenuCard
import com.scanlist.app.ui.common.PrimaryButton
import com.scanlist.app.ui.common.ScanListScaffold
import com.scanlist.app.ui.common.SecondaryButton
import com.scanlist.app.ui.common.SectionTitle
import com.scanlist.app.ui.common.TimelineRow
import com.scanlist.app.ui.common.icon
import com.scanlist.app.ui.common.label
import com.scanlist.app.ui.common.momentLabel
import com.scanlist.app.ui.theme.AssignedNameTextStyle
import com.scanlist.app.ui.theme.ScanValueSmallTextStyle
import com.scanlist.app.ui.theme.ScanValueTextStyle
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private val ITEM_TIME_FORMAT = SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE)
private val DAY_FORMAT = SimpleDateFormat("dd/MM/yyyy 'à' HH'h'mm", Locale.FRANCE)

/**
 * Onglet Dossiers : la liste des dossiers existants, rangee par date et filtrable.
 *
 * L'onglet Comparer reprend les memes lignes ([TimelineRow]) sans reprendre cet ecran :
 * il y ajoute l'avancement des comparaisons et les imports .csv (decision 30).
 */
@Composable
fun FolderListScreen(
    subtitle: String,
    onFolderSelected: (Long) -> Unit,
    onReceive: () -> Unit = {},
    viewModel: FolderListViewModel = hiltViewModel(),
    importViewModel: FolderImportViewModel = hiltViewModel(),
) {
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val hasAnyFolder by viewModel.hasAnyFolder.collectAsStateWithLifecycle()
    val review by importViewModel.review.collectAsStateWithLifecycle()
    val importError by importViewModel.error.collectAsStateWithLifecycle()
    val created by importViewModel.created.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }

    val pickCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importViewModel.open(uri)
    }
    val snackbarHost = LocalSnackbarHostState.current
    val importErrorText = importError?.let { stringResource(it) }
    LaunchedEffect(importErrorText) {
        importErrorText?.let {
            snackbarHost.showSnackbar(it)
            importViewModel.consumeError()
        }
    }
    // Le dossier importe s'ouvre aussitot, comme un dossier recu d'un telephone.
    LaunchedEffect(created) {
        created?.let {
            importViewModel.consumeCreated()
            onFolderSelected(it)
        }
    }

    ScanListScaffold(
        title = stringResource(R.string.folders_title),
        subtitle = subtitle,
        // Une icone en haut a droite, la liste ne bouge pas (decision 45, Q8 C).
        rootAction = {
            IconButton(onClick = { choosing = true }) {
                Icon(ShareIcons.Import, contentDescription = stringResource(R.string.import_action))
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Le champ n'apparait qu'a partir du moment ou la recherche a un sens.
            if (hasAnyFolder) {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::setQuery,
                    label = { Text(stringResource(R.string.folders_search)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp),
                )
            }

            when {
                !hasAnyFolder -> EmptyState(
                    title = stringResource(R.string.folders_empty),
                    hint = stringResource(R.string.folders_empty_hint),
                )

                folders.isEmpty() -> EmptyState(
                    title = stringResource(R.string.folders_no_match),
                )

                else -> {
                    // Fige a chaque changement de la liste : un ecran reste ouvert sur
                    // quelques minutes, pas sur un changement de jour.
                    val now = remember(folders) { System.currentTimeMillis() }
                    val zone = remember { ZoneId.systemDefault() }
                    val groups = remember(folders, now) {
                        FolderTimeline.group(folders, { it.updatedAt }, now, zone)
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    ) {
                        groups.forEach { (period, inPeriod) ->
                            item(key = "periode-" + period.name) {
                                SectionTitle(
                                    text = stringResource(period.label),
                                    modifier = Modifier.padding(
                                        start = 4.dp,
                                        top = 20.dp,
                                        bottom = 8.dp,
                                    ),
                                )
                            }
                            itemsIndexed(
                                inPeriod,
                                key = { _, folder -> folder.id },
                            ) { index, folder ->
                                FolderRow(
                                    folder = folder,
                                    moment = momentLabel(
                                        FolderTimeline.momentOf(folder.updatedAt, now, zone),
                                    ),
                                    isFirst = index == 0,
                                    isLast = index == inPeriod.lastIndex,
                                    onClick = { onFolderSelected(folder.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (choosing) {
        ChoiceSheet(
            title = stringResource(R.string.import_folder_title),
            choices = listOf(
                SheetChoice(
                    icon = ShareIcons.File,
                    title = stringResource(R.string.import_source_csv),
                    hint = stringResource(R.string.import_source_csv_folder_hint),
                    onClick = { pickCsv.launch(NAME_FILE_TYPES) },
                ),
                SheetChoice(
                    icon = ShareIcons.QrScan,
                    title = stringResource(R.string.import_source_phone),
                    hint = stringResource(R.string.import_source_phone_hint),
                    onClick = onReceive,
                ),
            ),
            onDismiss = { choosing = false },
        )
    }

    review?.let {
        FolderImportDialog(review = it, onConfirm = importViewModel::confirm, onDismiss = importViewModel::dismiss)
    }
}

/** Une ligne de la liste des dossiers : le mode du dossier, ou une comparaison. */
@Composable
private fun FolderRow(
    folder: FolderSummary,
    moment: String,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
) {
    val isComparison = folder.kind == FolderKind.COMPARISON
    TimelineRow(
        icon = if (isComparison) {
            Icons.AutoMirrored.Filled.FactCheck
        } else {
            folder.defaultScanMode.icon
        },
        title = folder.name,
        meta = stringResource(
            R.string.folder_row_meta,
            if (isComparison) {
                stringResource(R.string.folder_kind_comparison_title)
            } else {
                folder.defaultScanMode.label
            },
            moment,
        ),
        count = folder.itemCount,
        isFirst = isFirst,
        isLast = isLast,
        onClick = onClick,
    )
}

/**
 * Fiche d'un dossier : les trois entrees de la specification, Consulter / Exporter en
 * .csv / Reprendre le scan, puis un apercu des dernieres valeurs.
 *
 * Renommer et supprimer sont relegues au menu de la barre : ce sont des operations de
 * maintenance, pas des etapes du flux de travail decrit dans la specification.
 *
 * Depuis la decision 36, toucher une valeur lui attribue un nom, et « Importer des noms »
 * relit le .csv du dossier une fois sa colonne « nom » remplie dans un tableur.
 *
 * Depuis la decision 38, « Suivi » ouvre l'etat du stock du dossier, et c'est lui le
 * bouton principal, avec le nombre d'articles percus : « Reprendre le scan », qui
 * l'etait depuis l'etape 5 de la refonte, reste au-dessus dans la couleur des autres
 * boutons. Echange demande par l'utilisateur.
 */
@Composable
fun FolderActionsScreen(
    onBack: () -> Unit,
    onConsult: () -> Unit,
    onExport: () -> Unit,
    onResume: (ScanMode) -> Unit,
    onTracking: () -> Unit,
    onSend: () -> Unit = {},
    viewModel: FolderDetailViewModel = hiltViewModel(),
    importViewModel: NameImportViewModel = hiltViewModel(),
) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val count by viewModel.itemCount.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val movementCount by viewModel.movementCount.collectAsStateWithLifecycle()
    val knownNames by viewModel.knownNames.collectAsStateWithLifecycle()
    val importReview by importViewModel.review.collectAsStateWithLifecycle()
    val importError by importViewModel.error.collectAsStateWithLifecycle()
    val imported by importViewModel.imported.collectAsStateWithLifecycle()

    var renaming by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf<ScanItemEntity?>(null) }
    var exchanging by remember { mutableStateOf(false) }

    val pickNames = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importViewModel.open(uri)
    }

    val snackbarHost = LocalSnackbarHostState.current
    val importErrorText = importError?.let { stringResource(it) }
    LaunchedEffect(importErrorText) {
        importErrorText?.let {
            snackbarHost.showSnackbar(it)
            importViewModel.consumeError()
        }
    }
    val importedText = imported?.let { pluralStringResource(R.plurals.names_imported, it, it) }
    LaunchedEffect(importedText) {
        importedText?.let {
            snackbarHost.showSnackbar(it)
            importViewModel.consumeImported()
        }
    }

    ScanListScaffold(
        title = folder?.name ?: stringResource(R.string.folders_title),
        subtitle = folder?.let { current ->
            stringResource(
                R.string.folder_header_details,
                DAY_FORMAT.format(Date(current.createdAt)),
                current.defaultScanMode.label,
            )
        },
        onBack = onBack,
        actions = {
            FolderOverflowMenu(
                onRename = { renaming = true },
                onDelete = { confirmingDelete = true },
            )
        },
        headerTrailing = { ItemCounter(count) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryButton(
                text = stringResource(R.string.folder_action_resume),
                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                // Droit a la camera, dans le dernier mode du dossier (decision 40).
                onClick = { folder?.let { onResume(it.defaultScanMode) } },
                modifier = Modifier.fillMaxWidth(),
            )
            TrackingEntryButton(
                // Le nom porte par un numero est celui qui detient l'article.
                outCount = items.count { it.assignedName != null },
                // Sans article, il n'y a rien a suivre.
                enabled = items.isNotEmpty(),
                onClick = onTracking,
            )
            SecondaryButton(
                text = stringResource(R.string.folder_action_consult),
                icon = Icons.Default.Visibility,
                onClick = onConsult,
                modifier = Modifier.fillMaxWidth(),
            )
            // Exporter, envoyer a un telephone et importer des noms en un seul bouton,
            // qui ouvre une feuille (decision 46, Q12 B).
            ImportExportButton(onClick = { exchanging = true })

            if (items.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.folder_detail_empty),
                    hint = stringResource(R.string.folder_detail_empty_hint),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle(
                        text = stringResource(R.string.folder_recent_values),
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp),
                    )
                    TextButton(onClick = onConsult) {
                        Text(stringResource(R.string.folder_see_all))
                    }
                }
                RecentValues(items.take(RECENT_VALUES), onItemClick = { naming = it })
            }
        }
    }

    naming?.let { item ->
        AssignNameDialog(
            value = item.value,
            currentName = item.assignedName,
            knownNames = knownNames,
            onConfirm = { name ->
                viewModel.assignName(item, name)
                naming = null
            },
            onDismiss = { naming = null },
        )
    }

    if (exchanging) {
        ChoiceSheet(
            title = stringResource(R.string.folder_action_import_export),
            choices = listOf(
                SheetChoice(
                    icon = ShareIcons.Export,
                    title = stringResource(R.string.folder_action_export),
                    hint = stringResource(R.string.folder_export_hint),
                    onClick = onExport,
                ),
                SheetChoice(
                    icon = ShareIcons.Qr,
                    title = stringResource(R.string.share_send_action),
                    hint = stringResource(R.string.share_send_hint),
                    onClick = onSend,
                ),
                SheetChoice(
                    icon = ShareIcons.Names,
                    title = stringResource(R.string.names_import),
                    hint = stringResource(R.string.names_import_hint),
                    // Sans numero, il n'y a rien a nommer.
                    enabled = items.isNotEmpty(),
                    onClick = { pickNames.launch(NAME_FILE_TYPES) },
                ),
            ),
            onDismiss = { exchanging = false },
        )
    }

    importReview?.let { review ->
        NameImportDialog(
            review = review,
            onConfirm = importViewModel::confirm,
            onDismiss = importViewModel::dismiss,
        )
    }

    if (renaming) {
        RenameFolderDialog(
            currentName = folder?.name.orEmpty(),
            onConfirm = {
                viewModel.rename(it)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }

    if (confirmingDelete) {
        DeleteFolderDialog(
            folderName = folder?.name.orEmpty(),
            itemCount = count,
            movementCount = movementCount,
            onConfirm = {
                confirmingDelete = false
                // Le dossier disparait : on quitte l'ecran qui le decrivait.
                viewModel.deleteFolder(onBack)
            },
            onDismiss = { confirmingDelete = false },
        )
    }
}

/**
 * L'entree du suivi : le bouton principal de la fiche, avec a droite le nombre
 * d'articles percus — on sait combien sont sortis sans ouvrir le Suivi.
 */
@Composable
private fun TrackingEntryButton(outCount: Int, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.tracking_title), maxLines = 1)
        Spacer(Modifier.weight(1f))
        Text(
            pluralStringResource(R.plurals.tracking_out_count, outCount, outCount),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** Nombre de valeurs montrees sur la fiche ; le reste est dans Consulter. */
private const val RECENT_VALUES = 5

/** Types proposes au selecteur de fichiers pour l'import des noms. */
private val NAME_FILE_TYPES =
    arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")

/**
 * Apercu des dernieres valeurs lues, la plus recente en tete. Toucher une ligne ouvre
 * l'attribution de son nom.
 */
@Composable
private fun RecentValues(items: List<ScanItemEntity>, onItemClick: (ScanItemEntity) -> Unit) {
    val nameAction = stringResource(R.string.name_dialog_title)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
    ) {
        Column {
            items.forEachIndexed { index, item ->
                RecentValueRow(
                    item = item,
                    modifier = Modifier.clickable(
                        onClickLabel = nameAction,
                        role = Role.Button,
                        onClick = { onItemClick(item) },
                    ),
                )
                if (index < items.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

/**
 * Une valeur de la fiche. Avec un nom (variante A, choisie le 2026-12-02) : le nom et
 * l'heure sur la premiere ligne, le numero en petit dessous, sur toute la largeur — il
 * n'est jamais coupe, et la ligne garde la hauteur qu'elle avait sans nom. Sans nom :
 * le numero comme avant, et l'invitation a en donner un.
 */
@Composable
private fun RecentValueRow(item: ScanItemEntity, modifier: Modifier = Modifier) {
    val time = ITEM_TIME_FORMAT.format(Date(item.scannedAt))
    val name = item.assignedName
    if (name == null) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.value, style = ScanValueTextStyle)
                AddNameHint()
            }
            ItemTime(time)
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    name,
                    style = AssignedNameTextStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .alignByBaseline(),
                )
                ItemTime(time, modifier = Modifier.alignByBaseline())
            }
            Text(
                item.value,
                style = ScanValueSmallTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ItemTime(time: String, modifier: Modifier = Modifier) {
    Text(
        time,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun FolderOverflowMenu(onRename: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    IconButton(onClick = { expanded = true }) {
        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.action_more))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.folder_rename)) },
            leadingIcon = {
                Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null)
            },
            onClick = {
                expanded = false
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.folder_delete)) },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
            onClick = {
                expanded = false
                onDelete()
            },
        )
    }
}

@Composable
private fun RenameFolderDialog(
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_rename)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.folder_new_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/**
 * La suppression d'un dossier emporte toutes ses lignes : elle est confirmee. Elle
 * emporte aussi le journal de son suivi, que rien d'autre n'efface : la fenetre le dit
 * des qu'il y en a un.
 */
@Composable
private fun DeleteFolderDialog(
    folderName: String,
    itemCount: Int,
    movementCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_delete)) },
        text = {
            Text(
                if (movementCount > 0) {
                    stringResource(
                        R.string.folder_delete_confirm_journal,
                        folderName,
                        itemCount,
                        movementCount,
                    )
                } else {
                    stringResource(R.string.folder_delete_confirm, folderName, itemCount)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.action_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Consulter : detail de la liste, avec l'entree "Lancer la fonction Comparer". */
@Composable
fun FolderDetailScreen(
    onBack: () -> Unit,
    onLaunchCompare: (Long) -> Unit,
    viewModel: FolderDetailViewModel = hiltViewModel(),
) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val lastDeleted by viewModel.lastDeleted.collectAsStateWithLifecycle()
    val knownNames by viewModel.knownNames.collectAsStateWithLifecycle()

    var naming by remember { mutableStateOf<ScanItemEntity?>(null) }

    val clipboard = LocalClipboardManager.current
    val snackbarHost = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.item_copied)
    val deletedMessage = stringResource(R.string.item_deleted)
    val undoLabel = stringResource(R.string.action_undo)

    // Une suppression est definitive en base : l'annulation doit rester a portee de main
    // le temps du message, pas plus.
    LaunchedEffect(lastDeleted) {
        if (lastDeleted != null) {
            val result = snackbarHost.showSnackbar(
                message = deletedMessage,
                actionLabel = undoLabel,
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoDelete()
            } else {
                viewModel.consumeDeletion()
            }
        }
    }

    ScanListScaffold(
        title = folder?.name ?: stringResource(R.string.folder_action_consult),
        subtitle = stringResource(R.string.folder_action_consult),
        onBack = onBack,
        headerTrailing = { ItemCounter(items.size) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                MenuCard(
                    title = stringResource(R.string.folder_launch_compare),
                    icon = Icons.Default.Compare,
                    onClick = { onLaunchCompare(viewModel.folderId) },
                )
            }

            if (items.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.folder_detail_empty),
                    hint = stringResource(R.string.folder_detail_empty_hint),
                )
            } else {
                HorizontalDivider()
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(items, key = { it.id }) { item ->
                        ScanItemRow(
                            item = item,
                            onName = { naming = item },
                            onCopy = {
                                clipboard.setText(AnnotatedString(item.value))
                                scope.launch { snackbarHost.showSnackbar(copiedMessage) }
                            },
                            onDelete = { viewModel.deleteItem(item) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    naming?.let { item ->
        AssignNameDialog(
            value = item.value,
            currentName = item.assignedName,
            knownNames = knownNames,
            onConfirm = { name ->
                viewModel.assignName(item, name)
                naming = null
            },
            onDismiss = { naming = null },
        )
    }
}

/**
 * Une ligne de Consulter. Meme principe que sur la fiche : le nom, quand il y en a un,
 * passe devant le numero, qui se replie dessous en petit. Toucher la ligne ouvre le nom ;
 * copier et supprimer gardent leurs boutons.
 */
@Composable
private fun ScanItemRow(
    item: ScanItemEntity,
    onName: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val name = item.assignedName
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = stringResource(R.string.name_dialog_title),
                role = Role.Button,
                onClick = onName,
            )
            .heightIn(min = 68.dp)
            .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (name != null) {
                Text(
                    name,
                    style = AssignedNameTextStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.value,
                    style = ScanValueSmallTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // Chasse fixe : evite toute confusion O/0 et I/l/1 a la relecture.
                Text(item.value, style = ScanValueTextStyle)
                AddNameHint()
            }
            Text(
                buildString {
                    append(item.mode.label)
                    item.symbology?.let { append(" · ").append(it) }
                    append(" · ").append(ITEM_TIME_FORMAT.format(Date(item.scannedAt)))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onCopy) {
            Icon(
                Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.item_copy),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Default.Delete,
                contentDescription = stringResource(R.string.action_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Exporter en .csv : les deux sous-entrees de la specification, choix du nom de
 * fichier et preferences d'envoi, puis l'envoi lui-meme.
 */
@Composable
fun FolderExportScreen(
    onBack: () -> Unit,
    onEmailPrefs: () -> Unit,
    detailViewModel: FolderDetailViewModel = hiltViewModel(),
    viewModel: ExportViewModel = hiltViewModel(),
) {
    val folder by detailViewModel.folder.collectAsStateWithLifecycle()
    val count by viewModel.itemCount.collectAsStateWithLifecycle()
    val fileName by viewModel.fileName.collectAsStateWithLifecycle()
    val resolvedName by viewModel.resolvedFileName.collectAsStateWithLifecycle()
    val tracked by viewModel.tracked.collectAsStateWithLifecycle()
    val movementCount by viewModel.movementCount.collectAsStateWithLifecycle()
    val trackedNames by viewModel.trackedFileNames.collectAsStateWithLifecycle()
    val prefs by viewModel.emailPrefs.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHost = LocalSnackbarHostState.current
    val errorText = error?.let { stringResource(it) }

    LaunchedEffect(errorText) {
        errorText?.let {
            snackbarHost.showSnackbar(it)
            viewModel.consumeError()
        }
    }

    ScanListScaffold(
        title = stringResource(R.string.export_title),
        subtitle = folder?.name,
        onBack = onBack,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                when {
                    count == 0 -> stringResource(R.string.export_empty)
                    // Dossier suivi : l'inventaire et le journal partent ensemble.
                    tracked -> stringResource(
                        R.string.export_tracked_ready,
                        pluralStringResource(R.plurals.tracking_article_count, count, count),
                        pluralStringResource(
                            R.plurals.tracking_movement_count,
                            movementCount,
                            movementCount,
                        ),
                    )
                    else -> stringResource(R.string.export_ready, count)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = fileName,
                onValueChange = viewModel::setFileName,
                label = {
                    Text(
                        stringResource(
                            if (tracked) R.string.export_file_names else R.string.export_file_name,
                        ),
                    )
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                supportingText = {
                    // L'assainissement est montre en direct : les caracteres interdits
                    // ne doivent pas se decouvrir une fois le mail parti.
                    if (tracked) {
                        Column { trackedNames.forEach { name -> Text(name) } }
                    } else {
                        Text(stringResource(R.string.export_final_name, resolvedName))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // Les colonnes de l'export simple ; les deux fichiers d'un dossier suivi
            // disent eux-memes ce qu'ils portent, par leur nom.
            if (!tracked) {
                Text(
                    stringResource(R.string.export_columns),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            MenuCard(
                title = stringResource(R.string.export_prefs),
                subtitle = if (prefs.recipient.isBlank()) {
                    stringResource(R.string.export_recipient_none)
                } else {
                    stringResource(R.string.export_recipient, prefs.recipient)
                },
                icon = Icons.Default.IosShare,
                onClick = onEmailPrefs,
            )

            PrimaryButton(
                text = stringResource(R.string.export_send),
                icon = Icons.AutoMirrored.Filled.Send,
                onClick = {
                    viewModel.buildShareIntent { intent ->
                        // Aucune application de messagerie n'est garantie presente :
                        // l'echec doit rester un message, jamais un plantage.
                        try {
                            context.startActivity(intent)
                        } catch (e: ActivityNotFoundException) {
                            viewModel.reportNoApp()
                        }
                    }
                },
                enabled = count > 0,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Nombre d'elements du dossier, dans l'en-tete bleu. */
@Composable
private fun ItemCounter(count: Int) {
    HeaderCounter(
        value = count.toString(),
        label = pluralStringResource(R.plurals.folder_item_label, count),
    )
}
