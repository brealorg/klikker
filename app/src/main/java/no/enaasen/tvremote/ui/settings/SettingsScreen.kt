package no.enaasen.tvremote.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DecimalFormat
import kotlin.math.roundToInt
import no.enaasen.tvremote.R
import no.enaasen.tvremote.data.model.DiscoveredReceiver
import no.enaasen.tvremote.data.model.DynamicVolume
import no.enaasen.tvremote.data.model.MultEq
import no.enaasen.tvremote.data.model.ReceiverSound
import no.enaasen.tvremote.data.model.RemoteSettings
import no.enaasen.tvremote.data.model.SoundChange
import no.enaasen.tvremote.data.model.SoundPreset
import no.enaasen.tvremote.data.model.VolumeLimit
import no.enaasen.tvremote.data.model.volumeLabel
import no.enaasen.tvremote.data.update.ManualCheck
import no.enaasen.tvremote.data.update.UpdateState

@Composable
fun SettingsRoute(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val receiverStatus by viewModel.receiverStatus.collectAsStateWithLifecycle()
    val receiverCheck by viewModel.receiverCheck.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.refreshReceiverDynamicVolume()
        viewModel.refreshReceiverVolumeLimit()
        viewModel.refreshReceiverSound()
    }
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val manualCheck by viewModel.manualCheck.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { viewModel.resetManualCheck() } }
    SettingsScreen(
        settings = settings,
        receiverConnected = receiverStatus.isConnected,
        dynamicVolume = receiverStatus.dynamicVolume,
        volumeLimit = receiverStatus.volumeLimit,
        sound = receiverStatus.sound,
        preset = SoundPreset.entries.find { it.matches(receiverStatus) },
        receiverCheck = receiverCheck,
        updateState = updateState,
        manualCheck = manualCheck,
        onCheckForUpdatesNow = viewModel::checkForUpdatesNow,
        onInstallUpdate = viewModel::installUpdate,
        discoveredReceivers = { viewModel.discoveredReceivers.collectAsStateWithLifecycle().value },
        onBack = onBack,
        onOpenDiagnostics = onOpenDiagnostics,
        onHoldToRepeatChange = viewModel::setHoldToRepeat,
        onHoldRepeatSpeedChange = viewModel::setHoldRepeatSpeed,
        onSwipeSensitivityChange = viewModel::setSwipeSensitivity,
        onFlingEnabledChange = viewModel::setFlingEnabled,
        onVolumeHapticsChange = viewModel::setVolumeHaptics,
        onVolumeKeysChange = viewModel::setVolumeKeysControlTv,
        onKeepConnectedChange = viewModel::setKeepConnectedInBackground,
        onShowAppNamesChange = viewModel::setShowAppNames,
        onCheckForUpdatesChange = viewModel::setCheckForUpdates,
        onReceiverHostChange = viewModel::saveReceiverHost,
        onReceiverCheckReset = viewModel::resetReceiverCheck,
        onReceiverVolumeStepChange = viewModel::setReceiverVolumeStep,
        onReceiverMaxVolumeChange = viewModel::setReceiverMaxHalfSteps,
        onDynamicVolumeChange = viewModel::setReceiverDynamicVolume,
        onVolumeLimitChange = viewModel::setReceiverVolumeLimit,
        onSoundChange = viewModel::changeReceiverSound,
        onPreset = viewModel::applyReceiverPreset,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    settings: RemoteSettings,
    receiverConnected: Boolean,
    dynamicVolume: DynamicVolume?,
    volumeLimit: VolumeLimit?,
    sound: ReceiverSound,
    preset: SoundPreset?,
    receiverCheck: ReceiverCheck,
    updateState: UpdateState,
    manualCheck: ManualCheck,
    onCheckForUpdatesNow: () -> Unit,
    onInstallUpdate: () -> Unit,
    /** Read only while the receiver dialog is shown, so the network is searched only then. */
    discoveredReceivers: @Composable () -> List<DiscoveredReceiver>?,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onHoldToRepeatChange: (Boolean) -> Unit,
    onHoldRepeatSpeedChange: (Int) -> Unit,
    onSwipeSensitivityChange: (Int) -> Unit,
    onFlingEnabledChange: (Boolean) -> Unit,
    onVolumeHapticsChange: (Int) -> Unit,
    onVolumeKeysChange: (Boolean) -> Unit,
    onKeepConnectedChange: (Boolean) -> Unit,
    onShowAppNamesChange: (Boolean) -> Unit,
    onCheckForUpdatesChange: (Boolean) -> Unit,
    onReceiverHostChange: (String) -> Unit,
    onReceiverCheckReset: () -> Unit,
    onReceiverVolumeStepChange: (Int) -> Unit,
    onReceiverMaxVolumeChange: (Int) -> Unit,
    onDynamicVolumeChange: (DynamicVolume) -> Unit,
    onVolumeLimitChange: (VolumeLimit) -> Unit,
    onSoundChange: (SoundChange) -> Unit,
    onPreset: (SoundPreset) -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.navigate_back))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsGroup(
                title = stringResource(R.string.settings_touchpad),
                { shapes -> SensitivitySetting(settings.swipeSensitivity, shapes, onSwipeSensitivityChange) },
                { shapes ->
                    SwitchSetting(
                        title = stringResource(R.string.settings_hold_repeat),
                        description = stringResource(R.string.settings_hold_repeat_description),
                        checked = settings.holdToRepeat,
                        shapes = shapes,
                        onCheckedChange = onHoldToRepeatChange,
                    )
                },
                { shapes ->
                    HoldRepeatSpeedSetting(
                        speed = settings.holdRepeatSpeed,
                        enabled = settings.holdToRepeat,
                        shapes = shapes,
                        onChange = onHoldRepeatSpeedChange,
                    )
                },
                { shapes ->
                    SwitchSetting(
                        title = stringResource(R.string.settings_fling),
                        description = stringResource(R.string.settings_fling_description),
                        checked = settings.flingEnabled,
                        shapes = shapes,
                        onCheckedChange = onFlingEnabledChange,
                    )
                },
                { shapes ->
                    VolumeHapticsSetting(
                        level = settings.volumeHaptics,
                        shapes = shapes,
                        onChange = onVolumeHapticsChange,
                    )
                },
            )
            SettingsGroup(
                title = stringResource(R.string.settings_general),
                { shapes ->
                    SwitchSetting(
                        title = stringResource(R.string.settings_keep_connected),
                        description = stringResource(R.string.settings_keep_connected_description),
                        checked = settings.keepConnectedInBackground,
                        shapes = shapes,
                        onCheckedChange = onKeepConnectedChange,
                    )
                },
                { shapes ->
                    SwitchSetting(
                        title = stringResource(R.string.settings_volume_keys),
                        description = stringResource(R.string.settings_volume_keys_description),
                        checked = settings.volumeKeysControlTv,
                        shapes = shapes,
                        onCheckedChange = onVolumeKeysChange,
                    )
                },
                { shapes ->
                    SwitchSetting(
                        title = stringResource(R.string.settings_show_app_names),
                        description = stringResource(R.string.settings_show_app_names_description),
                        checked = settings.showAppNames,
                        shapes = shapes,
                        onCheckedChange = onShowAppNamesChange,
                    )
                },
                { shapes ->
                    SwitchSetting(
                        title = stringResource(R.string.settings_check_updates),
                        description = stringResource(R.string.settings_check_updates_description),
                        checked = settings.checkForUpdates,
                        shapes = shapes,
                        onCheckedChange = onCheckForUpdatesChange,
                    )
                },
                { shapes ->
                    UpdateNowSetting(
                        updateState = updateState,
                        manualCheck = manualCheck,
                        shapes = shapes,
                        onCheck = onCheckForUpdatesNow,
                        onInstall = onInstallUpdate,
                    )
                },
            )
            SettingsGroup(
                title = stringResource(R.string.settings_receiver),
                { shapes ->
                    ReceiverHostSetting(
                        host = settings.receiverHost,
                        connected = receiverConnected,
                        check = receiverCheck,
                        discoveredReceivers = discoveredReceivers,
                        shapes = shapes,
                        onSave = onReceiverHostChange,
                        onCheckReset = onReceiverCheckReset,
                    )
                },
                { shapes ->
                    ReceiverVolumeStepSetting(
                        step = settings.receiverVolumeStep,
                        enabled = settings.receiverHost.isNotBlank(),
                        shapes = shapes,
                        onChange = onReceiverVolumeStepChange,
                    )
                },
                { shapes ->
                    ReceiverMaxVolumeSetting(
                        halfSteps = settings.receiverMaxHalfSteps,
                        enabled = settings.receiverHost.isNotBlank(),
                        shapes = shapes,
                        onChange = onReceiverMaxVolumeChange,
                    )
                },
                { shapes -> ReceiverVolumeLimitSetting(volumeLimit, shapes, onVolumeLimitChange) },
            )
            SettingsGroup(
                title = stringResource(R.string.settings_sound),
                { shapes -> SoundPresetSetting(preset, enabled = sound.multEq != null, shapes, onPreset) },
                { shapes ->
                    ReceiverDynamicVolumeSetting(
                        selected = dynamicVolume,
                        enabled = settings.receiverHost.isNotBlank(),
                        shapes = shapes,
                        onChange = onDynamicVolumeChange,
                    )
                },
                { shapes -> CenterLevelSetting(sound.centerHalfDb, shapes) { onSoundChange(SoundChange.CenterLevel(it)) } },
                { shapes -> MultEqSetting(sound.multEq, shapes) { onSoundChange(SoundChange.Equalizer(it)) } },
                { shapes ->
                    SoundSwitchSetting(
                        title = R.string.settings_sound_dynamic_eq,
                        description = R.string.settings_sound_dynamic_eq_description,
                        checked = sound.dynamicEq,
                        shapes = shapes,
                    ) { onSoundChange(SoundChange.DynamicEq(it)) }
                },
                { shapes ->
                    ReferenceOffsetSetting(
                        selected = sound.referenceOffset,
                        // The offset only changes how Dynamic EQ works.
                        enabled = sound.referenceOffset != null && sound.dynamicEq == true,
                        shapes = shapes,
                    ) { onSoundChange(SoundChange.ReferenceOffset(it)) }
                },
                { shapes ->
                    SoundSwitchSetting(
                        title = R.string.settings_sound_cinema_eq,
                        description = R.string.settings_sound_cinema_eq_description,
                        checked = sound.cinemaEq,
                        shapes = shapes,
                    ) { onSoundChange(SoundChange.CinemaEq(it)) }
                },
            )
            SettingsGroup(
                title = stringResource(R.string.settings_troubleshooting),
                { shapes ->
                    SegmentedListItem(
                        onClick = onOpenDiagnostics,
                        shapes = shapes,
        colors = settingsItemColors(),
                        supportingContent = { Text(stringResource(R.string.diagnostics_description)) },
                    ) { Text(stringResource(R.string.diagnostics)) }
                },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SensitivitySetting(sensitivity: Int, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val range = RemoteSettings.MIN_SWIPE_SENSITIVITY.toFloat()..RemoteSettings.MAX_SWIPE_SENSITIVITY.toFloat()
    // The thumb is tracked locally while dragging; the setting is saved when released.
    val state = remember {
        SliderState(sensitivity.toFloat(), RemoteSettings.MAX_SWIPE_SENSITIVITY - RemoteSettings.MIN_SWIPE_SENSITIVITY - 1, range)
    }
    LaunchedEffect(sensitivity) { state.value = sensitivity.toFloat() }
    val level = state.value.roundToInt()
    val levelLabel = sensitivityLabel(level)

    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_sensitivity_description))
                Slider(
                    state = state,
                    onValueChange = { value ->
                        if (value.roundToInt() != level) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        state.value = value
                    },
                    onValueChangeFinished = { onChange(state.value.roundToInt()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { stateDescription = levelLabel },
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        text = sensitivityLabel(RemoteSettings.MIN_SWIPE_SENSITIVITY),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = sensitivityLabel(RemoteSettings.MAX_SWIPE_SENSITIVITY),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        trailingContent = { Text(levelLabel, style = MaterialTheme.typography.labelLarge) },
        verticalAlignment = Alignment.Top,
    ) { Text(stringResource(R.string.settings_sensitivity)) }
}

@Composable
private fun sensitivityLabel(level: Int): String = stringResource(
    when (level) {
        1 -> R.string.settings_sensitivity_1
        2 -> R.string.settings_sensitivity_2
        4 -> R.string.settings_sensitivity_4
        5 -> R.string.settings_sensitivity_5
        else -> R.string.settings_sensitivity_3
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HoldRepeatSpeedSetting(speed: Int, enabled: Boolean, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val labels = listOf(
        R.string.settings_hold_repeat_speed_calm,
        R.string.settings_hold_repeat_speed_medium,
        R.string.settings_hold_repeat_speed_fast,
    )
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = enabled,
        supportingContent = {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                RemoteSettings.HOLD_REPEAT_SPEEDS.forEachIndexed { index, value ->
                    SegmentedButton(
                        selected = speed == value,
                        onClick = { onChange(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = labels.size),
                        enabled = enabled,
                    ) {
                        Text(stringResource(labels[index]))
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_hold_repeat_speed)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeHapticsSetting(level: Int, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val labels = listOf(
        R.string.settings_volume_haptics_off,
        R.string.settings_volume_haptics_light,
        R.string.settings_volume_haptics_full,
    )
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        supportingContent = {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                RemoteSettings.VOLUME_HAPTICS.forEachIndexed { index, value ->
                    SegmentedButton(
                        selected = level == value,
                        onClick = { onChange(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = labels.size),
                    ) {
                        Text(stringResource(labels[index]))
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_volume_haptics)) }
}

@Composable
private fun ReceiverHostSetting(
    host: String,
    connected: Boolean,
    check: ReceiverCheck,
    discoveredReceivers: @Composable () -> List<DiscoveredReceiver>?,
    shapes: ListItemShapes,
    onSave: (String) -> Unit,
    onCheckReset: () -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    SegmentedListItem(
        onClick = {
            onCheckReset()
            editing = true
        },
        shapes = shapes,
        colors = settingsItemColors(),
        supportingContent = {
            Text(
                when {
                    host.isBlank() -> stringResource(R.string.settings_receiver_not_set)
                    connected -> stringResource(R.string.settings_receiver_connected, host)
                    else -> stringResource(R.string.settings_receiver_not_connected, host)
                },
            )
        },
    ) { Text(stringResource(R.string.settings_receiver_host)) }
    if (editing) {
        LaunchedEffect(check) {
            if (check == ReceiverCheck.Saved) {
                editing = false
                onCheckReset()
            }
        }
        ReceiverDialog(
            host = host,
            check = check,
            discovered = discoveredReceivers(),
            onSave = onSave,
            onCheckReset = onCheckReset,
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun ReceiverDialog(
    host: String,
    check: ReceiverCheck,
    discovered: List<DiscoveredReceiver>?,
    onSave: (String) -> Unit,
    onCheckReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf(host) }
    val checking = check == ReceiverCheck.Checking
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_receiver_host)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(R.string.settings_receiver_dialog_message))
                if (discovered.isNullOrEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.settings_receiver_searching),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Column {
                        Text(
                            stringResource(R.string.settings_receiver_found),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        discovered.forEach { receiver ->
                            ListItem(
                                onClick = {
                                    input = receiver.host
                                    onSave(receiver.host)
                                },
                                enabled = !checking,
                                supportingContent = { Text(receiver.host) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            ) { Text(receiver.name) }
                        }
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        if (check.isFailure()) onCheckReset()
                    },
                    label = { Text(stringResource(R.string.ip_address)) },
                    singleLine = true,
                    enabled = !checking,
                    isError = check.isFailure(),
                    supportingText = when (check) {
                        ReceiverCheck.Checking -> {
                            { Text(stringResource(R.string.settings_receiver_checking)) }
                        }
                        ReceiverCheck.NotFound -> {
                            { Text(stringResource(R.string.settings_receiver_not_found)) }
                        }
                        ReceiverCheck.Refused -> {
                            { Text(stringResource(R.string.settings_receiver_refused)) }
                        }
                        ReceiverCheck.Unreachable -> {
                            { Text(stringResource(R.string.settings_receiver_unreachable)) }
                        }
                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (input.isNotBlank()) onSave(input) }),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(input) }, enabled = !checking && input.isNotBlank()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            if (host.isNotBlank()) {
                TextButton(onClick = { onSave("") }, enabled = !checking) { Text(stringResource(R.string.remove)) }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun ReceiverMaxVolumeSetting(halfSteps: Int, enabled: Boolean, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val min = RemoteSettings.MIN_RECEIVER_MAX_HALF_STEPS
    val max = RemoteSettings.NO_RECEIVER_MAX_HALF_STEPS
    // One tick per dB. The thumb is tracked locally while dragging; the setting is saved when released.
    val state = remember { SliderState(halfSteps.toFloat(), (max - min) / 2 - 1, min.toFloat()..max.toFloat()) }
    LaunchedEffect(halfSteps) { state.value = halfSteps.toFloat() }
    val value = (state.value / 2).roundToInt() * 2
    val label = maxVolumeLabel(value)

    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = enabled,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_receiver_max_volume_description))
                Slider(
                    state = state,
                    enabled = enabled,
                    onValueChange = { new ->
                        if ((new / 2).roundToInt() * 2 != value) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        state.value = new
                    },
                    onValueChangeFinished = { onChange((state.value / 2).roundToInt() * 2) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { stateDescription = label },
                )
            }
        },
        trailingContent = { Text(label, style = MaterialTheme.typography.labelLarge) },
    ) { Text(stringResource(R.string.settings_receiver_max_volume)) }
}

/** As on the receiver's own display: 0 on its scale is -80 dB. */
@Composable
private fun maxVolumeLabel(halfSteps: Int): String =
    if (halfSteps >= RemoteSettings.NO_RECEIVER_MAX_HALF_STEPS) {
        stringResource(R.string.settings_receiver_max_volume_none)
    } else {
        DecimalFormat("0.# dB").format(halfSteps / 2.0 - 80)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReceiverVolumeStepSetting(step: Int, enabled: Boolean, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val labels = listOf(
        R.string.settings_receiver_volume_step_half,
        R.string.settings_receiver_volume_step_1,
        R.string.settings_receiver_volume_step_2,
    )
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = enabled,
        supportingContent = {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                RemoteSettings.RECEIVER_VOLUME_STEPS.forEachIndexed { index, value ->
                    SegmentedButton(
                        selected = step == value,
                        onClick = { onChange(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = labels.size),
                        enabled = enabled,
                    ) {
                        Text(stringResource(labels[index]))
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_receiver_volume_step)) }
}

@Composable
private fun ReceiverDynamicVolumeSetting(
    selected: DynamicVolume?,
    enabled: Boolean,
    shapes: ListItemShapes,
    onChange: (DynamicVolume) -> Unit,
) {
    val labels = listOf(
        DynamicVolume.Off to R.string.settings_receiver_night_off,
        DynamicVolume.Light to R.string.settings_receiver_night_light,
        DynamicVolume.Medium to R.string.settings_receiver_night_medium,
        DynamicVolume.Heavy to R.string.settings_receiver_night_heavy,
    )
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = enabled,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_receiver_night_description))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    labels.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = selected == mode,
                            onClick = { onChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = labels.size),
                            enabled = enabled,
                        ) {
                            Text(stringResource(label))
                        }
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_receiver_night)) }
}

@Composable
private fun ReceiverVolumeLimitSetting(
    // Null until the receiver reports one; receivers without the command never do.
    selected: VolumeLimit?,
    shapes: ListItemShapes,
    onChange: (VolumeLimit) -> Unit,
) {
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = selected != null,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_receiver_volume_limit_description))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    VolumeLimit.entries.forEachIndexed { index, limit ->
                        SegmentedButton(
                            selected = selected == limit,
                            onClick = { onChange(limit) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = VolumeLimit.entries.size),
                            enabled = selected != null,
                        ) {
                            Text(limit.halfSteps?.let(::volumeLabel) ?: stringResource(R.string.settings_receiver_volume_limit_off))
                        }
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_receiver_volume_limit)) }
}

@Composable
private fun SoundPresetSetting(
    selected: SoundPreset?,
    enabled: Boolean,
    shapes: ListItemShapes,
    onSelect: (SoundPreset) -> Unit,
) {
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = enabled,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_sound_preset_description))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    SoundPreset.entries.forEachIndexed { index, preset ->
                        SegmentedButton(
                            selected = selected == preset,
                            onClick = { onSelect(preset) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = SoundPreset.entries.size),
                            enabled = enabled,
                        ) {
                            Text(
                                stringResource(
                                    when (preset) {
                                        SoundPreset.Film -> R.string.settings_sound_preset_film
                                        SoundPreset.Music -> R.string.settings_sound_preset_music
                                        SoundPreset.Night -> R.string.settings_sound_preset_night
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_sound_preset)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CenterLevelSetting(halfDb: Int?, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val limit = ReceiverSound.MAX_CENTER_HALF_DB
    // One tick per half dB. The thumb is tracked locally while dragging and sent when released.
    val state = remember { SliderState(0f, 2 * limit - 1, -limit.toFloat()..limit.toFloat()) }
    LaunchedEffect(halfDb) { state.value = (halfDb ?: 0).toFloat() }
    val value = state.value.roundToInt()
    val label = if (halfDb == null) "" else DecimalFormat("+0.# dB;-0.# dB").format(value / 2.0)

    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = halfDb != null,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_sound_center_description))
                Slider(
                    state = state,
                    enabled = halfDb != null,
                    onValueChange = { state.value = it },
                    onValueChangeFinished = { onChange(state.value.roundToInt()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { stateDescription = label },
                )
            }
        },
        trailingContent = { Text(label, style = MaterialTheme.typography.labelLarge) },
    ) { Text(stringResource(R.string.settings_sound_center)) }
}

@Composable
private fun MultEqSetting(selected: MultEq?, shapes: ListItemShapes, onChange: (MultEq) -> Unit) {
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = selected != null,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_sound_multeq_description))
                // Five choices are too many for one segmented row on a phone.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MultEq.entries.forEach { multEq ->
                        FilterChip(
                            selected = selected == multEq,
                            enabled = selected != null,
                            onClick = { onChange(multEq) },
                            label = {
                                Text(
                                    stringResource(
                                        when (multEq) {
                                            MultEq.Audyssey -> R.string.settings_sound_multeq_audyssey
                                            MultEq.BypassFrontLeftRight -> R.string.settings_sound_multeq_bypass
                                            MultEq.Flat -> R.string.settings_sound_multeq_flat
                                            MultEq.Manual -> R.string.settings_sound_multeq_manual
                                            MultEq.Off -> R.string.settings_sound_multeq_off
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_sound_multeq)) }
}

@Composable
private fun ReferenceOffsetSetting(selected: Int?, enabled: Boolean, shapes: ListItemShapes, onChange: (Int) -> Unit) {
    val offsets = ReceiverSound.REFERENCE_OFFSETS
    SegmentedListItem(
        shapes = shapes,
        colors = settingsItemColors(),
        enabled = enabled,
        supportingContent = {
            Column {
                Text(stringResource(R.string.settings_sound_reference_description))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    offsets.forEachIndexed { index, db ->
                        SegmentedButton(
                            selected = selected == db,
                            onClick = { onChange(db) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = offsets.size),
                            enabled = enabled,
                        ) {
                            Text("$db dB")
                        }
                    }
                }
            }
        },
    ) { Text(stringResource(R.string.settings_sound_reference)) }
}

/** A receiver switch, greyed out until the receiver has reported it. */
@Composable
private fun SoundSwitchSetting(
    @StringRes title: Int,
    @StringRes description: Int,
    checked: Boolean?,
    shapes: ListItemShapes,
    onChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        checked = checked == true,
        onCheckedChange = onChange,
        enabled = checked != null,
        shapes = shapes,
        colors = settingsItemColors(),
        supportingContent = { Text(stringResource(description)) },
        trailingContent = { Switch(checked = checked == true, onCheckedChange = null, enabled = checked != null) },
    ) { Text(stringResource(title)) }
}

@Composable
private fun UpdateNowSetting(
    updateState: UpdateState,
    manualCheck: ManualCheck,
    shapes: ListItemShapes,
    onCheck: () -> Unit,
    onInstall: () -> Unit,
) {
    val available = (updateState as? UpdateState.Available)?.release ?: (updateState as? UpdateState.Failed)?.release
    val busy = manualCheck == ManualCheck.Checking || updateState is UpdateState.Downloading || updateState is UpdateState.Installing
    SegmentedListItem(
        onClick = if (available != null) onInstall else onCheck,
        enabled = !busy,
        shapes = shapes,
        colors = settingsItemColors(),
        supportingContent = {
            Text(
                when {
                    updateState is UpdateState.Downloading -> stringResource(R.string.update_downloading, updateState.release.version)
                    updateState is UpdateState.Installing -> stringResource(R.string.update_installing, updateState.release.version)
                    available != null -> stringResource(R.string.settings_update_now_available, available.version)
                    manualCheck == ManualCheck.Checking -> stringResource(R.string.settings_update_now_checking)
                    manualCheck == ManualCheck.UpToDate -> stringResource(R.string.settings_update_now_up_to_date)
                    manualCheck == ManualCheck.Failed -> stringResource(R.string.settings_update_now_failed)
                    else -> stringResource(R.string.settings_update_now_description)
                },
            )
        },
    ) { Text(stringResource(if (available != null) R.string.update_action else R.string.settings_update_now)) }
}

@Composable
private fun SwitchSetting(
    title: String,
    description: String,
    checked: Boolean,
    shapes: ListItemShapes,
    onCheckedChange: (Boolean) -> Unit,
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = shapes,
        colors = settingsItemColors(),
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    ) { Text(title) }
}

/**
 * Every card in a group looks the same whatever its state; by default a
 * switched-on row takes the selected colour, which reads as highlighted.
 */
@Composable
private fun settingsItemColors(): ListItemColors {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    return ListItemDefaults.segmentedColors(
        containerColor = container,
        selectedContainerColor = container,
        disabledContainerColor = container,
    )
}

/** A titled group of settings drawn as one segmented list: rounded at its ends, gaps between. */
@Composable
private fun SettingsGroup(title: String, vararg items: @Composable (ListItemShapes) -> Unit) {
    SectionHeader(title)
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        items.forEachIndexed { index, item -> item(ListItemDefaults.segmentedShapes(index, items.size)) }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 32.dp, top = 24.dp, end = 32.dp, bottom = 8.dp),
    )
}

private fun ReceiverCheck.isFailure() =
    this == ReceiverCheck.NotFound || this == ReceiverCheck.Refused || this == ReceiverCheck.Unreachable
