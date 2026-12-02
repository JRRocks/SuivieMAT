package com.scanlist.app.ui.folders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import com.scanlist.app.R
import com.scanlist.app.domain.names.AssignedName
import com.scanlist.app.domain.names.NameSuggestions
import com.scanlist.app.ui.theme.ScanValueSmallTextStyle

/*
 * Attribution d'un nom a un numero : « qui a quoi » (decision 36). Les variantes de ces
 * pieces ont ete choisies par l'utilisateur sur apercu le 2026-12-02 (docs/previews/noms).
 */

/** Sous un numero sans nom : dit que la ligne se touche, et montre ce qui reste a faire. */
@Composable
internal fun AddNameHint(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            Icons.Default.PersonAdd,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(R.string.name_add),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Les fenetres s'ouvrent et se ferment sans animation, comme le reste (decision 32). */
@Composable
internal fun NoWindowAnimation() {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { window?.setWindowAnimations(0) }
}

/**
 * La fenetre ouverte en touchant une ligne : le numero, le champ du nom, et les noms
 * deja saisis. Un appui sur l'un d'eux l'attribue et ferme ; champ vide puis « Valider »
 * retire le nom.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssignNameDialog(
    value: String,
    currentName: String?,
    knownNames: List<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // Le curseur en fin de nom : on vient le plus souvent corriger la fin, pas le debut.
    var field by remember {
        val text = currentName.orEmpty()
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    val suggestions = remember(knownNames, field.text) {
        NameSuggestions.suggest(knownNames, field.text)
    }
    val focusRequester = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            NoWindowAnimation()
            Text(stringResource(R.string.name_dialog_title))
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(value, style = ScanValueSmallTextStyle)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = field,
                    onValueChange = { if (it.text.length <= AssignedName.MAX_LENGTH) field = it },
                    label = { Text(stringResource(R.string.name_field_label)) },
                    singleLine = true,
                    trailingIcon = {
                        if (field.text.isNotEmpty()) {
                            IconButton(onClick = { field = TextFieldValue("") }) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = stringResource(R.string.name_clear),
                                )
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onConfirm(field.text) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                // La fenetre ne sert qu'a ecrire un nom : le clavier vient avec elle.
                // L'effet vit ici, dans le contenu de la fenetre, et non a cote d'elle :
                // la fenetre se compose a part, et demander le focus avant que son champ
                // existe fait planter l'ouverture.
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                if (suggestions.isNotEmpty()) {
                    Text(
                        stringResource(R.string.name_known),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { name ->
                            SuggestionChip(
                                onClick = { onConfirm(name) },
                                label = {
                                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(field.text) }) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Nombre de numeros absents nommes dans le resume ; les suivants sont comptes. */
private const val UNKNOWN_SHOWN = 3

/**
 * Le resume d'un import de noms, montre avant d'ecrire quoi que ce soit : ce qui serait
 * ajoute, ce qui serait remplace, et les numeros du fichier laisses de cote.
 */
@Composable
internal fun NameImportDialog(
    review: NameImportReview,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val plan = review.plan

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            NoWindowAnimation()
            Text(stringResource(R.string.names_import))
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(review.fileName)
                if (!plan.hasChanges) {
                    Text(
                        stringResource(R.string.names_import_nothing),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                if (plan.toAdd.isNotEmpty()) {
                    ImportLine(plan.toAdd.size, R.plurals.names_import_add)
                }
                if (plan.toReplace.isNotEmpty()) {
                    ImportLine(plan.toReplace.size, R.plurals.names_import_replace)
                }
                if (plan.unknownValues.isNotEmpty()) {
                    ImportLine(plan.unknownValues.size, R.plurals.names_import_unknown) {
                        plan.unknownValues.take(UNKNOWN_SHOWN).forEach { value ->
                            Text(value, style = ScanValueSmallTextStyle)
                        }
                        val more = plan.unknownValues.size - UNKNOWN_SHOWN
                        if (more > 0) {
                            Text(
                                pluralStringResource(R.plurals.names_import_more, more, more),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (plan.hasChanges) {
                TextButton(onClick = onConfirm) {
                    Text(stringResource(R.string.names_import_confirm))
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        },
        dismissButton = {
            if (plan.hasChanges) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** Une ligne du resume : le nombre en grand, ce qu'il compte, et un detail eventuel. */
@Composable
private fun ImportLine(
    count: Int,
    label: Int,
    detail: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            count.toString(),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier
                .widthIn(min = 22.dp)
                .alignByBaseline(),
        )
        // La colonne s'aligne par sa premiere ligne : le nombre et son libelle
        // partagent la meme ligne de base malgre leurs tailles differentes.
        Column(
            modifier = Modifier
                .weight(1f)
                .alignByBaseline(),
        ) {
            Text(
                pluralStringResource(label, count),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            detail()
        }
    }
}
