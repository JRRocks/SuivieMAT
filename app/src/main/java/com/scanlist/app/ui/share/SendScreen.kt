package com.scanlist.app.ui.share

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.scanlist.app.R
import com.scanlist.app.data.repository.ShareRepository
import com.scanlist.app.domain.share.ShareCodec
import com.scanlist.app.domain.share.ShareFrames
import com.scanlist.app.domain.share.ShareInvite
import com.scanlist.app.domain.share.ShareInvites
import com.scanlist.app.domain.share.SharedPayload
import com.scanlist.app.share.LinkFailure
import com.scanlist.app.share.PhoneLink
import com.scanlist.app.share.QrCodes
import com.scanlist.app.share.SendEvent
import com.scanlist.app.ui.common.ScanListScaffold
import com.scanlist.app.ui.navigation.Routes
import com.scanlist.app.ui.scan.KeepScreenOn
import com.scanlist.app.ui.theme.compareColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Ou en est le telephone qui envoie. */
sealed interface SendPhase {
    data object Loading : SendPhase
    data object Waiting : SendPhase
    data class Sending(val fraction: Float) : SendPhase
    data object Sent : SendPhase
    data object Radio : SendPhase
    data object Permission : SendPhase
    data object Failed : SendPhase
}

data class SendState(
    val payload: SharedPayload? = null,
    /** Ce que porte le QR code : de quoi relier, pas le dossier (decision 45). */
    val invite: String? = null,
    val phase: SendPhase = SendPhase.Loading,
)

/**
 * Le telephone qui envoie (decisions 45 et 46) : il prepare le bloc, affiche un seul QR
 * code, s'annonce, puis envoie a celui qui presente le jeton du code.
 */
@HiltViewModel
class SendViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val shareRepository: ShareRepository,
    private val link: PhoneLink,
) : ViewModel() {

    private val folderId: Long = savedStateHandle.get<Long>(Routes.ARG_FOLDER_ID) ?: Routes.NO_ID
    private val sessionId: Long = savedStateHandle.get<Long>(Routes.ARG_SESSION_ID) ?: Routes.NO_ID
    private val token = ShareInvites.newToken()
    private var frames: List<ByteArray> = emptyList()
    private var job: Job? = null

    private val _state = MutableStateFlow(SendState())
    val state: StateFlow<SendState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val payload = withContext(Dispatchers.IO) {
                if (folderId != Routes.NO_ID) {
                    shareRepository.outgoingFolder(folderId)
                } else {
                    shareRepository.outgoingComparison(sessionId)
                }
            } ?: run {
                _state.update { it.copy(phase = SendPhase.Failed) }
                return@launch
            }
            frames = withContext(Dispatchers.Default) { ShareFrames.split(ShareCodec.encode(payload)) }
            val kind = if (payload is SharedPayload.Folder) ShareInvite.Kind.FOLDER else ShareInvite.Kind.COMPARISON
            _state.value = SendState(
                payload = payload,
                invite = ShareInvites.encode(ShareInvite(token, kind, payload.name)),
                phase = SendPhase.Waiting,
            )
        }
    }

    /** Une fois l'autorisation accordee et le bloc pret : le telephone s'annonce. */
    fun start() {
        if (frames.isEmpty() || job?.isActive == true || _state.value.phase == SendPhase.Sent) return
        job = viewModelScope.launch {
            link.send(token, frames).collect { event ->
                val phase = when (event) {
                    SendEvent.Waiting -> SendPhase.Waiting
                    is SendEvent.Sending -> SendPhase.Sending(event.fraction)
                    SendEvent.Sent -> SendPhase.Sent
                    is SendEvent.Failed -> when (event.reason) {
                        LinkFailure.PERMISSION -> SendPhase.Permission
                        LinkFailure.RADIO -> SendPhase.Radio
                        LinkFailure.DISCONNECTED -> SendPhase.Failed
                    }
                }
                _state.update { it.copy(phase = phase) }
                // Fini ou en echec : on cesse de s'annoncer.
                if (phase !is SendPhase.Waiting && phase !is SendPhase.Sending) job?.cancel()
            }
        }
    }

    fun retry() {
        job?.cancel()
        job = null
        _state.update { it.copy(phase = SendPhase.Waiting) }
        start()
    }
}

@Composable
fun SendScreen(onBack: () -> Unit, viewModel: SendViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    KeepScreenOn()
    FullBrightness()

    ScanListScaffold(
        title = state.payload?.name.orEmpty(),
        subtitle = stringResource(R.string.share_send_action),
        onBack = onBack,
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            NearbyPermissionGate {
                LaunchedEffect(state.invite) {
                    if (state.invite != null) viewModel.start()
                }
                when (val phase = state.phase) {
                    SendPhase.Loading -> Unit
                    SendPhase.Waiting, is SendPhase.Sending, SendPhase.Sent -> SendContent(state, phase)
                    SendPhase.Radio -> RadioOffBlock(onReturn = viewModel::retry)
                    SendPhase.Permission -> ShareStateBlock(
                        icon = ShareIcons.Nearby,
                        text = stringResource(R.string.share_permission_blocked),
                        button = stringResource(R.string.scan_permission_settings),
                        onClick = { context.openAppSettings() },
                    )
                    SendPhase.Failed -> ShareStateBlock(
                        icon = ShareIcons.Warning,
                        text = stringResource(R.string.share_send_failed),
                        button = stringResource(R.string.share_retry),
                        onClick = viewModel::retry,
                    )
                }
            }
        }
    }
}

/**
 * Bluetooth ou Wi-Fi eteint (apercu Q16, ecran 2). Au retour des reglages, la liaison
 * est retentee d'elle-meme ; jamais avant, sans quoi l'echec relancerait l'essai en
 * boucle.
 */
@Composable
internal fun RadioOffBlock(onReturn: () -> Unit) {
    val context = LocalContext.current
    var openedSettings by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (openedSettings) {
            openedSettings = false
            onReturn()
        }
        onPauseOrDispose { }
    }
    ShareStateBlock(
        icon = ShareIcons.Bluetooth,
        text = stringResource(R.string.share_radio_off),
        button = stringResource(R.string.scan_permission_settings),
        onClick = {
            openedSettings = true
            context.openWirelessSettings()
        },
    )
}

@Composable
private fun SendContent(state: SendState, phase: SendPhase) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (phase == SendPhase.Waiting) {
            val invite = state.invite.orEmpty()
            val bitmap = remember(invite) { QrCodes.bitmap(invite).asImageBitmap() }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(20.dp))
                    // Toujours blanc, theme sombre compris : le code doit trancher.
                    .background(Color.White)
                    .padding(16.dp),
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    // Un module, un carre net : jamais de flou entre noir et blanc.
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.size(250.dp),
                )
            }
            StatusRow(ShareIcons.Waiting, stringResource(R.string.share_waiting), muted = true)
            Instructions()
        } else {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(282.dp),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Icon(ShareIcons.Done, contentDescription = null, tint = compareColors.progress, modifier = Modifier.size(72.dp))
                    Text(stringResource(R.string.share_linked), style = MaterialTheme.typography.titleMedium)
                }
            }
            val fraction = (phase as? SendPhase.Sending)?.fraction ?: 1f
            Column {
                if (phase == SendPhase.Sent) {
                    StatusRow(ShareIcons.Done, stringResource(R.string.share_sent), muted = false)
                } else {
                    StatusRow(
                        ShareIcons.ImportExport,
                        stringResource(R.string.share_sending, (fraction * 100).toInt()),
                        muted = false,
                    )
                }
                ProgressBar(fraction)
            }
            if (phase != SendPhase.Sent) {
                Text(
                    stringResource(R.string.share_sending_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.payload?.let { ContentCard(it) }
    }
}

@Composable
private fun StatusRow(icon: ImageVector, text: String, muted: Boolean) {
    val color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

@Composable
internal fun ProgressBar(fraction: Float) {
    Box(
        modifier = Modifier
            .padding(top = 12.dp)
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(8.dp)
                .background(compareColors.progress),
        )
    }
}

/** « Sur l'autre telephone : Dossiers, l'icone [import] en haut, puis « Autre telephone ». » */
@Composable
private fun Instructions() {
    val marker = "￼"
    val text = stringResource(R.string.share_send_instructions, marker)
    val at = text.indexOf(marker)
    val annotated = buildAnnotatedString {
        append(text.substring(0, at))
        appendInlineContent("icone", "[icone]")
        append(text.substring(at + marker.length))
    }
    val inline = mapOf(
        "icone" to InlineTextContent(Placeholder(1.2.em, 1.2.em, PlaceholderVerticalAlign.TextCenter)) {
            Icon(ShareIcons.Import, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
    Text(
        annotated,
        inlineContent = inline,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ContentCard(payload: SharedPayload) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text(
                stringResource(R.string.share_content_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when (payload) {
                    is SharedPayload.Folder -> folderContentLine(payload.folder)
                    is SharedPayload.Comparison -> comparisonContentLine(payload.comparison)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** L'ecran au plus clair tant qu'il montre le code : il doit se lire d'un autre telephone. */
@Composable
private fun FullBrightness() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val before = window?.attributes?.screenBrightness
        window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
        onDispose {
            if (window != null && before != null) {
                window.attributes = window.attributes.apply { screenBrightness = before }
            }
        }
    }
}
