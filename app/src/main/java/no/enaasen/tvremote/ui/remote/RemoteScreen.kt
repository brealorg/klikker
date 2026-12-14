package no.enaasen.tvremote.ui.remote

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import no.enaasen.tvremote.R
import no.enaasen.tvremote.data.apps.AppCatalog
import no.enaasen.tvremote.data.model.AppShortcut
import no.enaasen.tvremote.data.model.ConnectionState
import no.enaasen.tvremote.data.model.ReceiverStatus
import no.enaasen.tvremote.data.model.ceilingHalfSteps
import no.enaasen.tvremote.data.model.Scene
import no.enaasen.tvremote.data.model.Tv
import no.enaasen.tvremote.data.model.TvStatus
import no.enaasen.tvremote.data.model.tv
import no.enaasen.tvremote.data.model.volumeLabel
import no.enaasen.tvremote.data.nowplaying.forApp

@Composable
fun RemoteRoute(
    onAddTv: () -> Unit,
    onPairTv: (Tv) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: RemoteViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    RemoteScreen(
        uiState = uiState,
        actions = RemoteActions(
            onAddTv = onAddTv,
            onPairTv = onPairTv,
            onOpenSettings = onOpenSettings,
            onOpenDiagnostics = onOpenDiagnostics,
            onSelectTv = viewModel::selectTv,
            onRemoveTv = viewModel::removeTv,
            onSetTvUsesReceiver = viewModel::setTvUsesReceiver,
            onSaveVolumeHost = viewModel::saveVolumeHost,
            onResetVolumeHostCheck = viewModel::resetVolumeHostCheck,
            onRetry = viewModel::retry,
            onKey = viewModel::sendKey,
            onHoldKey = viewModel::holdKey,
            onMove = viewModel::move,
            onLaunch = viewModel::launch,
            onAddShortcut = viewModel::addShortcut,
            onRemoveShortcut = viewModel::removeShortcut,
            onRenameShortcut = viewModel::renameShortcut,
            onRunScene = viewModel::runScene,
            onSaveScene = viewModel::saveScene,
            onRemoveScene = viewModel::removeScene,
            onTextChange = viewModel::setText,
            onTogglePower = viewModel::togglePower,
            onSeek = viewModel::seek,
            onSubmitText = viewModel::submitText,
            onUpdate = viewModel::update,
            onDismissUpdate = viewModel::dismissUpdate,
        ),
    )
}

class RemoteActions(
    val onAddTv: () -> Unit,
    val onPairTv: (Tv) -> Unit,
    val onOpenSettings: () -> Unit,
    val onOpenDiagnostics: () -> Unit,
    val onSelectTv: (Tv) -> Unit,
    val onRemoveTv: (Tv) -> Unit,
    val onSetTvUsesReceiver: (Tv, Boolean) -> Unit,
    val onSaveVolumeHost: (Tv, String) -> Unit,
    val onResetVolumeHostCheck: () -> Unit,
    val onRetry: () -> Unit,
    val onKey: (Int) -> Unit,
    val onHoldKey: (Int, Boolean) -> Unit,
    val onMove: (SwipeDirection) -> Unit,
    val onLaunch: (AppShortcut) -> Unit,
    val onAddShortcut: (label: String, packageName: String) -> Unit,
    val onRemoveShortcut: (AppShortcut) -> Unit,
    val onRenameShortcut: (AppShortcut, String) -> Unit,
    val onRunScene: (Scene) -> Unit,
    val onSaveScene: (String) -> Unit,
    val onRemoveScene: (Scene) -> Unit,
    val onTextChange: (String) -> Unit,
    val onTogglePower: () -> Unit,
    val onSeek: (packageName: String, positionMs: Long) -> Unit,
    val onSubmitText: () -> Unit,
    val onUpdate: () -> Unit,
    val onDismissUpdate: () -> Unit,
)

@Composable
internal fun RemoteScreen(uiState: RemoteUiState, actions: RemoteActions) {
    val tv = uiState.connection.tv
    when {
        uiState.connection == ConnectionState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            CircularProgressIndicator()
        }
        tv == null -> NoTvScreen(onAddTv = actions.onAddTv)
        else -> RemoteControlScreen(tv, uiState, actions)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoTvScreen(onAddTv: () -> Unit) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_tv_fill1),
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(stringResource(R.string.no_tv_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                text = stringResource(R.string.no_tv_message),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onAddTv) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.add_tv))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteControlScreen(tv: Tv, uiState: RemoteUiState, actions: RemoteActions) {
    val connection = uiState.connection
    val status = (connection as? ConnectionState.Connected)?.status
    val connected = status != null
    val haptics = LocalHapticFeedback.current
    var showTvSheet by rememberSaveable { mutableStateOf(false) }
    var showShortcutSheet by rememberSaveable { mutableStateOf(false) }
    var showAppsSheet by rememberSaveable { mutableStateOf(false) }
    // The keyboard opens by itself when a TV text field gains focus, unless hidden for that field.
    val textField = status?.textField
    var hiddenTextFocusId by rememberSaveable { mutableStateOf<Int?>(null) }
    val typing = textField != null && textField.focusId != hiddenTextFocusId
    BackHandler(enabled = typing) { hiddenTextFocusId = textField?.focusId }

    val key: (Int) -> Unit = { keyCode ->
        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
        actions.onKey(keyCode)
    }

    Scaffold(
        bottomBar = {
            if (typing) {
                TvTextInputBar(
                    field = textField,
                    onTextChange = actions.onTextChange,
                    onSubmit = {
                        actions.onSubmitText()
                        hiddenTextFocusId = textField.focusId
                    },
                    onHide = { hiddenTextFocusId = textField.focusId },
                )
            }
        },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    TvTitle(
                        tv = tv,
                        statusText = connection.statusText(),
                        onClick = { showTvSheet = true },
                    )
                },
                actions = {
                    if (textField != null && !typing) {
                        IconButton(onClick = { hiddenTextFocusId = null }) {
                            Icon(painterResource(R.drawable.ic_keyboard), stringResource(R.string.type_on_tv))
                        }
                    }
                    IconButton(onClick = actions.onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                    }
                    FilledIconToggleButton(
                        checked = status?.isOn == true,
                        onCheckedChange = { on ->
                            haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                            actions.onTogglePower()
                        },
                        enabled = connected,
                    ) {
                        Icon(painterResource(R.drawable.ic_power_settings_new), stringResource(R.string.power))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            UpdateBanner(uiState.update, onUpdate = actions.onUpdate, onDismiss = actions.onDismissUpdate)
            ConnectionMessage(
                connection = connection,
                onRetry = actions.onRetry,
                onPair = { actions.onPairTv(tv) },
                onDetails = actions.onOpenDiagnostics,
            )
            val volume = uiState.receiver.takeIf { it.isConnected }?.toVolumeDisplay(uiState.settings.receiverVolumeStep, uiState.settings.receiverMaxHalfSteps) ?: status?.toVolumeDisplay()
            if (connected) {
                // The keys are in this card, so it shows even when the TV hasn't said which app is open.
                val packageName = status?.currentAppPackage
                NowPlaying(
                    packageName = packageName,
                    label = packageName?.let { open -> uiState.apps.pinned.find { it.packageName == open }?.label ?: AppCatalog.label(open) }.orEmpty(),
                    media = packageName?.let(uiState.nowPlaying::forApp),
                    controlsEnabled = connected,
                    muted = volume?.isMuted == true,
                    muteEnabled = volume != null,
                    onPlayPause = { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                    onPrevious = { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
                    onNext = { key(KeyEvent.KEYCODE_MEDIA_NEXT) },
                    onSeek = { positionMs -> packageName?.let { actions.onSeek(it, positionMs) } },
                    onMute = { key(KeyEvent.KEYCODE_VOLUME_MUTE) },
                )
            }
            // The panel takes what is left of the screen: the ring on top, the navigation keys under it.
            Surface(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VolumeKnob(
                        volume = volume,
                        padEnabled = connected,
                        haptics = uiState.settings.volumeHaptics,
                        onVolumeStep = { up -> actions.onKey(if (up) KeyEvent.KEYCODE_VOLUME_UP else KeyEvent.KEYCODE_VOLUME_DOWN) },
                        pad = { padModifier, onNudge ->
                            SwipePad(
                                enabled = connected,
                                sensitivity = uiState.settings.swipeSensitivity,
                                flingEnabled = uiState.settings.flingEnabled,
                                holdToRepeat = uiState.settings.holdToRepeat,
                                holdRepeatSpeed = uiState.settings.holdRepeatSpeed,
                                onDirection = { direction ->
                                    onNudge(direction)
                                    actions.onMove(direction)
                                },
                                onSelect = { actions.onKey(KeyEvent.KEYCODE_DPAD_CENTER) },
                                onSelectHeld = { held -> actions.onHoldKey(KeyEvent.KEYCODE_DPAD_CENTER, held) },
                                modifier = padModifier,
                            )
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    NavigationKeys(enabled = connected, onKey = key)
                }
            }
            AppsHandle(onOpen = { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); showAppsSheet = true })
        }
    }

    if (showTvSheet) {
        TvSheet(
            tvs = uiState.tvs,
            selected = tv,
            selectedStatus = connection.statusText(),
            onSelect = { actions.onSelectTv(it); showTvSheet = false },
            onRemove = actions.onRemoveTv,
            onSetUsesReceiver = actions.onSetTvUsesReceiver,
            showReceiverOption = uiState.settings.receiverHost.isNotBlank(),
            volumeHostCheck = uiState.volumeHostCheck,
            onSaveVolumeHost = actions.onSaveVolumeHost,
            onResetVolumeHostCheck = actions.onResetVolumeHostCheck,
            onAddTv = { showTvSheet = false; actions.onAddTv() },
            onDismiss = { showTvSheet = false },
        )
    }
    if (showAppsSheet) {
        AppsSheet(
            apps = uiState.apps,
            scenes = uiState.scenes,
            enabled = connected,
            showNames = uiState.settings.showAppNames,
            onLaunch = { shortcut ->
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                showAppsSheet = false
                actions.onLaunch(shortcut)
            },
            onRunScene = { scene ->
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                showAppsSheet = false
                actions.onRunScene(scene)
            },
            onEdit = { showAppsSheet = false; showShortcutSheet = true },
            onDismiss = { showAppsSheet = false },
        )
    }
    if (showShortcutSheet) {
        ShortcutSheet(
            apps = uiState.apps,
            currentAppPackage = status?.currentAppPackage,
            scenes = uiState.scenes,
            canSaveScene = connected,
            onPin = actions.onAddShortcut,
            onRename = actions.onRenameShortcut,
            onRemove = actions.onRemoveShortcut,
            onSaveScene = actions.onSaveScene,
            onRemoveScene = actions.onRemoveScene,
            onDismiss = { showShortcutSheet = false },
        )
    }
}

@Composable
private fun TvTitle(tv: Tv, statusText: String, onClick: () -> Unit) {
    val switchLabel = stringResource(R.string.switch_tv)
    Column(
        modifier = Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClickLabel = switchLabel, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tv.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_keyboard_arrow_down), contentDescription = null)
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConnectionState.statusText(): String = when (this) {
    // The open app is shown big below, see NowPlaying.
    is ConnectionState.Connected -> stringResource(R.string.status_connected)
    is ConnectionState.Unreachable -> stringResource(R.string.status_unreachable)
    is ConnectionState.PairingRequired -> stringResource(R.string.status_pairing_required)
    else -> stringResource(R.string.status_connecting)
}

@Composable
private fun ConnectionMessage(
    connection: ConnectionState,
    onRetry: () -> Unit,
    onPair: () -> Unit,
    onDetails: () -> Unit,
) {
    AnimatedVisibility(visible = connection is ConnectionState.Connecting) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    val message = when (connection) {
        is ConnectionState.Unreachable -> stringResource(R.string.unreachable_message, connection.tv.name)
        is ConnectionState.PairingRequired -> stringResource(R.string.pairing_required_message, connection.tv.name)
        else -> null
    }
    AnimatedVisibility(visible = message != null) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
        ) {
            Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 8.dp)) {
                Text(message.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                Row(Modifier.align(Alignment.End)) {
                    TextButton(onClick = onDetails) { Text(stringResource(R.string.details)) }
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
                    if (connection is ConnectionState.PairingRequired) {
                        TextButton(onClick = onPair) { Text(stringResource(R.string.pair_again)) }
                    }
                }
            }
        }
    }
}

/** Back and Home as two wide keys under the ring, where the thumb rests. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NavigationKeys(enabled: Boolean, onKey: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            Triple(KeyEvent.KEYCODE_BACK, R.drawable.ic_arrow_back, R.string.key_back),
            Triple(KeyEvent.KEYCODE_HOME, R.drawable.ic_home, R.string.key_home),
        ).forEach { (keyCode, icon, label) ->
            FilledTonalButton(
                onClick = { onKey(keyCode) },
                enabled = enabled,
                modifier = Modifier.weight(1f).height(64.dp),
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(painterResource(icon), contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text(stringResource(label))
            }
        }
    }
}

private fun TvStatus.toVolumeDisplay() = VolumeDisplay(
    level = volumeLevel?.toString(),
    fraction = volumeLevel?.let { level -> volumeMax?.let { max -> level.toFloat() / max } },
    isMuted = isMuted,
)

/** The ring runs from silence to the limit, so a full sweep never asks for more. */
private fun ReceiverStatus.toVolumeDisplay(stepHalfDb: Int, limitHalfSteps: Int): VolumeDisplay {
    val top = minOf(ceilingHalfSteps, limitHalfSteps)
    return VolumeDisplay(
        level = volumeLabel(),
        fraction = volumeHalfSteps?.let { (it.toFloat() / top).coerceAtMost(1f) },
        isMuted = isMuted,
        stepsAcrossRing = top / stepHalfDb,
    )
}

/** A quiet arrow at the bottom: swipe up or tap it for the apps and scenes. */
@Composable
private fun AppsHandle(onOpen: () -> Unit) {
    val label = stringResource(R.string.all_apps)
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val currentOnOpen by rememberUpdatedState(onOpen)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(MaterialTheme.shapes.large)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onOpen)
            .pointerInput(threshold) {
                var pulled = 0f
                detectVerticalDragGestures(
                    onDragStart = { pulled = 0f },
                    onDragEnd = { pulled = 0f },
                    onDragCancel = { pulled = 0f },
                ) { change, dragAmount ->
                    change.consume()
                    pulled += dragAmount
                    if (pulled < -threshold) {
                        pulled = 0f
                        currentOnOpen()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_keyboard_arrow_down),
            contentDescription = label,
            modifier = Modifier.size(32.dp).rotate(180f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
    }
}
