package com.scanlist.app.ui.scan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scanlist.app.R
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.ui.theme.shellColors

/*
 * Le mode du scan dans l'en-tete (decision 40). Un dossier se rouvre dans son dernier
 * mode sans passer par l'ecran de choix : la pastille dit lequel, et ouvre le menu des
 * quatre modes pour en changer. Variantes retenues par l'utilisateur sur apercu le
 * 2026-12-02 (docs/previews/mode-par-dossier) : la pastille plutot que la fleche seule,
 * le petit menu plutot qu'une feuille ou qu'un ecran.
 */

/**
 * La ligne sous le titre : le mode, precede du nom du dossier quand le titre ne le dit
 * pas — en suivi, le titre est le geste, « Perception » ou « Reintegration ».
 */
@Composable
internal fun ModeLine(
    mode: ScanMode,
    onModeSelected: (ScanMode) -> Unit,
    folderName: String? = null,
) {
    Row(
        modifier = Modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (folderName != null) {
            Text(
                folderName,
                style = MaterialTheme.typography.bodyLarge,
                color = shellColors.contentVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Le nom cede la place : la pastille reste entiere quel que soit le dossier.
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
        }
        ModeChip(mode = mode, onModeSelected = onModeSelected)
    }
}

@Composable
private fun ModeChip(mode: ScanMode, onModeSelected: (ScanMode) -> Unit) {
    val shell = shellColors
    var expanded by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                // Plus basse que les 48 dp d'une zone tactile pour ne pas grossir
                // l'en-tete au detriment de la camera : Compose etend de lui-meme la
                // zone qui repond au doigt autour d'un element plus petit.
                .heightIn(min = 34.dp)
                .clip(CircleShape)
                // Le meme voile clair que la bande du nom en suivi.
                .background(shell.content.copy(alpha = 0.14f))
                .clickable(
                    onClickLabel = stringResource(R.string.scan_mode_change),
                    role = Role.Button,
                    onClick = { expanded = true },
                )
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                mode.label,
                style = MaterialTheme.typography.bodyLarge,
                color = shell.content,
                maxLines = 1,
            )
            Icon(
                Icons.Default.ExpandMore,
                contentDescription = null,
                tint = shell.content,
                modifier = Modifier.size(20.dp),
            )
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ScanMode.entries.forEach { target ->
                val current = target == mode
                val tint = if (current) MaterialTheme.colorScheme.primary else Color.Unspecified
                DropdownMenuItem(
                    text = { Text(target.label, color = tint) },
                    trailingIcon = if (current) {
                        { Icon(Icons.Default.Check, contentDescription = null, tint = tint) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        // Le mode en cours ne rouvre rien : il referme seulement le menu.
                        if (!current) onModeSelected(target)
                    },
                    modifier = Modifier.semantics { selected = current },
                )
            }
        }
    }
}
