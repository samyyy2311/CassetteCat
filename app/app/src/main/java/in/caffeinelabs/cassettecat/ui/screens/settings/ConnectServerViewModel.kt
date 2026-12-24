package `in`.caffeinelabs.cassettecat.ui.screens.settings

import android.widget.Toast
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinApiException
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicApiException
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.caffeinelabs.cassettecat.data.streaming.CertificatePinRepository
import `in`.caffeinelabs.cassettecat.data.streaming.DifferentServerException
import `in`.caffeinelabs.cassettecat.data.streaming.CredentialStore
import `in`.caffeinelabs.cassettecat.data.streaming.ServerAddresses
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingProtocol
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerConfig
import `in`.caffeinelabs.cassettecat.data.streaming.StreamingServerRepository
import `in`.caffeinelabs.cassettecat.data.streaming.findUntrustedCertificateCause
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinApiClient
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinAuthResult
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicApiClient
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.SubsonicSignIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.ConnectException
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.library.serverLikes
import `in`.caffeinelabs.cassettecat.data.streaming.ServerSwitch
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.allSongs
import `in`.caffeinelabs.cassettecat.data.streaming.subsonic.allSongs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Connecting : ConnectionState
    data class Connected(val displayName: String) : ConnectionState
    data class Failed(val message: String) : ConnectionState
    data class DifferentServer(val found: Int, val total: Int, val downloads: Int) : ConnectionState
    data class UntrustedCertificate(val fingerprint: String, val host: String) : ConnectionState
}

sealed interface QuickConnectState {
    data object Idle : QuickConnectState
    data class AwaitingApproval(val code: String) : QuickConnectState
}

private const val QUICK_CONNECT_POLL_INTERVAL_MS = 3000L
private const val QUICK_CONNECT_TIMEOUT_MS = 300_000L
class ConnectServerViewModel(app: Application) : AndroidViewModel(app) {
    private val serverRepository = StreamingServerRepository(app)
    private val credentialStore = CredentialStore(app)
    private val certificatePinRepository = CertificatePinRepository(app)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _quickConnectState = MutableStateFlow<QuickConnectState>(QuickConnectState.Idle)
    val quickConnectState: StateFlow<QuickConnectState> = _quickConnectState.asStateFlow()

    fun savedConfig(protocol: StreamingProtocol): Flow<StreamingServerConfig> = serverRepository.config(protocol)

    private var pendingAttempt: (suspend () -> ConnectionState)? = null
    private var attemptJob: Job? = null
    private var pendingSwitch: PendingSwitch? = null

    private class PendingSwitch(val accept: suspend () -> ConnectionState, val decline: suspend () -> Unit)

    fun acceptSwitch() {
        val switch = pendingSwitch ?: return
        pendingSwitch = null
        runAttempt { withContext(NonCancellable) { switch.accept() } }
    }

    fun declineSwitch() {
        val switch = pendingSwitch ?: return
        pendingSwitch = null
        _connectionState.value = ConnectionState.Idle
        viewModelScope.launch { runCatching { switch.decline() } }
    }

    private suspend fun finish(
        protocol: StreamingProtocol,
        config: StreamingServerConfig,
        library: suspend () -> List<Song>,
        decline: suspend () -> Unit = {},
        saveSignIn: () -> Unit
    ): ConnectionState {
        suspend fun connect(before: suspend () -> Unit = {}, after: suspend () -> Unit = {}): ConnectionState {
            // Together, or a like or a sync could mix the old account with the new one.
            serverLikes.withLock {
                withContext(NonCancellable) {
                    before()
                    saveSignIn()
                    serverRepository.setConfig(protocol, config)
                    after()
                }
            }
            return ConnectionState.Connected(config.username)
        }
        val switch = ServerSwitch.prepare(getApplication(), protocol, config, library) ?: return connect()
        if (!switch.asks) return connect(after = switch::moveLikes)
        // Encrypting is what can stop a sign-in from being saved, so it's tried before anything moves.
        pendingSwitch = PendingSwitch(accept = { connect(before = { credentialStore.encrypt("test"); switch.apply() }) }, decline = decline)
        return ConnectionState.DifferentServer(switch.found, switch.total, switch.downloads)
    }

    fun connect(protocol: StreamingProtocol, serverUrl: String, awayUrl: String, username: String, password: String) {
        startAttempt(awayUrl) {
            when (protocol) {
                StreamingProtocol.SUBSONIC -> connectSubsonic(serverUrl, awayUrl, username, password)
                StreamingProtocol.JELLYFIN -> connectJellyfin(serverUrl, awayUrl, username, password)
            }
        }
    }

    fun connectWithAppKey(serverUrl: String, awayUrl: String, appKey: String) {
        startAttempt(awayUrl) { connectSubsonicWithAppKey(serverUrl, awayUrl, appKey) }
    }

    fun trustCertificateAndRetry() {
        val untrusted = _connectionState.value as? ConnectionState.UntrustedCertificate ?: return
        val attempt = pendingAttempt ?: return
        viewModelScope.launch {
            certificatePinRepository.pin(untrusted.host, untrusted.fingerprint)
            if (pendingAttempt === attempt) runAttempt(attempt)
        }
    }

    fun cancelPendingConnection() {
        pendingAttempt = null
        _connectionState.value = ConnectionState.Idle
    }

    fun startQuickConnect(serverUrl: String, awayUrl: String) {
        _quickConnectState.value = QuickConnectState.Idle
        startAttempt(awayUrl) {
            val client = JellyfinApiClient(serverUrl, serverRepository.deviceId())
            val initiate = client.initiateQuickConnect()
            _quickConnectState.value = QuickConnectState.AwaitingApproval(initiate.Code)
            val deadline = System.currentTimeMillis() + QUICK_CONNECT_TIMEOUT_MS
            fun checkNotExpired() {
                if (System.currentTimeMillis() >= deadline) {
                    throw JellyfinApiException(getApplication<Application>().getString(AppR.string.connect_error_quick_connect_expired))
                }
            }
            while (true) {
                checkNotExpired()
                if (client.isQuickConnectAuthenticated(initiate.Secret)) break
                delay(QUICK_CONNECT_POLL_INTERVAL_MS)
            }
            checkNotExpired()
            finalizeJellyfinLogin(serverUrl, awayUrl, client.authenticateWithQuickConnect(initiate.Secret))
        }
    }

    fun cancelQuickConnect() {
        attemptJob?.cancel()
        _quickConnectState.value = QuickConnectState.Idle
        _connectionState.value = ConnectionState.Idle
    }

    private fun startAttempt(awayUrl: String, connect: suspend () -> ConnectionState) {
        val attempt: suspend () -> ConnectionState = {
            val awayAnswered = awayUrl.isBlank() || ServerAddresses.checkCertificate(awayUrl)
            connect().also {
                if (!awayAnswered && it is ConnectionState.Connected) {
                    Toast.makeText(getApplication(), AppR.string.server_away_no_answer, Toast.LENGTH_LONG).show()
                }
            }
        }
        pendingAttempt = attempt
        runAttempt(attempt)
    }

    // One at a time, so a retried Quick Connect can still be cancelled.
    private fun runAttempt(attempt: suspend () -> ConnectionState) {
        attemptJob?.cancel()
        attemptJob = viewModelScope.launch {
            _connectionState.value = ConnectionState.Connecting
            _connectionState.value = runCatching { attempt() }.getOrElse {
                if (it is CancellationException) throw it
                it.toConnectionState()
            }
            _quickConnectState.value = QuickConnectState.Idle
        }
    }
    // Only API errors carry messages meant for people.
    private fun Throwable.toConnectionState(): ConnectionState {
        val untrusted = findUntrustedCertificateCause()
        if (untrusted?.host != null) return ConnectionState.UntrustedCertificate(untrusted.fingerprint, untrusted.host)
        return ConnectionState.Failed(toFriendlyMessage())
    }

    private fun Throwable.toFriendlyMessage(): String = when (this) {
        is UnknownHostException -> getApplication<Application>().getString(AppR.string.connect_error_unknown_host)
        is ConnectException -> getApplication<Application>().getString(AppR.string.connect_error_unreachable)
        is SocketTimeoutException -> getApplication<Application>().getString(AppR.string.connect_error_timeout)
        is DifferentServerException -> getApplication<Application>().getString(AppR.string.library_server_different)
        // OpenSubsonic: key not accepted.
        is SubsonicApiException if code == 44 -> getApplication<Application>().getString(AppR.string.connect_error_app_key_invalid)
        is JellyfinApiException, is SubsonicApiException ->
            message ?: getApplication<Application>().getString(AppR.string.connect_error_generic)
        else -> getApplication<Application>().getString(AppR.string.connect_error_generic)
    }

    private suspend fun connectSubsonic(serverUrl: String, awayUrl: String, username: String, password: String): ConnectionState {
        val client = SubsonicApiClient(serverUrl, SubsonicSignIn.Password(username, password))
        val kind = client.ping()
        return finish(
            StreamingProtocol.SUBSONIC,
            StreamingServerConfig(serverUrl = serverUrl, username = username, connected = true, awayUrl = awayUrl, serverId = kind),
            library = client::allSongs
        ) { credentialStore.saveSubsonicPassword(password) }
    }

    private suspend fun connectSubsonicWithAppKey(serverUrl: String, awayUrl: String, appKey: String): ConnectionState {
        val client = SubsonicApiClient(serverUrl, SubsonicSignIn.AppKey(appKey))
        val noAppKeys = SubsonicApiException(getApplication<Application>().getString(AppR.string.connect_error_no_app_keys))
        // Servers without app keys refuse the sign-in (42) or miss the username (10).
        val extensions = try {
            client.extensionNames()
        } catch (e: SubsonicApiException) {
            throw if (e.code == 42 || e.code == 10) noAppKeys else e
        }
        if ("apiKeyAuthentication" !in extensions) throw noAppKeys
        val username = client.keyOwner()
        return finish(
            StreamingProtocol.SUBSONIC,
            StreamingServerConfig(serverUrl = serverUrl, username = username, connected = true, awayUrl = awayUrl),
            library = client::allSongs
        ) { credentialStore.saveSubsonicAppKey(appKey) }
    }

    private suspend fun connectJellyfin(serverUrl: String, awayUrl: String, username: String, password: String): ConnectionState {
        val client = JellyfinApiClient(serverUrl, serverRepository.deviceId())
        return finalizeJellyfinLogin(serverUrl, awayUrl, client.authenticate(username, password))
    }

    private suspend fun finalizeJellyfinLogin(serverUrl: String, awayUrl: String, result: JellyfinAuthResult): ConnectionState {
        val client = JellyfinApiClient(serverUrl, serverRepository.deviceId())
        return finish(
            StreamingProtocol.JELLYFIN,
            StreamingServerConfig(
                serverUrl = serverUrl,
                username = result.User.Name,
                userId = result.User.Id,
                connected = true,
                awayUrl = awayUrl,
                serverId = result.ServerId
            ),
            library = { client.allSongs(result.User.Id, result.AccessToken) },
            decline = { client.logout(result.AccessToken) }
        ) { credentialStore.saveJellyfinAccessToken(result.AccessToken) }
    }
}
