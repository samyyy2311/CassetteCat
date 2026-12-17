package `in`.caffeinelabs.cassettecat.data.streaming

import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import `in`.caffeinelabs.cassettecat.data.streaming.jellyfin.JellyfinApiClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val Context.streamingDataStore by preferencesDataStore(name = "streaming_servers", corruptionHandler = resetWhenDamaged)
private val DEVICE_ID = stringPreferencesKey("device_id")

// Non-secret server configuration. Passwords and access tokens are stored in CredentialStore.
@Serializable
data class StreamingServerConfig(
    val serverUrl: String = "",
    val username: String = "",
    val userId: String? = null,
    val connected: Boolean = false,
    val awayUrl: String = "",
    // What a Jellyfin server calls itself. Null until it has said so over HTTPS or at sign-in.
    val serverId: String? = null
)

class StreamingServerRepository(private val context: Context) {
    private fun urlKey(protocol: StreamingProtocol) = stringPreferencesKey("${protocol.name}_url")
    private fun usernameKey(protocol: StreamingProtocol) = stringPreferencesKey("${protocol.name}_username")
    private fun userIdKey(protocol: StreamingProtocol) = stringPreferencesKey("${protocol.name}_user_id")
    private fun connectedKey(protocol: StreamingProtocol) = booleanPreferencesKey("${protocol.name}_connected")
    private fun serverIdKey(protocol: StreamingProtocol) = stringPreferencesKey("${protocol.name}_server_id")
    private fun awayUrlKey(protocol: StreamingProtocol) = stringPreferencesKey("${protocol.name}_away_url")

    fun config(protocol: StreamingProtocol): Flow<StreamingServerConfig> =
        context.streamingDataStore.data.map { prefs ->
            StreamingServerConfig(
                serverUrl = prefs[urlKey(protocol)] ?: "",
                username = prefs[usernameKey(protocol)] ?: "",
                userId = prefs[userIdKey(protocol)],
                connected = prefs[connectedKey(protocol)] ?: false,
                awayUrl = prefs[awayUrlKey(protocol)] ?: "",
                serverId = prefs[serverIdKey(protocol)]
            )
        }

    suspend fun setConfig(protocol: StreamingProtocol, config: StreamingServerConfig) {
        context.streamingDataStore.edit { prefs ->
            prefs[urlKey(protocol)] = config.serverUrl
            prefs[usernameKey(protocol)] = config.username
            if (config.userId != null) prefs[userIdKey(protocol)] = config.userId else prefs.remove(userIdKey(protocol))
            prefs[connectedKey(protocol)] = config.connected
            if (config.awayUrl.isBlank()) prefs.remove(awayUrlKey(protocol)) else prefs[awayUrlKey(protocol)] = config.awayUrl
            if (config.serverId != null) prefs[serverIdKey(protocol)] = config.serverId else prefs.remove(serverIdKey(protocol))
        }
    }

    /** Only while [config] is still the server signed in to. */
    internal suspend fun learnServerId(protocol: StreamingProtocol, config: StreamingServerConfig, id: String) {
        context.streamingDataStore.edit { prefs ->
            val same = prefs[connectedKey(protocol)] == true && prefs[urlKey(protocol)] == config.serverUrl && prefs[userIdKey(protocol)] == config.userId
            if (same) prefs[serverIdKey(protocol)] = id
        }
    }

    /** Forgets the server with its sign-in, and the certificates trusted for it. */
    suspend fun disconnect(protocol: StreamingProtocol) {
        val server = config(protocol).first()
        val credentials = CredentialStore(context)
        val jellyfinToken = credentials.getJellyfinAccessToken().takeIf { protocol == StreamingProtocol.JELLYFIN }
        setConfig(protocol, StreamingServerConfig())
        credentials.clear(protocol)
        if (jellyfinToken != null) {
            // Only tried, as the server may be off or out of reach.
            server.addresses().any { runCatching { JellyfinApiClient(it, deviceId()).logout(jellyfinToken) }.isSuccess }
        }
        // The other server can be on the same computer.
        val stillUsed = StreamingProtocol.entries.flatMap { config(it).first().addresses() }.mapNotNull { it.toHttpUrlOrNull()?.host }
        CertificatePinRepository(context).forget(server.addresses().mapNotNull { it.toHttpUrlOrNull()?.host } - stillUsed.toSet())
    }

    private fun StreamingServerConfig.addresses() = listOf(serverUrl, awayUrl).filter { it.isNotBlank() }

    suspend fun deviceId(): String {
        val existing = context.streamingDataStore.data.map { it[DEVICE_ID] }.first()
        if (existing != null) return existing
        val generated = UUID.randomUUID().toString()
        context.streamingDataStore.edit { it[DEVICE_ID] = generated }
        return generated
    }
}
