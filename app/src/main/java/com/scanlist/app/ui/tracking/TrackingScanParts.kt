package com.scanlist.app.ui.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scanlist.app.R
import com.scanlist.app.domain.names.AssignedName
import com.scanlist.app.domain.names.NameSuggestions
import com.scanlist.app.ui.folders.NoWindowAnimation
import com.scanlist.app.ui.scan.TrackedMovement
import com.scanlist.app.ui.theme.ScanValueTextStyle
import com.scanlist.app.ui.theme.shellColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Les pieces que le suivi ajoute a l'ecran de scan (decision 38). La camera, le tiroir
 * et le bandeau restent ceux de tous les scans : seuls le nom de la personne et les
 * lignes du tiroir sont propres au suivi.
 */

private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.FRANCE)

/**
 * Le nom de la personne qui percoit, rappele dans l'en-tete pendant tout le scan, et de
 * quoi passer a la suivante. Dans l'en-tete et non sur l'image : la camera reste
 * entiere, et le nom se lit en grand — c'est a lui que part chaque article lu.
 */
@Composable
internal fun HolderStrip(name: String, onChange: () -> Unit) {
    val shell = shellColors
    val change = stringResource(R.string.tracking_holder_change)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            // Un voile clair sur le bleu de l'en-tete : la bande se detache sans
            // introduire une couleur de plus.
            .background(shell.content.copy(alpha = 0.12f))
            .clickable(onClickLabel = change, role = Role.Button, onClick = onChange)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            Icons.Default.Person,
            contentDescription = null,
            tint = shell.contentVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(change, style = MaterialTheme.typography.labelLarge, color = shell.contentVariant)
    }
}

/**
 * La fenetre du nom, a l'entree d'une perception et a chaque « Changer ». Le nom est
 * obligatoire : « Scanner » reste eteint tant que le champ est vide. Un appui sur un nom
 * deja connu le choisit et ferme.
 *
 * Le champ s'ouvre vide meme quand un nom est en cours : « Changer » sert a passer a la
 * personne suivante, pas a corriger la precedente.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HolderDialog(
    currentName: String?,
    knownNames: List<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val suggestions = remember(knownNames, currentName, name) {
        NameSuggestions.suggest(knownNames.filter { it != currentName }, name)
    }
    val valid = AssignedName.normalize(name) != null
    val focusRequester = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            NoWindowAnimation()
            Text(stringResource(R.string.tracking_perception))
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= AssignedName.MAX_LENGTH) name = it },
                    label = { Text(stringResource(R.string.name_field_label)) },
                    singleLine = true,
                    trailingIcon = {
                        if (name.isNotEmpty()) {
                            IconButton(onClick = { name = "" }) {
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
                    keyboardActions = KeyboardActions(onDone = { if (valid) onConfirm(name) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                // Dans le contenu de la fenetre, pas a cote : demander le focus avant
                // que le champ existe fait planter l'ouverture (constate en 1.13).
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                if (suggestions.isNotEmpty()) {
                    Text(
                        stringResource(R.string.name_known),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { suggestion ->
                            SuggestionChip(
                                onClick = { onConfirm(suggestion) },
                                label = {
                                    Text(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = valid) {
                Text(stringResource(R.string.tracking_holder_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/**
 * Un mouvement pose pendant ce scan : le numero, puis la personne et l'heure. Pas de
 * croix pour le retirer, a la difference d'une capture : le journal ne s'efface pas, un
 * mouvement se rattrape par le mouvement inverse.
 */
@Composable
internal fun TrackedRow(movement: TrackedMovement) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(movement.value, style = ScanValueTextStyle)
        Text(
            stringResource(
                R.string.tracking_drawer_meta,
                movement.name,
                TIME_FORMAT.format(Date(movement.at)),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Un numero lu en perception n'est pas dans le dossier. L'utilisateur a choisi de l'y
 * ajouter, mais sur confirmation : une lecture de travers creerait sinon un article
 * toute seule. Le numero est montre en grand, dans la chasse fixe des valeurs, pour
 * etre compare a l'etiquette avant d'appuyer.
 */
@Composable
internal fun UnknownArticleDialog(
    value: String,
    holder: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            NoWindowAnimation()
            Text(stringResource(R.string.tracking_add_title))
        },
        text = {
            Column {
                Text(value, style = ScanValueTextStyle, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.tracking_add_text, holder))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.tracking_add_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
