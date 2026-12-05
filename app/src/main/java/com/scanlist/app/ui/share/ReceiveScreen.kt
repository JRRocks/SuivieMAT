package com.scanlist.app.ui.share

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.scanlist.app.R
import com.scanlist.app.data.repository.ShareArrival
import com.scanlist.app.data.repository.ShareDestination
import com.scanlist.app.data.repository.ShareRepository
import com.scanlist.app.domain.model.ScanMode
import com.scanlist.app.domain.share.ShareCodec
import com.scanlist.app.domain.share.ShareInvite
import com.scanlist.app.domain.share.ShareInvites
import com.scanlist.app.scanner.BarcodeAnalyzer
import com.scanlist.app.scanner.DetectedCode
import com.scanlist.app.share.LinkFailure
import com.scanlist.app.share.PhoneLink
import com.scanlist.app.share.ReceiveEvent
import com.scanlist.app.ui.common.ScanListScaffold
import com.scanlist.app.ui.scan.CameraPermissionGate
import com.scanlist.app.ui.scan.CameraPreview
import com.scanlist.app.ui.scan.KeepScreenOn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/** Ou en est le telephone qui recoit. */
sealed interface ReceivePhase {
    /** La camera cherche le code de l'autre telephone. */
    data object Aiming : ReceivePhase

    data class Receiving(val name: String, val fraction: Float) : ReceivePhase

    /** Tout est arrive : le resume, avant d'ecrire quoi que ce soit. */
    data class Arrival(val arrival: ShareArrival) : ReceivePhase

    data class Cut(val name: String) : ReceivePhase
    data class OtherVersion(val name: String?) : ReceivePhase
    data object Radio : ReceivePhase
    data object Permission : ReceivePhase
}

/**
 * Le telephone qui recoit (decisions 45 et 46) : il lit le code, se relie, recoit le
 * bloc, le relit, puis montre le resume. Rien n'est ecrit avant « Importer » ou
 * « Valider » ; une liaison coupee ne laisse rien derriere elle.
 */
@HiltViewModel
class ReceiveViewModel @Inject constructor(
    private val shareRepository: ShareRepository,
    private val link: PhoneLink,
) : ViewModel() {

    private val _phase = MutableStateFlow<ReceivePhase>(ReceivePhase.Aiming)
    val phase: StateFlow<ReceivePhase> = _phase.asStateFlow()

    private val _destination = MutableStateFlow<ShareDestination?>(null)
    val destination: StateFlow<ShareDestination?> = _destination.asStateFlow()

    /** Lu sur le fil de l'analyse : un seul code est retenu, les images suivantes ne font rien. */
    private val reading = AtomicBoolean(true)
    private var job: Job? = null

    /** Appele par l'analyseur, hors du fil principal : rien de lourd ici. */
    fun onCodes(codes: List<DetectedCode>) {
        if (!reading.get()) return
        for (code in codes) {
            when (val read = ShareInvites.read(code.value)) {
                is ShareInvites.Read.Ok -> if (reading.compareAndSet(true, false)) {
                    viewModelScope.launch { connect(read.invite) }
                    return
                }
                is ShareInvites.Read.OtherVersion -> if (reading.compareAndSet(true, false)) {
                    _phase.value = ReceivePhase.OtherVersion(null)
                    return
                }
                // Une etiquette, un autre code : rien (decision 7).
                ShareInvites.Read.NotAnInvite -> Unit
            }
        }
    }

    private fun connect(invite: ShareInvite) {
        val name = invite.name
        _phase.value = ReceivePhase.Receiving(name, 0f)
        job?.cancel()
        job = viewModelScope.launch {
            link.receive(invite.token).collect { event ->
                when (event) {
                    ReceiveEvent.Searching -> Unit
                    is ReceiveEvent.Receiving -> _phase.value = ReceivePhase.Receiving(name, event.fraction)
                    is ReceiveEvent.Received -> {
                        _phase.value = ReceivePhase.Receiving(name, 1f)
                        _phase.value = arrive(name, event.block)
                        job?.cancel()
                    }
                    is ReceiveEvent.Failed -> {
                        _phase.value = when (event.reason) {
                            LinkFailure.PERMISSION -> ReceivePhase.Permission
                            LinkFailure.RADIO -> ReceivePhase.Radio
                            LinkFailure.DISCONNECTED -> ReceivePhase.Cut(name)
                        }
                        job?.cancel()
                    }
                }
            }
        }
    }

    private suspend fun arrive(name: String, block: ByteArray): ReceivePhase =
        when (val decoded = withContext(Dispatchers.Default) { ShareCodec.decode(block) }) {
            is ShareCodec.Decoded.Ok -> ReceivePhase.Arrival(withContext(Dispatchers.IO) { shareRepository.arrival(decoded.payload) })
            is ShareCodec.Decoded.OtherVersion -> ReceivePhase.OtherVersion(name)
            ShareCodec.Decoded.Corrupted -> ReceivePhase.Cut(name)
        }

    /** « Importer » ou « Valider » : c'est ici, et seulement ici, que la base est ecrite. */
    fun confirm(choice: ArrivalChoice) {
        val arrival = (_phase.value as? ReceivePhase.Arrival)?.arrival ?: return
        viewModelScope.launch {
            val destination = withContext(Dispatchers.IO) {
                when (choice) {
                    ArrivalChoice.NEW -> shareRepository.receiveAsNew(arrival)
                    ArrivalChoice.MERGE -> shareRepository.merge(arrival)
                }
            }
            _destination.value = destination
        }
    }

    fun consumeDestination() {
        _destination.value = null
    }

    /** « Recommencer » : la camera cherche de nouveau un code. */
    fun retry() {
        job?.cancel()
        job = null
        _phase.value = ReceivePhase.Aiming
        reading.set(true)
    }

    override fun onCleared() {
        job?.cancel()
    }
}

@Composable
fun ReceiveScreen(
    onBack: () -> Unit,
    onArrived: (ShareDestination) -> Unit,
    viewModel: ReceiveViewModel = hiltViewModel(),
) {
    val phase by viewModel.phase.collectAsStateWithLifecycle()
    val destination by viewModel.destination.collectAsStateWithLifecycle()
    val context = LocalContext.current
    KeepScreenOn()

    LaunchedEffect(destination) {
        destination?.let {
            viewModel.consumeDestination()
            onArrived(it)
        }
    }

    val subtitle = when (val current = phase) {
        is ReceivePhase.Receiving, is ReceivePhase.Arrival -> stringResource(R.string.share_linked)
        is ReceivePhase.Cut -> current.name
        is ReceivePhase.OtherVersion -> current.name ?: stringResource(R.string.share_receive_subtitle)
        else -> stringResource(R.string.share_receive_subtitle)
    }

    ScanListScaffold(
        title = stringResource(R.string.share_receive_title),
        subtitle = subtitle,
        onBack = onBack,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            NearbyPermissionGate {
                when (val current = phase) {
                    ReceivePhase.Aiming, is ReceivePhase.Receiving, is ReceivePhase.Arrival ->
                        ReceiveCamera(current, viewModel::onCodes)
                    is ReceivePhase.Cut -> ShareStateBlock(
                        icon = ShareIcons.Warning,
                        text = stringResource(R.string.share_cut),
                        button = stringResource(R.string.share_retry),
                        onClick = viewModel::retry,
                    )
                    is ReceivePhase.OtherVersion -> ShareStateBlock(
                        icon = ShareIcons.Phone,
                        text = stringResource(R.string.share_other_version),
                        button = stringResource(R.string.action_close),
                        onClick = onBack,
                    )
                    ReceivePhase.Radio -> RadioOffBlock(onReturn = viewModel::retry)
                    ReceivePhase.Permission -> ShareStateBlock(
                        icon = ShareIcons.Nearby,
                        text = stringResource(R.string.share_permission_blocked),
                        button = stringResource(R.string.scan_permission_settings),
                        onClick = { context.openAppSettings() },
                    )
                }
            }
        }
    }

    (phase as? ReceivePhase.Arrival)?.let { current ->
        ArrivalDialog(
            arrival = current.arrival,
            onConfirm = viewModel::confirm,
            // Annuler : rien n'a ete ecrit, on quitte.
            onDismiss = onBack,
        )
    }
}

@Composable
private fun ReceiveCamera(phase: ReceivePhase, onCodes: (List<DetectedCode>) -> Unit) {
    val aiming = phase == ReceivePhase.Aiming
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
        ) {
            CameraPermissionGate {
                // Cree avec la camera : ML Kit ne s'ouvre que si l'image s'affiche.
                val analyzer = remember { BarcodeAnalyzer(ScanMode.QR_CODE, onCodes) }
                DisposableEffect(analyzer) { onDispose { analyzer.close() } }
                CameraPreview(analyzer = analyzer, torchEnabled = false, modifier = Modifier.fillMaxSize())
            }
            if (aiming) {
                Viewfinder(Modifier.align(Alignment.Center))
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp)) {
                when (phase) {
                    is ReceivePhase.Receiving, is ReceivePhase.Arrival -> {
                        val name = (phase as? ReceivePhase.Receiving)?.name
                            ?: (phase as ReceivePhase.Arrival).arrival.let {
                                when (it) {
                                    is ShareArrival.Folder -> it.folder.name
                                    is ShareArrival.Comparison -> it.comparison.name
                                }
                            }
                        val fraction = (phase as? ReceivePhase.Receiving)?.fraction ?: 1f
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.share_receiving, (fraction * 100).toInt()),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ProgressBar(fraction)
                        Text(
                            stringResource(R.string.share_receiving_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(ShareIcons.QrScan, contentDescription = null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(R.string.share_receive_aim), style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            stringResource(R.string.share_receive_aim_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Le cadre de visee : quatre coins blancs arrondis, comme sur l'apercu (Q15, ecran 4). */
@Composable
private fun Viewfinder(modifier: Modifier) {
    Canvas(modifier = modifier.size(260.dp)) {
        val stroke = 4.dp.toPx()
        val length = 34.dp.toPx()
        val radius = 14.dp.toPx()
        val half = stroke / 2
        // Le coin haut gauche, puis le meme tourne de quart de tour en quart de tour.
        val corner = Path().apply {
            moveTo(half, length)
            lineTo(half, radius)
            arcTo(Rect(half, half, half + 2 * radius, half + 2 * radius), 180f, 90f, false)
            lineTo(length, half)
        }
        listOf(0f, 90f, 180f, 270f).forEach { degrees ->
            rotate(degrees) { drawPath(corner, Color.White, style = Stroke(width = stroke)) }
        }
    }
}
