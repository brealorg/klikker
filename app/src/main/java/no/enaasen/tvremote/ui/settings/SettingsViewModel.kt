package no.enaasen.tvremote.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import no.enaasen.tvremote.data.TvRepository
import no.enaasen.tvremote.data.model.DiscoveredReceiver
import no.enaasen.tvremote.data.model.DynamicVolume
import no.enaasen.tvremote.data.model.ReceiverStatus
import no.enaasen.tvremote.data.model.RemoteSettings
import no.enaasen.tvremote.data.model.SoundChange
import no.enaasen.tvremote.data.model.SoundPreset
import no.enaasen.tvremote.data.model.VolumeLimit
import no.enaasen.tvremote.data.receiver.ProbeResult
import no.enaasen.tvremote.data.update.ManualCheck
import no.enaasen.tvremote.data.update.UpdateManager
import no.enaasen.tvremote.data.update.UpdateState

/** Progress of checking a receiver address before it is saved. */
enum class ReceiverCheck { Idle, Checking, NotFound, Refused, Unreachable, Saved }

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: TvRepository,
    private val updates: UpdateManager,
) : ViewModel() {

    val settings: StateFlow<RemoteSettings> = repository.settings

    val receiverStatus: StateFlow<ReceiverStatus> = repository.receiverStatus

    /** Searches the network only while collected, i.e. while the receiver dialog is open. */
    val discoveredReceivers: StateFlow<List<DiscoveredReceiver>?> = repository.discoverReceivers()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _receiverCheck = MutableStateFlow(ReceiverCheck.Idle)
    val receiverCheck: StateFlow<ReceiverCheck> = _receiverCheck.asStateFlow()

    val updateState: StateFlow<UpdateState> = updates.state
    val manualCheck: StateFlow<ManualCheck> = updates.manualCheck

    fun checkForUpdatesNow() {
        viewModelScope.launch { updates.checkNow() }
    }

    fun installUpdate() = updates.update()

    fun resetManualCheck() = updates.resetManualCheck()

    fun setSwipeSensitivity(sensitivity: Int) = update { it.copy(swipeSensitivity = sensitivity) }

    fun setHoldToRepeat(enabled: Boolean) = update { it.copy(holdToRepeat = enabled) }

    fun setHoldRepeatSpeed(speed: Int) = update { it.copy(holdRepeatSpeed = speed) }

    fun setFlingEnabled(enabled: Boolean) = update { it.copy(flingEnabled = enabled) }

    fun setVolumeHaptics(level: Int) = update { it.copy(volumeHaptics = level) }

    fun setVolumeKeysControlTv(enabled: Boolean) = update { it.copy(volumeKeysControlTv = enabled) }

    fun setKeepConnectedInBackground(enabled: Boolean) = update { it.copy(keepConnectedInBackground = enabled) }

    fun setShowAppNames(enabled: Boolean) = update { it.copy(showAppNames = enabled) }

    fun setCheckForUpdates(enabled: Boolean) = update { it.copy(checkForUpdates = enabled) }

    /** Saves [host] if a receiver answers there; a blank host removes the receiver. */
    fun saveReceiverHost(host: String) {
        val trimmed = host.trim()
        viewModelScope.launch {
            if (trimmed.isNotEmpty()) {
                _receiverCheck.value = ReceiverCheck.Checking
                val failure = when (repository.probeReceiver(trimmed)) {
                    ProbeResult.Found -> null
                    ProbeResult.Refused -> ReceiverCheck.Refused
                    ProbeResult.Unreachable -> ReceiverCheck.Unreachable
                    ProbeResult.NoReply -> ReceiverCheck.NotFound
                }
                if (failure != null) {
                    _receiverCheck.value = failure
                    return@launch
                }
            }
            repository.updateSettings { it.copy(receiverHost = trimmed) }
            _receiverCheck.value = ReceiverCheck.Saved
        }
    }

    fun resetReceiverCheck() {
        _receiverCheck.value = ReceiverCheck.Idle
    }

    fun setReceiverVolumeStep(step: Int) = update { it.copy(receiverVolumeStep = step) }

    /** Asks the receiver for its Dynamic Volume setting, so the choice shows what it is now. */
    fun refreshReceiverDynamicVolume() = repository.refreshReceiverDynamicVolume()

    fun setReceiverDynamicVolume(mode: DynamicVolume) = repository.setReceiverDynamicVolume(mode)

    /** Asks the receiver for its volume limit, so the choice shows what it is now. */
    fun refreshReceiverVolumeLimit() = repository.refreshReceiverVolumeLimit()

    fun setReceiverVolumeLimit(limit: VolumeLimit) = repository.setReceiverVolumeLimit(limit)

    fun refreshReceiverSound() = repository.refreshReceiverSound()

    fun changeReceiverSound(change: SoundChange) = repository.changeReceiverSound(change)

    fun applyReceiverPreset(preset: SoundPreset) = repository.applyReceiverPreset(preset)

    fun setReceiverMaxHalfSteps(halfSteps: Int) = update { it.copy(receiverMaxHalfSteps = halfSteps) }

    private fun update(transform: (RemoteSettings) -> RemoteSettings) {
        viewModelScope.launch { repository.updateSettings(transform) }
    }
}
