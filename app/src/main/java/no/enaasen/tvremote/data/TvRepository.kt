package no.enaasen.tvremote.data

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.datastore.core.DataStore
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.protobuf.ByteString
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import no.enaasen.tvremote.data.apps.AppCatalog
import no.enaasen.tvremote.data.diagnostics.DiagnosticCategory
import no.enaasen.tvremote.data.diagnostics.DiagnosticLog
import no.enaasen.tvremote.data.diagnostics.formatDuration
import no.enaasen.tvremote.data.discovery.TvDiscovery
import no.enaasen.tvremote.data.model.AppShortcut
import no.enaasen.tvremote.data.model.ConnectionState
import no.enaasen.tvremote.data.model.DiscoveredReceiver
import no.enaasen.tvremote.data.model.DynamicVolume
import no.enaasen.tvremote.data.model.MediaSessionInfo
import no.enaasen.tvremote.data.model.MediaState
import no.enaasen.tvremote.data.model.ReceiverStatus
import no.enaasen.tvremote.data.model.SoundChange
import no.enaasen.tvremote.data.model.SoundPreset
import no.enaasen.tvremote.data.model.VolumeLimit
import no.enaasen.tvremote.data.model.RemoteSettings
import no.enaasen.tvremote.data.model.Scene
import no.enaasen.tvremote.data.model.Tv
import no.enaasen.tvremote.data.model.TvApps
import no.enaasen.tvremote.data.nowplaying.CompanionClient
import no.enaasen.tvremote.data.protocol.PairingRequiredException
import no.enaasen.tvremote.data.protocol.PairingSession
import no.enaasen.tvremote.data.protocol.RemoteSession
import no.enaasen.tvremote.data.receiver.DenonReceiver
import no.enaasen.tvremote.data.receiver.ProbeResult
import no.enaasen.tvremote.data.samsung.SamsungProbeResult
import no.enaasen.tvremote.data.samsung.SamsungVolume
import no.enaasen.tvremote.data.security.ClientIdentity
import no.enaasen.tvremote.di.ApplicationScope
import no.enaasen.tvremote.proto.remote.RemoteDirection
import no.enaasen.tvremote.proto.remote.remoteDeviceInfo
import no.enaasen.tvremote.proto.userdata.SavedScene
import no.enaasen.tvremote.proto.userdata.SavedSettings
import no.enaasen.tvremote.proto.userdata.SavedTv
import no.enaasen.tvremote.proto.userdata.UserData
import no.enaasen.tvremote.proto.userdata.copy
import no.enaasen.tvremote.proto.userdata.savedScene
import no.enaasen.tvremote.proto.userdata.savedSettings
import no.enaasen.tvremote.proto.userdata.savedShortcut
import no.enaasen.tvremote.proto.userdata.savedTv
import no.enaasen.tvremote.proto.userdata.seenApp

/**
 * Single source of truth for saved TVs, shortcuts and the live connection.
 * The selected TV is kept connected only while the app is in the foreground (plus
 * a short grace period, so switching apps briefly doesn't drop the link), or while
 * something short-lived asks for it with [requestConnection]. With the screen off
 * nothing is held open: an idle TLS connection keeps waking the Wi-Fi radio.
 * A configured receiver is kept connected alongside it and gets volume keys.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class TvRepository @Inject constructor(
    private val dataStore: DataStore<UserData>,
    private val identity: ClientIdentity,
    private val discovery: TvDiscovery,
    private val log: DiagnosticLog,
    private val receiver: DenonReceiver,
    private val samsungVolume: SamsungVolume,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Loading)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    val isConnected: Boolean get() = _connectionState.value is ConnectionState.Connected

    val tvs: Flow<List<Tv>> = dataStore.data.map { data -> data.tvsList.map { it.toTv() } }

    /** The protocol can't list a TV's apps, so they are learned as the TV opens them. */
    val apps: Flow<TvApps> = dataStore.data.map { data ->
        val tv = data.selectedTv() ?: return@map TvApps()
        val pinned = data.pinnedShortcuts(tv)
        val suggested = tv.seenAppsList
            // Checked here too: an app recorded before it was ruled out stays in the saved list.
            .filter { seen -> AppCatalog.isSuggestible(seen.packageName) && pinned.none { it.packageName == seen.packageName } }
            .take(MAX_SUGGESTED_APPS)
            .map { AppShortcut(AppCatalog.label(it.packageName), it.packageName) }
        TvApps(pinned, suggested)
    }.distinctUntilChanged()

    val scenes: Flow<List<Scene>> = dataStore.data
        .map { data -> data.selectedTv()?.scenesList.orEmpty().map { it.toModel() } }
        .distinctUntilChanged()

    val settings: StateFlow<RemoteSettings> = dataStore.data
        .map { it.settings.toModel() }
        .stateIn(scope, SharingStarted.Eagerly, RemoteSettings())

    /** Read from storage, as [settings] starts out with defaults until the stored values are loaded. */
    suspend fun updateCheckEnabled(): Boolean = !dataStore.data.first().settings.updateCheckDisabled

    /** True when the TV should get a connection notification with quick controls (setting on and a TV saved). */
    val backgroundConnectionWanted: Flow<Boolean> = dataStore.data
        .map { it.tvsCount > 0 && !it.settings.backgroundConnectionDisabled }
        .distinctUntilChanged()

    val receiverStatus: StateFlow<ReceiverStatus> = receiver.status

    /**
     * What the TV's apps are playing, from the companion app on the TV; empty
     * without it. Polled only while someone watches, and rarely while it is missing.
     */
    val nowPlaying: StateFlow<List<MediaSessionInfo>> = _connectionState
        .map { (it as? ConnectionState.Connected)?.tv?.host }
        .distinctUntilChanged()
        .transformLatest { host ->
            if (host == null) {
                emit(emptyList())
                return@transformLatest
            }
            var pairingAttempts = 0
            var reached = false
            var failures = 0
            var certificateRetries = 0
            while (true) {
                val secret = companionSecret()
                when (val fetched = CompanionClient.fetch(host, secret)) {
                    is CompanionClient.Fetched.Sessions -> {
                        pairingAttempts = 0
                        reached = true
                        failures = 0
                        certificateRetries = 0
                        emit(coroutineScope { fetched.sessions.map { async { withArt(host, secret, it) } }.awaitAll() })
                        // Each look is a fresh TLS connection: only worth the radio time while someone watches.
                        delay(if (appVisible.value) NOW_PLAYING_POLL_MS else NOW_PLAYING_BACKGROUND_POLL_MS)
                    }
                    CompanionClient.Fetched.Unauthorized -> {
                        emit(emptyList())
                        // The companion doesn't know this phone yet: tell it through the TV's own remote protocol,
                        // which only a phone paired with the TV can use. A few tries, then rarely.
                        val session = activeSession
                        if (session == null) {
                            // Not connected yet: nothing to send the link through, and nothing used up.
                            delay(PAIRING_RETRY_MS)
                        } else if (pairingAttempts < MAX_PAIRING_ATTEMPTS) {
                            pairingAttempts++
                            log.info(DiagnosticCategory.Connection, "Pairing with the TV's companion app")
                            // No package: the TV checks a named one against its launcher apps, which this one is not.
                            session.launchAppLink(CompanionClient.pairingLink(secret), null)
                            delay(PAIRING_RETRY_MS)
                        } else {
                            // Tried a few times without it taking: wait, then try the few again.
                            delay(NOW_PLAYING_RETRY_MS)
                            pairingAttempts = 0
                        }
                    }
                    CompanionClient.Fetched.CertificateChanged -> {
                        // Probably reinstalled: look again at once, so it is paired again without a wait.
                        emit(emptyList())
                        // A reinstalled companion is settled after one look; anything that keeps failing is not that.
                        delay(if (++certificateRetries <= MAX_CERTIFICATE_RETRIES) CERTIFICATE_RETRY_MS else NOW_PLAYING_RETRY_MS)
                    }
                    CompanionClient.Fetched.Unavailable -> {
                        emit(emptyList())
                        // A companion that was there a moment ago is probably restarting: look again soon, for a minute.
                        delay(if (reached && ++failures <= QUICK_RETRIES) NOW_PLAYING_QUICK_RETRY_MS else NOW_PLAYING_RETRY_MS)
                    }
                }
            }
        }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Pictures by session and picture token. A failed fetch is kept too (as null), so a
    // picture the TV can't deliver isn't asked for on every poll.
    private val artCache = object : LinkedHashMap<String, Bitmap?>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap?>) = size > MAX_CACHED_ART
    }

    private suspend fun withArt(host: String, secret: String, session: MediaSessionInfo): MediaSessionInfo {
        val token = session.artToken ?: return session
        if (session.state == MediaState.Stopped || session.title == null) return session
        val key = "${session.packageName}|$token"
        if (!synchronized(artCache) { artCache.containsKey(key) }) {
            val art = CompanionClient.fetchArt(host, secret, session.packageName)
            synchronized(artCache) { artCache[key] = art }
        }
        return session.copy(art = synchronized(artCache) { artCache[key] })
    }

    @Volatile
    private var cachedCompanionSecret: String? = null

    private val companionSecretLock = Mutex()

    /** This phone's secret for the companion apps on the TVs, made on first use. */
    private suspend fun companionSecret(): String = cachedCompanionSecret ?: companionSecretLock.withLock {
        cachedCompanionSecret ?: dataStore.updateData { data ->
            // Made inside the update, so the one that is kept is the one that is used.
            if (data.companionSecret.isBlank()) data.copy { companionSecret = newCompanionSecret() } else data
        }.companionSecret.also { cachedCompanionSecret = it }
    }

    private fun newCompanionSecret() = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    @Volatile
    private var activeSession: RemoteSession? = null

    private fun isStarted() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** Whether the app is on screen right now. */
    private val appVisible: StateFlow<Boolean> = ProcessLifecycleOwner.get().lifecycle.currentStateFlow
        .map { it.isAtLeast(Lifecycle.State.STARTED) }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, isStarted())

    /**
     * Whether the app is on screen, or left it less than [BACKGROUND_GRACE_MS] ago. The TV
     * connection and the notification service live exactly as long as this is true.
     */
    val appActive: StateFlow<Boolean> = appVisible
        .transformLatest { visible ->
            if (!visible) delay(BACKGROUND_GRACE_MS)
            emit(visible)
        }
        .stateIn(scope, SharingStarted.Eagerly, isStarted())

    private val leaseUntil = MutableStateFlow(0L)

    /** True for a while after [requestConnection], so a quick settings tile can connect without the app open. */
    private val leased: Flow<Boolean> = leaseUntil
        .transformLatest { until ->
            val left = until - SystemClock.elapsedRealtime()
            if (left > 0) {
                emit(true)
                delay(left)
            }
            emit(false)
        }
        .distinctUntilChanged()

    /** Connects to the TV for the next [LEASE_MS] without the app open; the connection is dropped again after. */
    fun requestConnection() {
        leaseUntil.value = SystemClock.elapsedRealtime() + LEASE_MS
    }

    /** The selected TV's Samsung address for volume; blank when its box gets the volume keys. */
    @Volatile
    private var volumeHost = ""

    private val reconnectRequests = MutableStateFlow(0)

    private val deviceInfo = remoteDeviceInfo {
        model = Build.MODEL
        vendor = Build.MANUFACTURER
        unknown1 = 1
        unknown2 = "1"
        packageName = context.packageName
        appVersion = "1.0.0"
    }

    /**
     * Whether the phone is on a network that can reach a TV's private address: Wi-Fi,
     * Ethernet or a VPN. It flips back to true the moment such a network appears, so the
     * connection is retried at once instead of at the next backoff. Switching between
     * two such networks does not change it; the broken socket is retried by the loop.
     */
    private val localNetwork: StateFlow<Boolean> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val networks = mutableSetOf<Network>()
        fun publish() {
            val available = synchronized(networks) { networks.isNotEmpty() }
            trySend(available)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(networks) { networks += network }
                publish()
            }

            override fun onLost(network: Network) {
                synchronized(networks) { networks -= network }
                publish()
            }
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { connectivity.registerNetworkCallback(request, callback) }
            .onFailure { trySend(true) } // Without the callback, behave as before: always try.
        awaitClose { runCatching { connectivity.unregisterNetworkCallback(callback) } }
    }
        .distinctUntilChanged()
        .onEach { log.info(DiagnosticCategory.Connection, if (it) "Local network available" else "No Wi-Fi, Ethernet or VPN; waiting before reconnecting") }
        .stateIn(scope, SharingStarted.Eagerly, true)

    init {
        val keepConnected = combine(appActive, leased) { active, lease -> active || lease }.distinctUntilChanged()
        val selectedTv = dataStore.data
            .map { it.selectedTv() }
            .distinctUntilChanged { old, new -> old?.withoutApps() == new?.withoutApps() }

        scope.launch {
            dataStore.data.map { it.selectedTv()?.volumeHost.orEmpty() }.distinctUntilChanged().collect { host ->
                volumeHost = host
                samsungVolume.close()
            }
        }
        scope.launch {
            val receiverHost = settings.map { it.receiverHost }.distinctUntilChanged()
            // A TV that isn't wired to the receiver must not have its volume keys sent there.
            val selectedUsesReceiver = dataStore.data.map { data -> data.selectedTv()?.receiverDisabled != true }.distinctUntilChanged()
            combine(keepConnected, receiverHost, selectedUsesReceiver, localNetwork) { wanted, host, usesReceiver, lan ->
                host.takeIf { wanted && usesReceiver && lan && it.isNotBlank() }
            }.distinctUntilChanged().collectLatest { host ->
                if (host != null) receiver.maintain(host)
            }
        }
        scope.launch {
            combine(keepConnected, selectedTv, reconnectRequests, localNetwork) { wanted, tv, generation, lan ->
                Target(tv, wanted, generation, lan)
            }.distinctUntilChanged().collectLatest { target ->
                when {
                    target.tv == null -> _connectionState.value = ConnectionState.NoTv
                    !target.foreground -> _connectionState.value = ConnectionState.Connecting(target.tv.toTv())
                    // The TV has a private address; over mobile data every attempt would just time out.
                    !target.lan -> _connectionState.value = ConnectionState.Unreachable(target.tv.toTv())
                    else -> maintainConnection(target.tv)
                }
            }
        }
    }

    fun sendKey(keyCode: Int, direction: RemoteDirection = RemoteDirection.SHORT) {
        val current = settings.value
        val isVolumeStep = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (receiver.handleKey(keyCode, direction, current.receiverVolumeStep, current.receiverMaxHalfSteps)) return
        val samsungHost = volumeHost
        if (samsungHost.isNotBlank() && samsungVolume.handleKey(samsungHost, keyCode, direction)) return
        val session = activeSession ?: return
        if (isVolumeStep && direction == RemoteDirection.SHORT) {
            session.sendVolumeTap(keyCode)
        } else {
            session.sendKey(keyCode, direction)
        }
    }

    /** Moves what [packageName] plays on the TV to [positionMs], through the companion app. */
    fun seek(packageName: String, positionMs: Long) {
        val host = (_connectionState.value as? ConnectionState.Connected)?.tv?.host ?: return
        scope.launch {
            if (!CompanionClient.seek(host, companionSecret(), packageName, positionMs)) {
                log.info(DiagnosticCategory.Connection, "The TV's companion couldn't seek ${AppCatalog.label(packageName)}")
            }
        }
    }

    /** Makes the text field focused on the TV read [text]. */
    fun setText(text: String) {
        activeSession?.setText(text)
    }

    /**
     * Turns the TV off, or on. A SHIELD treats this remote as a game
     * controller, and while asleep it lets controllers wake it only with the
     * NVIDIA button ("simplified wake"), swallowing Power. So if Power doesn't
     * wake the TV, the NVIDIA button follows; other TVs wake on Power.
     */
    fun togglePower() {
        val session = activeSession ?: return
        val wasOn = session.status.value.isOn == true
        session.sendKey(KeyEvent.KEYCODE_POWER)
        if (wasOn) return
        scope.launch {
            val woke = withTimeoutOrNull(WAKE_TIMEOUT_MS) { session.status.first { it.isOn == true } } != null
            if (!woke && activeSession === session) {
                log.info(DiagnosticCategory.Connection, "Power didn't wake the TV; trying the NVIDIA button")
                session.sendKey(KeyEvent.KEYCODE_BUTTON_MODE)
            }
        }
    }

    fun launchApp(packageName: String) {
        val launch = AppCatalog.launch(packageName)
        val session = activeSession
        log.info(
            DiagnosticCategory.Connection,
            if (session != null) "Opening ${AppCatalog.label(packageName)}" else "Not connected; can't open ${AppCatalog.label(packageName)}",
            detail = "${launch.link} (${launch.packageName ?: "any app"})",
        )
        session?.launchAppLink(launch.link, launch.packageName)
    }

    fun reconnect() {
        reconnectRequests.value++
    }

    fun discoverReceivers(): Flow<List<DiscoveredReceiver>> = discovery.discoverReceivers()

    suspend fun probeReceiver(host: String): ProbeResult = receiver.probe(host)

    fun refreshReceiverDynamicVolume() = receiver.refreshDynamicVolume()

    fun setReceiverDynamicVolume(mode: DynamicVolume) = receiver.setDynamicVolume(mode)

    fun refreshReceiverVolumeLimit() = receiver.refreshVolumeLimit()

    fun setReceiverVolumeLimit(limit: VolumeLimit) = receiver.setVolumeLimit(limit)

    fun refreshReceiverSound() = receiver.refreshSound()

    fun changeReceiverSound(change: SoundChange) = receiver.changeSound(change)

    fun applyReceiverPreset(preset: SoundPreset) = receiver.applyPreset(preset)

    fun newPairingSession(host: String): PairingSession = PairingSession(identity, host)

    suspend fun selectTv(id: String) {
        dataStore.updateData { it.copy { selectedId = id } }
    }

    /** Sets whether the receiver is connected to the TV [id]; if not, volume goes to that TV itself. */
    suspend fun setTvUsesReceiver(id: String, usesReceiver: Boolean) {
        dataStore.updateData { data ->
            val index = data.tvsList.indexOfFirst { it.id == id }
            if (index < 0) return@updateData data
            data.copy { tvs[index] = data.tvsList[index].copy { receiverDisabled = !usesReceiver } }
        }
    }

    /** Sets the Samsung TV address that volume goes to for the TV [id]; blank to send volume to the TV box again. */
    suspend fun setTvVolumeHost(id: String, host: String) {
        dataStore.updateData { data ->
            val index = data.tvsList.indexOfFirst { it.id == id }
            if (index < 0) return@updateData data
            data.copy { tvs[index] = data.tvsList[index].copy { volumeHost = host.trim() } }
        }
    }

    suspend fun probeSamsungVolume(host: String): SamsungProbeResult = samsungVolume.probe(host)

    suspend fun removeTv(id: String) {
        dataStore.updateData { data ->
            val remaining = data.tvsList.filter { it.id != id }
            data.copy {
                tvs.clear()
                tvs += remaining
                if (selectedId == id) selectedId = remaining.firstOrNull()?.id.orEmpty()
            }
        }
    }

    /** Saves a freshly paired TV (replacing an earlier pairing of the same TV) and selects it. */
    suspend fun savePairedTv(name: String, host: String, port: Int, certificateSha256: ByteArray) {
        dataStore.updateData { data ->
            val existing = data.tvsList.indexOfFirst { it.host == host || it.name == name }
            // Re-pairing keeps the TV's shortcuts and learned apps.
            val tv = (if (existing >= 0) data.tvsList[existing] else savedTv { id = UUID.randomUUID().toString() }).copy {
                this.name = name
                this.host = host
                this.port = port
                this.certificateSha256 = ByteString.copyFrom(certificateSha256)
            }
            data.copy {
                if (existing >= 0) tvs[existing] = tv else tvs += tv
                selectedId = tv.id
            }
        }
        reconnect()
    }

    suspend fun updateSettings(transform: (RemoteSettings) -> RemoteSettings) {
        dataStore.updateData { data ->
            val updated = transform(data.settings.toModel())
            data.copy {
                settings = savedSettings {
                    swipeSensitivity = updated.swipeSensitivity
                    flingEnabled = updated.flingEnabled
                    holdRepeatDisabled = !updated.holdToRepeat
                    holdRepeatSpeed = updated.holdRepeatSpeed
                    volumeKeysDisabled = !updated.volumeKeysControlTv
                    backgroundConnectionDisabled = !updated.keepConnectedInBackground
                    receiverHost = updated.receiverHost.trim()
                    receiverVolumeStep = updated.receiverVolumeStep
                    appNamesHidden = !updated.showAppNames
                    volumeHaptics = updated.volumeHaptics
                    receiverMaxHalfSteps = updated.receiverMaxHalfSteps
                    updateCheckDisabled = !updated.checkForUpdates
                }
            }
        }
    }

    /** Saves how the TV is set up now, the open app and the receiver's volume, as a scene. */
    suspend fun saveCurrentScene(name: String) {
        val packageName = activeSession?.status?.value?.currentAppPackage?.takeIf { AppCatalog.isSuggestible(it) }
        val volume = receiver.status.value.takeIf { it.isConnected }?.volumeHalfSteps
        editScenes { current -> current.filterNot { it.name == name } + Scene(name, packageName, volume) }
    }

    suspend fun removeScene(name: String) = editScenes { current -> current.filterNot { it.name == name } }

    private suspend fun editScenes(transform: (List<Scene>) -> List<Scene>) {
        dataStore.updateData { data ->
            val tv = data.selectedTv() ?: return@updateData data
            val updated = tv.copy {
                val edited = transform(tv.scenesList.map { it.toModel() })
                scenes.clear()
                scenes += edited.map { scene ->
                    savedScene {
                        name = scene.name
                        scene.appPackage?.let { appPackage = it }
                        scene.volumeHalfSteps?.let { volumeHalfSteps = it }
                    }
                }
            }
            data.copy { tvs[data.tvsList.indexOf(tv)] = updated }
        }
    }

    /** Turns the TV on if it is off, opens the scene's app and sets its volume. */
    fun runScene(scene: Scene) {
        scope.launch {
            val session = activeSession ?: return@launch
            // Only a TV that says it is off: one that never says must not be switched off by a scene.
            if (session.status.value.isOn == false) {
                togglePower()
                withTimeoutOrNull(SCENE_WAKE_TIMEOUT_MS) { session.status.first { it.isOn == true } }
                delay(SCENE_AFTER_WAKE_MS)
            }
            scene.appPackage?.let(::launchApp)
            scene.volumeHalfSteps?.let { receiver.setVolumeTo(it, settings.value.receiverMaxHalfSteps) }
        }
    }

    suspend fun addShortcut(label: String, packageName: String) = editShortcuts { current ->
        current.filterNot { it.packageName == packageName } + AppShortcut(label, packageName)
    }

    suspend fun renameShortcut(packageName: String, label: String) = editShortcuts { current ->
        current.map { if (it.packageName == packageName) it.copy(label = label) else it }
    }

    suspend fun removeShortcut(packageName: String) = editShortcuts { current ->
        current.filterNot { it.packageName == packageName }
    }

    private suspend fun editShortcuts(transform: (List<AppShortcut>) -> List<AppShortcut>) {
        dataStore.updateData { data ->
            val tv = data.selectedTv() ?: return@updateData data
            val updated = tv.copy {
                val edited = transform(data.pinnedShortcuts(tv))
                shortcuts.clear()
                shortcuts += edited.map { savedShortcut { label = it.label; packageName = it.packageName } }
                shortcutsInitialized = true
            }
            data.copy { tvs[data.tvsList.indexOf(tv)] = updated }
        }
    }

    private suspend fun recordSeenApp(tvId: String, packageName: String) {
        var isNew = false
        dataStore.updateData { data ->
            val index = data.tvsList.indexOfFirst { it.id == tvId }
            if (index < 0) return@updateData data
            val tv = data.tvsList[index]
            if (!AppCatalog.isSuggestible(packageName)) {
                return@updateData data.copy { tvs[index] = tv.copy { lastAppPackage = packageName } }
            }
            isNew = tv.seenAppsList.none { it.packageName == packageName }
            val seen = seenApp {
                this.packageName = packageName
                lastSeenMillis = System.currentTimeMillis()
            }
            val others = tv.seenAppsList.filter { it.packageName != packageName }
            data.copy {
                tvs[index] = tv.copy {
                    lastAppPackage = packageName
                    seenApps.clear()
                    seenApps += (listOf(seen) + others).take(MAX_SEEN_APPS)
                }
            }
        }
        if (isNew) log.info(DiagnosticCategory.Connection, "Found ${AppCatalog.label(packageName)} ($packageName) on the TV")
    }

    /**
     * Keeps the Wi-Fi radio out of power saving while a TV is connected. Android
     * only honours a low-latency lock while the app is in the foreground with the
     * screen on, which is when delayed TV pings are most noticeable.
     */
    private val wifiLock: WifiManager.WifiLock? by lazy {
        runCatching {
            context.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "tvremote:connection")
                .apply { setReferenceCounted(false) }
        }.getOrNull()
    }

    private fun WifiManager.WifiLock?.acquireQuietly() {
        if (this != null && !isHeld) runCatching { acquire() }
    }

    private fun WifiManager.WifiLock?.releaseQuietly() {
        if (this != null && isHeld) runCatching { release() }
    }

    private fun activeTransports(): String {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return "none"
        return listOf(
            NetworkCapabilities.TRANSPORT_WIFI to "wifi",
            NetworkCapabilities.TRANSPORT_CELLULAR to "mobile",
            NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet",
            NetworkCapabilities.TRANSPORT_VPN to "vpn",
        ).filter { caps.hasTransport(it.first) }.joinToString("+") { it.second }.ifEmpty { "other" }
    }

    /** Compact phone-side context for connection warnings: screen, Doze and Wi-Fi quality. */
    private fun phoneState(): String = runCatching {
        val power = context.getSystemService(PowerManager::class.java)
        val wifi = context.getSystemService(WifiManager::class.java).connectionInfo
        buildString {
            append(if (power.isInteractive) "screen on" else "screen off")
            if (power.isDeviceIdleMode) append(", doze")
            if (power.isPowerSaveMode) append(", battery saver")
            append(", network ${activeTransports()}")
            append(", wifi ${wifi.rssi} dBm ${wifi.linkSpeed} Mbps")
            append(", lock ${if (wifiLock?.isHeld == true) "held" else "off"}")
        }
    }.getOrDefault("state unavailable")

    private suspend fun maintainConnection(saved: SavedTv) {
        val tv = saved.toTv()
        val address = "${saved.host}:${saved.port}"
        var failures = 0
        var pairingFailures = 0
        while (true) {
            _connectionState.value = ConnectionState.Connecting(tv)
            if (failures == 0) log.info(DiagnosticCategory.Connection, "Connecting to ${tv.name} ($address)")
            val startedAt = SystemClock.elapsedRealtime()
            var connectedAt = 0L
            try {
                RemoteSession.open(
                    identity = identity,
                    host = saved.host,
                    port = saved.port,
                    pinnedCertificateSha256 = saved.certificateSha256.toByteArray(),
                    deviceInfo = deviceInfo,
                    log = log,
                    phoneState = ::phoneState,
                ).use { session ->
                    activeSession = session
                    wifiLock.acquireQuietly()
                    coroutineScope {
                        launch {
                            session.status.mapNotNull { it.currentAppPackage }.distinctUntilChanged().collect {
                                recordSeenApp(saved.id, it)
                            }
                        }
                        launch {
                            combine(session.isReady, session.status) { ready, status ->
                                // Until the TV reports a switch, assume the app it last reported.
                                val known = status.copy(currentAppPackage = status.currentAppPackage ?: saved.lastAppPackage.ifEmpty { null })
                                if (ready) ConnectionState.Connected(tv, known) else ConnectionState.Connecting(tv)
                            }.collect { state ->
                                if (state is ConnectionState.Connected && connectedAt == 0L) {
                                    connectedAt = SystemClock.elapsedRealtime()
                                    log.info(
                                        DiagnosticCategory.Connection,
                                        "Connected to ${tv.name} in ${connectedAt - startedAt} ms",
                                        detail = if (failures > 0) "After $failures failed attempt(s)" else null,
                                    )
                                    failures = 0
                                    pairingFailures = 0
                                }
                                _connectionState.value = state
                            }
                        }
                        session.run()
                    }
                }
            } catch (e: PairingRequiredException) {
                pairingFailures++
                // A TLS failure before the first message can also be a flaky network or a
                // TV waking up. Only an explicit certificate alert, or a repeat, means unpaired.
                if (e.certificateRejected || pairingFailures >= PAIRING_FAILURES_BEFORE_PROMPT) {
                    log.error(DiagnosticCategory.Connection, "${tv.name} rejected this phone; pairing required", e)
                    _connectionState.value = ConnectionState.PairingRequired(tv)
                    return
                }
                log.warning(DiagnosticCategory.Connection, "Handshake with ${tv.name} failed; retrying before asking to pair", e)
                _connectionState.value = ConnectionState.Connecting(tv)
            } catch (e: IOException) {
                // Closing the socket on cancellation surfaces as an IOException; that's not a failure.
                currentCoroutineContext().ensureActive()
                if (connectedAt > 0L) {
                    val duration = formatDuration(SystemClock.elapsedRealtime() - connectedAt)
                    log.warning(DiagnosticCategory.Connection, "Connection to ${tv.name} lost after $duration", e)
                }
                failures++
                // Log the start of a failure streak, then only occasionally, so a TV that's
                // off overnight doesn't push everything else out of the log.
                if (failures <= 2 || failures % 20 == 0) {
                    log.warning(DiagnosticCategory.Connection, "Could not connect to $address (attempt $failures)", e)
                }
                // A single drop is retried quietly; only report it if the retry fails too.
                _connectionState.value = if (failures >= 2) ConnectionState.Unreachable(tv) else ConnectionState.Connecting(tv)
                // The TV may have a new DHCP address; saving it restarts the connection.
                if (failures == RELOCATE_AFTER_FAILURES && relocate(saved)) return
            } finally {
                wifiLock.releaseQuietly()
                activeSession = null
                if (connectedAt > 0L && !currentCoroutineContext().isActive) {
                    log.info(DiagnosticCategory.Connection, "Disconnected from ${tv.name}")
                }
            }
            delay(min(MAX_BACKOFF_MS, INITIAL_BACKOFF_MS shl min(failures, 4)))
        }
    }

    private suspend fun relocate(saved: SavedTv): Boolean {
        val found = discovery.find(saved.name, RELOCATE_TIMEOUT_MS) ?: return false
        if (found.host == saved.host && found.port == saved.port) return false
        log.info(DiagnosticCategory.Discovery, "${saved.name} moved to ${found.host}:${found.port}")
        dataStore.updateData { data ->
            val index = data.tvsList.indexOfFirst { it.id == saved.id }
            if (index < 0) return@updateData data
            data.copy { tvs[index] = saved.toBuilder().setHost(found.host).setPort(found.port).build() }
        }
        return true
    }

    private data class Target(val tv: SavedTv?, val foreground: Boolean, val generation: Int, val lan: Boolean)

    private companion object {
        const val BACKGROUND_GRACE_MS = 30_000L
        const val LEASE_MS = 45_000L
        const val NOW_PLAYING_BACKGROUND_POLL_MS = 15_000L
        const val INITIAL_BACKOFF_MS = 500L
        const val PAIRING_FAILURES_BEFORE_PROMPT = 2
        const val MAX_BACKOFF_MS = 8_000L
        const val RELOCATE_AFTER_FAILURES = 2
        const val RELOCATE_TIMEOUT_MS = 5_000L
        const val WAKE_TIMEOUT_MS = 1_500L
        const val NOW_PLAYING_POLL_MS = 3_000L
        const val NOW_PLAYING_RETRY_MS = 30_000L
        const val NOW_PLAYING_QUICK_RETRY_MS = 5_000L
        const val QUICK_RETRIES = 12
        const val PAIRING_RETRY_MS = 5_000L
        const val CERTIFICATE_RETRY_MS = 2_000L
        const val MAX_CERTIFICATE_RETRIES = 3
        const val MAX_PAIRING_ATTEMPTS = 3
        const val MAX_CACHED_ART = 8
        const val SCENE_WAKE_TIMEOUT_MS = 20_000L
        const val SCENE_AFTER_WAKE_MS = 3_000L
        const val MAX_SEEN_APPS = 40
        const val MAX_SUGGESTED_APPS = 10
    }
}

private fun SavedTv.toTv() = Tv(id = id, name = name, host = host, port = port, usesReceiver = !receiverDisabled, volumeHost = volumeHost)

private fun UserData.selectedTv(): SavedTv? = tvsList.find { it.id == selectedId } ?: tvsList.firstOrNull()

/** Shortcuts made before they were kept per TV apply until the TV gets its own. */
private fun UserData.pinnedShortcuts(tv: SavedTv): List<AppShortcut> = when {
    tv.shortcutsInitialized -> tv.shortcutsList
    shortcutsInitialized -> shortcutsList
    else -> emptyList()
}.map { AppShortcut(it.label, it.packageName) }

/** Changes to shortcuts and learned apps must not restart the connection. */
private fun SavedTv.withoutApps(): SavedTv = copy {
    shortcuts.clear()
    seenApps.clear()
    clearLastAppPackage()
    // Where volume goes doesn't change how the TV is reached.
    clearReceiverDisabled()
    clearVolumeHost()
}

private fun SavedScene.toModel() = Scene(
    name = name,
    appPackage = appPackage.ifEmpty { null },
    volumeHalfSteps = if (hasVolumeHalfSteps()) volumeHalfSteps else null,
)

private fun SavedSettings.toModel() = RemoteSettings(
    swipeSensitivity = swipeSensitivity
        .takeIf { it in RemoteSettings.MIN_SWIPE_SENSITIVITY..RemoteSettings.MAX_SWIPE_SENSITIVITY }
        ?: RemoteSettings.DEFAULT_SWIPE_SENSITIVITY,
    holdToRepeat = !holdRepeatDisabled,
    holdRepeatSpeed = holdRepeatSpeed.takeIf { it in RemoteSettings.HOLD_REPEAT_SPEEDS }
        ?: RemoteSettings.DEFAULT_HOLD_REPEAT_SPEED,
    flingEnabled = flingEnabled,
    volumeKeysControlTv = !volumeKeysDisabled,
    keepConnectedInBackground = !backgroundConnectionDisabled,
    receiverHost = receiverHost,
    receiverVolumeStep = receiverVolumeStep.takeIf { it in RemoteSettings.RECEIVER_VOLUME_STEPS }
        ?: RemoteSettings.DEFAULT_RECEIVER_VOLUME_STEP,
    showAppNames = !appNamesHidden,
    volumeHaptics = volumeHaptics.takeIf { it in RemoteSettings.VOLUME_HAPTICS } ?: RemoteSettings.VOLUME_HAPTICS_FULL,
    receiverMaxHalfSteps = receiverMaxHalfSteps
        .takeIf { it in RemoteSettings.MIN_RECEIVER_MAX_HALF_STEPS..RemoteSettings.NO_RECEIVER_MAX_HALF_STEPS }
        ?: RemoteSettings.DEFAULT_RECEIVER_MAX_HALF_STEPS,
    checkForUpdates = !updateCheckDisabled,
)
