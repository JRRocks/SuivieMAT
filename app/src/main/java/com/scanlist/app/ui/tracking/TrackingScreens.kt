package com.scanlist.app.ui.tracking

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scanlist.app.R
import com.scanlist.app.data.db.entity.MovementEntity
import com.scanlist.app.domain.model.MovementKind
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.ui.common.EmptyState
import com.scanlist.app.ui.common.HeaderCounter
import com.scanlist.app.ui.common.PrimaryButton
import com.scanlist.app.ui.common.ScanListScaffold
import com.scanlist.app.ui.common.ScanModePicker
import com.scanlist.app.ui.common.SecondaryButton
import com.scanlist.app.ui.theme.AssignedNameTextStyle
import com.scanlist.app.ui.theme.ScanValueSmallTextStyle
import com.scanlist.app.ui.theme.ScanValueTextStyle
import com.scanlist.app.ui.theme.trackingColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Le suivi d'un dossier (decision 38) : perception et reintegration. Les pieces de ces
 * ecrans ont ete choisies par l'utilisateur sur apercu le 2026-12-02
 * (docs/previews/suivi) : une bande de couleur sur le bord de chaque ligne, verte en
 * stock et orange percu ; l'historique dans un ecran a part, ouvert par un petit bouton
 * de l'en-tete.
 */

/** Le format des lignes du dossier : un mouvement se lit a cote d'elles. */
private val MOVEMENT_TIME_FORMAT = SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE)

/** « Perception » ou « Reintegration » : le nom d'un sens de mouvement, a l'ecran. */
@get:StringRes
val MovementKind.labelRes: Int
    get() = when (this) {
        MovementKind.PERCEPTION -> R.string.tracking_perception
        MovementKind.REINTEGRATION -> R.string.tracking_reintegration
    }

/**
 * L'etat du stock d'un dossier : chaque article, en stock ou percu, et par qui.
 *
 * La liste garde l'ordre de Consulter : un article ne change pas de place en changeant
 * d'etat, seule sa bande change de couleur. Les deux compteurs vivent dans l'en-tete,
 * comme dans tous les ecrans, et servent de legende aux couleurs. « Perception » et
 * « Reintegration » sont fixes en bas, sous le pouce.
 */
@Composable
fun TrackingScreen(
    onBack: () -> Unit,
    onHistory: () -> Unit,
    onExport: () -> Unit,
    onPerception: () -> Unit,
    onReintegration: () -> Unit,
    viewModel: TrackingViewModel = hiltViewModel(),
) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val stock by viewModel.stock.collectAsStateWithLifecycle()
    val lines = stock?.lines

    ScanListScaffold(
        title = folder?.name ?: stringResource(R.string.tracking_title),
        subtitle = stringResource(R.string.tracking_title),
        onBack = onBack,
        actions = {
            IconButton(onClick = onHistory) {
                Icon(
                    Icons.Default.History,
                    contentDescription = stringResource(R.string.tracking_history_open),
                )
            }
            IconButton(onClick = onExport, enabled = !lines.isNullOrEmpty()) {
                Icon(
                    Icons.Default.IosShare,
                    contentDescription = stringResource(R.string.folder_action_export),
                )
            }
        },
        headerBottom = stock?.let { state ->
            { StockCounters(inStock = state.inStockCount, out = state.outCount) }
        },
        bottomBar = {
            TrackingBar(
                // Tous les articles peuvent etre deja percus : la perception reste
                // ouverte, un numero absent du dossier peut encore y entrer.
                canPerceive = !lines.isNullOrEmpty(),
                canReintegrate = (stock?.outCount ?: 0) > 0,
                onPerception = onPerception,
                onReintegration = onReintegration,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                // Pas encore lu : ni liste, ni message.
                lines == null -> Unit

                lines.isEmpty() -> EmptyState(
                    title = stringResource(R.string.tracking_empty),
                    hint = stringResource(R.string.tracking_empty_hint),
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    itemsIndexed(lines, key = { _, line -> line.item.id }) { index, line ->
                        StockRow(
                            line = line,
                            isFirst = index == 0,
                            isLast = index == lines.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

/** Les deux compteurs de l'en-tete : ils portent les couleurs des lignes qu'ils comptent. */
@Composable
private fun StockCounters(inStock: Int, out: Int) {
    val colors = trackingColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CounterChip(
            text = stringResource(R.string.tracking_in_stock_count, inStock),
            background = colors.inStockContainer,
            foreground = colors.inStock,
            modifier = Modifier.weight(1f),
        )
        CounterChip(
            text = pluralStringResource(R.plurals.tracking_out_count, out, out),
            background = colors.outContainer,
            foreground = colors.out,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CounterChip(
    text: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = foreground,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(background, MaterialTheme.shapes.small)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    )
}

/** Les lignes d'une liste forment une seule carte, arrondie a ses deux bouts. */
private fun cardShape(isFirst: Boolean, isLast: Boolean): RoundedCornerShape {
    val top = if (isFirst) 20.dp else 0.dp
    val bottom = if (isLast) 20.dp else 0.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/**
 * Un article. Percu : le nom et la date sur la premiere ligne, le numero en petit
 * dessous — la meme ligne que sur la fiche du dossier. En stock : le numero, et
 * « En stock ». La bande du bord dit l'etat d'un coup d'oeil ; elle n'est jamais seule a
 * le dire.
 */
@Composable
private fun StockRow(line: StockLine, isFirst: Boolean, isLast: Boolean) {
    val colors = trackingColors
    val holder = line.holder
    val state = stringResource(
        if (holder != null) R.string.tracking_out else R.string.tracking_in_stock,
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape(isFirst, isLast))
            .background(MaterialTheme.colorScheme.surface)
            .semantics(mergeDescendants = true) { stateDescription = state },
    ) {
        // Hauteur intrinseque : la bande prend exactement la hauteur du texte a cote.
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(if (holder != null) colors.outMark else colors.inStockMark),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .padding(start = 12.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (holder != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            holder,
                            style = AssignedNameTextStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .alignByBaseline(),
                        )
                        // Sans date : le nom a ete pose avant que le journal existe.
                        line.movedAt?.let { movedAt ->
                            Text(
                                MOVEMENT_TIME_FORMAT.format(Date(movedAt)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.alignByBaseline(),
                            )
                        }
                    }
                    Text(
                        line.item.value,
                        style = ScanValueSmallTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(line.item.value, style = ScanValueTextStyle)
                    Text(
                        state,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inStock,
                    )
                }
            }
        }
        if (!isLast) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Les deux gestes du suivi, fixes sous le pouce quelle que soit la longueur de la liste. */
@Composable
private fun TrackingBar(
    canPerceive: Boolean,
    canReintegrate: Boolean,
    onPerception: () -> Unit,
    onReintegration: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PrimaryButton(
                    text = stringResource(R.string.tracking_perception),
                    icon = Icons.AutoMirrored.Filled.CallMade,
                    onClick = onPerception,
                    enabled = canPerceive,
                    modifier = Modifier.weight(1f),
                )
                // Meme hauteur que son voisin : deux boutons cote a cote de tailles
                // differentes se liraient comme un defaut. Marges reduites : le mot le
                // plus long de l'ecran doit tenir dans une demi-largeur.
                SecondaryButton(
                    text = stringResource(R.string.tracking_reintegration),
                    icon = Icons.AutoMirrored.Filled.CallReceived,
                    onClick = onReintegration,
                    // Rien a rentrer tant que rien n'est sorti.
                    enabled = canReintegrate,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                )
            }
        }
    }
}

/**
 * L'historique d'un dossier : chaque mouvement, le plus recent en haut. Lecture seule —
 * le journal ne se corrige pas, une erreur se rattrape par le mouvement inverse.
 */
@Composable
fun TrackingHistoryScreen(
    onBack: () -> Unit,
    viewModel: TrackingViewModel = hiltViewModel(),
) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val movements by viewModel.movements.collectAsStateWithLifecycle()
    val list = movements

    ScanListScaffold(
        title = stringResource(R.string.tracking_history),
        subtitle = folder?.name,
        onBack = onBack,
        headerTrailing = list?.let { known ->
            {
                HeaderCounter(
                    value = known.size.toString(),
                    label = pluralStringResource(R.plurals.tracking_movement_label, known.size),
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                list == null -> Unit

                list.isEmpty() -> EmptyState(
                    title = stringResource(R.string.tracking_history_empty),
                    hint = stringResource(R.string.tracking_history_empty_hint),
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    itemsIndexed(list, key = { _, movement -> movement.id }) { index, movement ->
                        MovementRow(
                            movement = movement,
                            isFirst = index == 0,
                            isLast = index == list.lastIndex,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Un mouvement : son sens, en couleur et en toutes lettres, sa date ; puis la personne,
 * et le numero de l'article. Trois lignes : un numero de serie ne tient pas a cote d'un
 * mot comme « Reintegration » sur la largeur d'un telephone.
 */
@Composable
private fun MovementRow(movement: MovementEntity, isFirst: Boolean, isLast: Boolean) {
    val colors = trackingColors
    val isPerception = movement.kind == MovementKind.PERCEPTION
    val color = if (isPerception) colors.out else colors.inStock

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape(isFirst, isLast))
            .background(MaterialTheme.colorScheme.surface)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isPerception) {
                        Icons.AutoMirrored.Filled.CallMade
                    } else {
                        Icons.AutoMirrored.Filled.CallReceived
                    },
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(movement.kind.labelRes),
                    style = MaterialTheme.typography.titleSmall,
                    color = color,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    MOVEMENT_TIME_FORMAT.format(Date(movement.movedAt)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                movement.name,
                style = AssignedNameTextStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = TEXT_INDENT),
            )
            Text(
                movement.value,
                style = ScanValueSmallTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = TEXT_INDENT),
            )
        }
        if (!isLast) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Le nom et le numero s'alignent sous le mot, pas sous la fleche qui le precede. */
private val TEXT_INDENT = 28.dp

/**
 * Le choix du mode avant une perception ou une reintegration : le meme ecran que pour
 * « Reprendre le scan », le dernier mode du dossier en tete.
 */
@Composable
fun TrackingModeScreen(
    kind: MovementKind,
    onBack: () -> Unit,
    onModeSelected: (ScanMode) -> Unit,
    viewModel: TrackingViewModel = hiltViewModel(),
) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()

    ScanListScaffold(
        title = stringResource(kind.labelRes),
        subtitle = folder?.name,
        onBack = onBack,
    ) { padding ->
        ScanModePicker(
            onModeSelected = onModeSelected,
            highlighted = folder?.defaultScanMode,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        )
    }
}
