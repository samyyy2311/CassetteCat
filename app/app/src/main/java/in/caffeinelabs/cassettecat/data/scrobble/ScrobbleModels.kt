package `in`.caffeinelabs.cassettecat.data.scrobble

import kotlinx.serialization.Serializable

@Serializable
data class ListenBrainzConfig(
    val enabled: Boolean = false,
    val userToken: String = "",
    val userName: String = "",
    val problem: String = ""
)

enum class ScrobbleAccount(val id: String) {
    LIBRE_FM("librefm"),
    LAST_FM("lastfm");

    val client: AudioscrobblerClient?
        get() = when (this) {
            LIBRE_FM -> AudioscrobblerClient.libreFm
            LAST_FM -> AudioscrobblerClient.lastFm
        }
}

@Serializable
data class ScrobbleAccountConfig(
    val enabled: Boolean = false,
    val username: String = "",
    val sessionKey: String = "",
    /** Set once the service turns the session down, until signing in again. */
    val needsSignIn: Boolean = false
)

@Serializable
data class ScrobbleSettings(
    val listenBrainz: ListenBrainzConfig = ListenBrainzConfig(),
    val libreFm: ScrobbleAccountConfig = ScrobbleAccountConfig(),
    val lastFm: ScrobbleAccountConfig = ScrobbleAccountConfig()
) {
    fun account(account: ScrobbleAccount): ScrobbleAccountConfig = when (account) {
        ScrobbleAccount.LIBRE_FM -> libreFm
        ScrobbleAccount.LAST_FM -> lastFm
    }
}
