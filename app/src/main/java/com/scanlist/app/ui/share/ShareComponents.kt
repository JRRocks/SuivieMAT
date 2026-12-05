package com.scanlist.app.ui.share

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.scanlist.app.R
import com.scanlist.app.data.repository.FolderImportReview
import com.scanlist.app.data.repository.ShareArrival
import com.scanlist.app.domain.share.SharedComparison
import com.scanlist.app.domain.share.SharedFolder
import com.scanlist.app.share.NearbyPermissions
import com.scanlist.app.ui.common.PrimaryButton
import com.scanlist.app.ui.folders.NoWindowAnimation
import com.scanlist.app.ui.scan.InstantModalSheet
import com.scanlist.app.ui.theme.ScanValueSmallTextStyle

/** Une ligne d'une feuille de choix : icone, titre, explication, chevron (apercus Q8 C et Q12 B). */
data class SheetChoice(
    val icon: ImageVector,
    val title: String,
    val hint: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Feuille du bas a quelques choix : « Importer un dossier » (Dossiers), « Importer une
 * liste » (Comparer), « Importer / exporter » (fiche d'un dossier). Sans animation,
 * comme les autres feuilles (decision 32). Toucher une ligne ferme la feuille, puis agit.
 */
@Composable
fun ChoiceSheet(title: String, choices: List<SheetChoice>, onDismiss: () -> Unit) {
    InstantModalSheet(onDismiss = onDismiss) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        choices.forEachIndexed { index, choice ->
            if (index > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(start = 62.dp),
                )
            }
            val tint = if (choice.enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = choice.enabled, role = Role.Button) {
                        onDismiss()
                        choice.onClick()
                    }
                    .heightIn(min = 72.dp)
                    .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    choice.icon,
                    contentDescription = null,
                    tint = if (choice.enabled) MaterialTheme.colorScheme.primary else tint,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(choice.title, style = MaterialTheme.typography.titleMedium, color = if (choice.enabled) MaterialTheme.colorScheme.onSurface else tint)
                    Text(
                        choice.hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (choice.enabled) MaterialTheme.colorScheme.onSurfaceVariant else tint,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.size(20.dp))
    }
}

/**
 * Un ecran d'echec du partage (apercu Q16) : une icone, une phrase, un bouton — la
 * disposition de l'ecran « camera refusee ».
 */
@Composable
fun ShareStateBlock(icon: ImageVector, text: String, button: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        PrimaryButton(text = button, onClick = onClick)
    }
}

/**
 * Affiche [content] une fois l'autorisation « Appareils a proximite » accordee (ou la
 * position avant Android 12, comme l'exigent les services Google).
 *
 * Meme conduite que la camera : la demande part a l'ouverture ; apres un refus, un
 * bouton la relance ; refusee pour de bon, le bouton mene aux reglages, et
 * l'autorisation est relue au retour.
 */
@Composable
fun NearbyPermissionGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val permissions = remember { NearbyPermissions.required }
    var granted by remember { mutableStateOf(context.hasAll(permissions)) }
    var requested by remember { mutableStateOf(false) }
    var blocked by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        granted = permissions.all { result[it] == true || context.has(it) }
        requested = true
        blocked = !granted && (context as? Activity)?.let { activity ->
            permissions.filterNot(context::has).none {
                ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
            }
        } == true
    }

    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(permissions)
    }

    LifecycleResumeEffect(Unit) {
        if (!granted && context.hasAll(permissions)) granted = true
        onPauseOrDispose { }
    }

    when {
        granted -> content()
        !requested -> Unit
        blocked -> ShareStateBlock(
            icon = ShareIcons.Nearby,
            text = stringResource(R.string.share_permission_blocked),
            button = stringResource(R.string.scan_permission_settings),
            onClick = { context.openAppSettings() },
        )
        else -> ShareStateBlock(
            icon = ShareIcons.Nearby,
            text = stringResource(R.string.share_permission_required),
            button = stringResource(R.string.share_permission_grant),
            onClick = { launcher.launch(permissions) },
        )
    }
}

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun Context.hasAll(permissions: Array<String>) = permissions.all(::has)

internal fun Context.openAppSettings() {
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Bluetooth et Wi-Fi : la page des connexions du telephone. */
internal fun Context.openWirelessSettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

// ------------------------------------------------------------------ textes communs

/** « 148 numéros, dont 35 avec un nom » ; sans nom, le nombre seul. */
@Composable
fun numbersLine(count: Int, named: Int): String {
    val numbers = pluralStringResource(R.plurals.share_numbers, count, count)
    return if (named > 0) "$numbers, " + pluralStringResource(R.plurals.share_numbers_named, named, named) else numbers
}

/** « 148 numéros, dont 35 avec un nom · 80 mouvements · mode Code-barres et sa formule ». */
@Composable
fun folderContentLine(folder: SharedFolder): String {
    val parts = mutableListOf(numbersLine(folder.items.size, folder.items.count { it.assignedName != null }))
    if (folder.movements.isNotEmpty()) {
        parts += pluralStringResource(R.plurals.share_movements, folder.movements.size, folder.movements.size)
    }
    parts += stringResource(
        if (folder.hasFormulaForMode) R.string.share_mode_with_formula else R.string.share_mode,
        folder.defaultScanMode.label,
    )
    return parts.joinToString(" · ")
}

/** « 12 numéros, dont 5 validés · mode OCR et sa formule ». */
@Composable
fun comparisonContentLine(comparison: SharedComparison): String {
    val count = comparison.references.size
    val parts = mutableListOf(
        pluralStringResource(R.plurals.share_numbers, count, count) + ", " +
            pluralStringResource(R.plurals.share_validated, comparison.foundCount, comparison.foundCount),
    )
    comparison.scanMode?.let { mode ->
        parts += stringResource(
            if (comparison.ocrPattern != null && mode == com.scanlist.app.domain.model.ScanMode.OCR) {
                R.string.share_mode_with_formula
            } else {
                R.string.share_mode
            },
            mode.label,
        )
    }
    return parts.joinToString(" · ")
}

// ------------------------------------------------------------------ fenetres d'arrivee

/** Ce que l'utilisateur coche quand le nom existe deja ; rien n'est coche d'avance. */
enum class ArrivalChoice { NEW, MERGE }

@Composable
fun ArrivalDialog(
    arrival: ShareArrival,
    onConfirm: (ArrivalChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    var choice by remember(arrival) { mutableStateOf<ArrivalChoice?>(null) }
    val exists = when (arrival) {
        is ShareArrival.Folder -> arrival.existingId != null && arrival.merge != null
        is ShareArrival.Comparison -> arrival.existingId != null && arrival.merge != null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    exists -> stringResource(R.string.share_exists_title, arrivalName(arrival))
                    arrival is ShareArrival.Folder -> stringResource(R.string.share_arrival_folder_title)
                    else -> stringResource(R.string.share_arrival_comparison_title)
                },
            )
        },
        text = {
            NoWindowAnimation()
            Column {
                if (exists) {
                    Text(
                        receivedLine(arrival),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.selectableGroup()) {
                        ChoiceCard(
                            selected = choice == ArrivalChoice.NEW,
                            title = stringResource(
                                if (arrival is ShareArrival.Folder) R.string.share_choice_new_folder else R.string.share_choice_new_comparison,
                            ),
                            hint = newHint(arrival),
                            onSelect = { choice = ArrivalChoice.NEW },
                        )
                        ChoiceCard(
                            selected = choice == ArrivalChoice.MERGE,
                            title = stringResource(R.string.share_choice_merge),
                            hint = mergeHint(arrival),
                            onSelect = { choice = ArrivalChoice.MERGE },
                        )
                    }
                } else {
                    Text(
                        arrivalName(arrival),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    summaryLines(arrival).forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(if (exists) choice ?: return@TextButton else ArrivalChoice.NEW) },
                enabled = !exists || choice != null,
            ) {
                Text(stringResource(if (exists) R.string.action_confirm else R.string.names_import_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

private fun arrivalName(arrival: ShareArrival): String = when (arrival) {
    is ShareArrival.Folder -> arrival.folder.name
    is ShareArrival.Comparison -> arrival.comparison.name
}

@Composable
private fun summaryLines(arrival: ShareArrival): List<String> = when (arrival) {
    is ShareArrival.Folder -> {
        val folder = arrival.folder
        buildList {
            add(numbersLine(folder.items.size, folder.items.count { it.assignedName != null }))
            if (folder.movements.isNotEmpty()) {
                add(pluralStringResource(R.plurals.share_movements_logged, folder.movements.size, folder.movements.size))
            }
            add(
                stringResource(
                    if (folder.hasFormulaForMode) R.string.share_arrival_mode_with_formula else R.string.share_arrival_mode,
                    folder.defaultScanMode.label,
                ),
            )
        }
    }

    is ShareArrival.Comparison -> {
        val comparison = arrival.comparison
        val count = comparison.references.size
        buildList {
            add(
                pluralStringResource(R.plurals.share_numbers, count, count) + ", " +
                    pluralStringResource(R.plurals.share_validated, comparison.foundCount, comparison.foundCount),
            )
            comparison.scanMode?.let { mode ->
                add(
                    stringResource(
                        if (comparison.ocrPattern != null) R.string.share_arrival_mode_with_formula else R.string.share_arrival_mode,
                        mode.label,
                    ),
                )
            }
        }
    }
}

@Composable
private fun receivedLine(arrival: ShareArrival): String = when (arrival) {
    is ShareArrival.Folder -> {
        val folder = arrival.folder
        val named = folder.items.count { it.assignedName != null }
        stringResource(
            R.string.share_received_folder,
            pluralStringResource(R.plurals.share_numbers, folder.items.size, folder.items.size),
            pluralStringResource(R.plurals.share_names, named, named),
            pluralStringResource(R.plurals.share_movements, folder.movements.size, folder.movements.size),
        )
    }

    is ShareArrival.Comparison -> {
        val comparison = arrival.comparison
        val count = comparison.references.size
        stringResource(
            R.string.share_received_comparison,
            pluralStringResource(R.plurals.share_numbers, count, count),
            pluralStringResource(R.plurals.share_validated, comparison.foundCount, comparison.foundCount),
        )
    }
}

@Composable
private fun newHint(arrival: ShareArrival): String = when (arrival) {
    is ShareArrival.Folder -> stringResource(R.string.share_choice_new_folder_hint, arrival.newName)
    is ShareArrival.Comparison -> {
        val found = arrival.comparison.foundCount
        pluralStringResource(R.plurals.share_new_comparison_hint, found, found)
    }
}

@Composable
private fun mergeHint(arrival: ShareArrival): String = when (arrival) {
    is ShareArrival.Folder -> {
        val plan = arrival.merge
        val items = plan?.newItems?.size ?: 0
        val moves = plan?.newMovements?.size ?: 0
        val holders = plan?.holderUpdates?.size ?: 0
        stringResource(
            R.string.share_merge_folder_hint,
            pluralStringResource(R.plurals.share_merge_new_numbers, items, items),
            pluralStringResource(R.plurals.share_merge_new_movements, moves, moves),
            pluralStringResource(R.plurals.share_merge_holder_changes, holders, holders),
        )
    }

    is ShareArrival.Comparison -> {
        val plan = arrival.merge
        val green = plan?.turnedGreen?.size ?: 0
        stringResource(
            R.string.share_merge_comparison_hint,
            pluralStringResource(R.plurals.share_merge_turned_green, green, green),
            plan?.remainingMissing ?: 0,
        )
    }
}

/** Un choix coche dans une fenetre : la carte cochee prend le fond teinte (apercu Q11). */
@Composable
private fun ChoiceCard(selected: Boolean, title: String, hint: String, onSelect: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier = Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .then(
                if (selected) {
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer, shape)
                } else {
                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                },
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
        Column(modifier = Modifier.weight(1f).padding(top = 6.dp, end = 6.dp, bottom = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Le resume d'un fichier .csv avant de l'importer comme dossier (apercu Q11, ecran 5). */
@Composable
fun FolderImportDialog(review: FolderImportReview, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_import_title)) },
        text = {
            NoWindowAnimation()
            Column {
                Text(
                    review.fileName,
                    style = ScanValueSmallTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    numbersLine(review.itemCount, review.namedCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    stringResource(R.string.folder_import_new, review.folderName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.names_import_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Le bouton « Importer / exporter » de la fiche : icone, texte, chevron (apercu Q12). */
@Composable
fun ImportExportButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.FilledTonalButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp),
    ) {
        Icon(ShareIcons.ImportExport, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.folder_action_import_export), maxLines = 1, modifier = Modifier.weight(1f))
        Icon(ShareIcons.ExpandMore, contentDescription = null, modifier = Modifier.size(22.dp))
    }
}

/** Les icones du partage, celles des apercus valides. */
object ShareIcons {
    val Nearby: ImageVector get() = Icons.Default.NearMe
    val ImportExport: ImageVector get() = Icons.Default.ImportExport
    val ExpandMore: ImageVector get() = Icons.Default.ExpandMore
    val Bluetooth: ImageVector get() = Icons.Default.Bluetooth
    val Warning: ImageVector get() = Icons.Default.Warning
    val Phone: ImageVector get() = Icons.Default.PhoneAndroid
    val Qr: ImageVector get() = Icons.Default.QrCode2
    val QrScan: ImageVector get() = Icons.Default.QrCodeScanner
    val Waiting: ImageVector get() = Icons.Default.HourglassEmpty
    val Done: ImageVector get() = Icons.Default.CheckCircle
    val Import: ImageVector get() = Icons.Default.Download
    val File: ImageVector get() = Icons.Default.UploadFile
    val Export: ImageVector get() = Icons.Default.IosShare
    val Names: ImageVector get() = Icons.Default.FileDownload
}
