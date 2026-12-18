package `in`.caffeinelabs.cassettecat.data.device

import android.content.Context
import android.net.Network
import android.os.Build
import `in`.caffeinelabs.cassettecat.data.stats.Listen
import `in`.caffeinelabs.cassettecat.data.streaming.DesktopCertificate
import `in`.caffeinelabs.cassettecat.data.streaming.findUntrustedCertificateCause
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import `in`.caffeinelabs.cassettecat.data.streaming.sha256Fingerprint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Handshake
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.UUID
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.X509Certificate

@Serializable
data class DevicePlaybackStatus(
    val isPlaying: Boolean,
    val trackTitle: String,
    val trackArtist: String,
    val positionMs: Long,
    val durationMs: Long,
    val volumePercent: Int,
    val shuffleEnabled: Boolean,
    val repeatMode: Int,
    val artworkKey: String? = null,
    val handoffRequested: Boolean = false,
    val disconnectRequested: Boolean = false,
    val deviceName: String? = null,
    val syncRequested: Boolean = false,
    // Changes whenever the computer's queue does; older computers leave it at 0.
    val queueRevision: Int = 0
)

@Serializable
data class DesktopQueueTrack(
    val index: Int,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artworkKey: String? = null
)

@Serializable
private data class DesktopQueue(val tracks: List<DesktopQueueTrack>)

/** A song in the paired computer's library. [id] is stable and doesn't reveal the file's path. */
@Serializable
data class DesktopLibraryTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0
)

@Serializable
data class DesktopLibraryPage(val total: Int, val tracks: List<DesktopLibraryTrack>)

sealed interface ComputerLibraryResult {
    data class Loaded(val page: DesktopLibraryPage) : ComputerLibraryResult
    data object NeedsUpdate : ComputerLibraryResult
    data object Unreachable : ComputerLibraryResult
}

@Serializable
private data class LibraryPlayRequest(val ids: List<String>, val index: Int)

@Serializable
private data class QueueTrackRequest(val index: Int)

@Serializable
private data class PartyError(val error: String = "")

@Serializable
private data class QueueMoveRequest(val from: Int, val to: Int)

@Serializable
data class HandoffTrack(val title: String, val artist: String)

@Serializable
data class PhoneCheckIn(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val volumePercent: Int = -1,
    val artwork: String? = null,
    val look: SharedLook? = null
)

// Theme and accent as both apps name them. An accent the other app lacks, such as the phone's wallpaper one, is left out.
@Serializable
data class SharedLook(val theme: String, val accent: String? = null, val customColor: String? = null, val changedAt: Long)

@Serializable
private data class HandoffReply(val played: Boolean = true)

@Serializable
data class PhoneCheckInReply(
    val commands: List<String> = emptyList(),
    val playNext: List<HandoffTrack> = emptyList(),
    val likesRevision: Int? = null,
    val needsArtwork: Boolean = false,
    val look: SharedLook? = null
)

@Serializable
data class DesktopLikes(val library: List<String>, val liked: List<String>, val revision: Int)

@Serializable
private data class LikesChange(val like: List<String>, val unlike: List<String>)

@Serializable
data class DesktopListens(
    val listens: List<Listen>,
    // Changes each time the computer imports history, whose plays are older than any sync and so are fetched afresh.
    val imports: Long? = null
)

@Serializable
private data class PairingRequest(val name: String, val guest: Boolean = false, val commit: String? = null)

@Serializable
private data class PairingReveal(val id: String, val reveal: String)

sealed interface PairingAsk {
    /** [nonce] is the computer's part of the number to compare, which older ones don't send. */
    data class Sent(val id: String, val nonce: String? = null, val fingerprint: String? = null) : PairingAsk
    data object PartyOff : PairingAsk
    data object Busy : PairingAsk
    data object Refused : PairingAsk
    data object Unreachable : PairingAsk
}

@Serializable
data class PartySong(val title: String, val artist: String, val guest: String = "")

@Serializable
data class PartyView(
    val title: String = "",
    val artist: String = "",
    val upNext: List<PartySong> = emptyList(),
    val waiting: Int = 0,
    val limit: Int = 3
)

sealed interface PartyReply {
    data class Shown(val view: PartyView) : PartyReply
    data object Queued : PartyReply
    data object Limit : PartyReply
    data object Gone : PartyReply
    data object Ended : PartyReply
    data object Unreachable : PartyReply
}

@Serializable
private data class PartyAddRequest(val id: String)

@Serializable
private data class PairingTicket(val id: String, val nonce: String? = null)

@Serializable
data class PairingStatus(val status: String, val code: String? = null)

/** A pairing code the computer took, answering over a connection that showed [fingerprint], or one it refused. */
sealed interface CodeAnswer {
    data class Accepted(val fingerprint: String?) : CodeAnswer
    data object Refused : CodeAnswer
    /** The code wasn't sent, as the computer that answered isn't the one that showed it. */
    data object OtherComputer : CodeAnswer
}

@Serializable
data class DesktopPlaylist(val name: String, val tracks: List<HandoffTrack>)

@Serializable
private data class DesktopPlaylists(val playlists: List<DesktopPlaylist>)

@Serializable
data class PlaylistCopyResult(val matched: Int, val total: Int)

@Serializable
private data class HandoffRequest(val tracks: List<HandoffTrack>, val index: Int, val positionMs: Long, val playing: Boolean)

@Serializable
data class DeviceFileEntry(val name: String, val path: String, val isDirectory: Boolean, val sizeBytes: Long)

@Serializable
private data class PlaybackActionRequest(val action: String)

@Serializable
private data class VolumeRequest(val percent: Int)

@Serializable
private data class SeekRequest(val positionMs: Long)

@Serializable
private data class DeviceNameRequest(val name: String)

@Serializable
private data class WifiModeRequest(val mode: String)

@Serializable
private data class OtaFromUrlRequest(val url: String)

@Serializable
private data class SetTimeRequest(val epochMs: Long)

@Serializable
private data class OkResponse(val ok: Boolean)

/**
 * [onCodeRejected] hears of pairing codes the desktop app refused, so a phone left with an old one stops using it.
 * [onUnreachable] hears when the desktop app did not answer at all, so the phone can look for it again.
 */
class DeviceControlApiClient(
    private val onCodeRejected: ((String) -> Unit)? = null,
    private val onCertificateUntrusted: ((String) -> Unit)? = null,
    private val onUnreachable: (() -> Unit)? = null,
    private val trustPairingCertificate: ((DesktopCertificate) -> Unit)? = null
) {
    // The computer is always reached with its pairing code and over TLS; the hardware player has neither.
    private fun baseUrl(host: String, port: Int, token: String?) = "${if (token != null) "https" else "http"}://$host:$port"

    private fun client(network: Network?): OkHttpClient {
        val base = deviceHttpClient(network)
        if (onCodeRejected == null && onUnreachable == null) return base
        return base.newBuilder().addInterceptor { chain ->
            val response = try {
                chain.proceed(chain.request())
            } catch (e: IOException) {
                val code = chain.request().header("Authorization")?.removePrefix("Bearer ")
                if (e.findUntrustedCertificateCause() != null && code != null) onCertificateUntrusted?.invoke(code) else onUnreachable?.invoke()
                throw e
            }
            response.also {
                val code = chain.request().header("Authorization")?.removePrefix("Bearer ")
                if (it.code == 401 && code != null) onCodeRejected?.invoke(code)
            }
        }.build()
    }

    suspend fun requestPairing(host: String, port: Int, guest: Boolean = false, commit: String? = null): PairingAsk =
        withContext(Dispatchers.IO) {
            pinOnFirstContact(host) { client ->
                val body = sharedJson.encodeToString(PairingRequest.serializer(), PairingRequest(deviceName, guest, commit))
                val request = Request.Builder()
                    .url("https://$host:$port/api/pair-request")
                    .withInstallId()
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(request).execute().use {
                    when {
                        it.isSuccessful -> sharedJson.decodeFromString<PairingTicket>(it.body.string())
                            .let { ticket -> PairingAsk.Sent(ticket.id, ticket.nonce, it.handshake.fingerprint()) }
                        it.code == 403 -> PairingAsk.PartyOff
                        it.code == 409 -> PairingAsk.Busy
                        else -> PairingAsk.Refused
                    }
                }
            } ?: PairingAsk.Unreachable
        }

    /** Sends this phone's part of the number, after which the computer shows it, only to the computer that was asked. */
    suspend fun revealPairing(host: String, port: Int, id: String, reveal: String, fingerprint: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = sharedJson.encodeToString(PairingReveal.serializer(), PairingReveal(id, reveal))
                val request = Request.Builder()
                    .url("https://$host:$port/api/pair-request")
                    .withInstallId()
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                onlyTo { it == fingerprint }.newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

    suspend fun pairingStatus(host: String, port: Int, id: String): PairingStatus? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://$host:$port/api/pair-request".toHttpUrl().newBuilder().addQueryParameter("id", id).build()
                val request = Request.Builder().url(url).build()
                deviceHttpClient(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<PairingStatus>(it.body.string()) else null
                }
            }.getOrNull()
        }

    /** Null when the computer couldn't be reached or answered with neither a yes nor a no, such as a server error. */
    suspend fun acceptsPairingCode(host: String, port: Int, token: String, isRightComputer: (String) -> Boolean): CodeAnswer? =
        withContext(Dispatchers.IO) {
            val answer = runCatching { pinOnFirstContact(host, isRightComputer) { client ->
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/playback").withPairingCode(token).build()
                client.newCall(request).execute().use {
                    when {
                        it.isSuccessful -> CodeAnswer.Accepted(it.handshake.fingerprint())
                        it.code == 401 -> CodeAnswer.Refused
                        else -> null
                    }
                }
            } }
            if (answer.exceptionOrNull() is OtherComputerException) CodeAnswer.OtherComputer else answer.getOrNull()
        }

    /** Only the certificate is looked at: the pairing code isn't sent, and nothing new is trusted. */
    suspend fun hasCertificate(host: String, port: Int, fingerprint: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { onlyTo { it == fingerprint }.newCall(Request.Builder().url("https://$host:$port/").build()).execute().close() }
            .fold({ true }, { it.findUntrustedCertificateCause()?.fingerprint == fingerprint })
    }

    private class OtherComputerException : IOException()

    private fun Handshake?.fingerprint(): String? = (this?.peerCertificates?.firstOrNull() as? X509Certificate)?.sha256Fingerprint()

    // Checked once the computer has shown its certificate and before anything, such as the code, is sent to it.
    private fun onlyTo(isRightComputer: (String) -> Boolean): OkHttpClient =
        deviceHttpClient(null).newBuilder().addNetworkInterceptor { chain ->
            val fingerprint = chain.connection()?.handshake().fingerprint()
            if (fingerprint == null || !isRightComputer(fingerprint)) throw OtherComputerException()
            chain.proceed(chain.request())
        }.build()

    /**
     * Runs a pairing request, trusting the self-signed certificate the computer at [host] presents for the rest of the
     * pairing. It is saved only once pairing succeeds. Throws when [isRightComputer] turns its fingerprint down.
     */
    private fun <T> pinOnFirstContact(host: String, isRightComputer: ((String) -> Boolean)? = null, request: (OkHttpClient) -> T): T? {
        val client = if (isRightComputer != null) onlyTo(isRightComputer) else deviceHttpClient(null)
        val first = runCatching { request(client) }
        (first.exceptionOrNull() as? OtherComputerException)?.let { throw it }
        val untrusted = first.exceptionOrNull()?.findUntrustedCertificateCause() ?: return first.getOrNull()
        if (isRightComputer?.invoke(untrusted.fingerprint) == false) throw OtherComputerException()
        trustPairingCertificate?.invoke(DesktopCertificate(host, untrusted.fingerprint)) ?: return null
        return runCatching { request(client) }.onFailure { if (it is OtherComputerException) throw it }.getOrNull()
    }

    private fun <T> postJson(host: String, port: Int, path: String, body: T, serializer: kotlinx.serialization.KSerializer<T>, network: Network?, token: String? = null): Boolean {
        val request = Request.Builder()
            .url("${baseUrl(host, port, token)}$path")
            .post(sharedJson.encodeToString(serializer, body).toRequestBody("application/json".toMediaType()))
            .withPairingCode(token)
            .build()
        val response = client(network).newCall(request).execute()
        return response.use { it.isSuccessful }
    }

    suspend fun getPlaybackStatus(host: String, port: Int = 80, network: Network? = null, token: String? = null): DevicePlaybackStatus? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/playback").withPairingCode(token).build()
                val response = client(network).newCall(request).execute()
                response.use {
                    if (!it.isSuccessful) return@runCatching null
                    sharedJson.decodeFromString<DevicePlaybackStatus>(it.body.string())
                }
            }.getOrNull()
        }

    suspend fun sendPlaybackAction(host: String, port: Int = 80, action: String, network: Network? = null, token: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/playback", PlaybackActionRequest(action), PlaybackActionRequest.serializer(), network, token) }
                .getOrDefault(false)
        }

    suspend fun getQueue(host: String, port: Int, token: String): List<DesktopQueueTrack>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/queue").withPairingCode(token).build()
                client(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<DesktopQueue>(it.body.string()).tracks else null
                }
            }.getOrNull()
        }

    suspend fun getLibrary(host: String, port: Int, token: String, query: String, offset: Int, limit: Int): ComputerLibraryResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${baseUrl(host, port, token)}/api/library".toHttpUrl().newBuilder()
                    .addQueryParameter("q", query)
                    .addQueryParameter("offset", offset.toString())
                    .addQueryParameter("limit", limit.toString())
                    .build()
                val request = Request.Builder().url(url).withPairingCode(token).build()
                client(null).newCall(request).execute().use {
                    when {
                        it.isSuccessful -> ComputerLibraryResult.Loaded(sharedJson.decodeFromString<DesktopLibraryPage>(it.body.string()))
                        it.code == 404 -> ComputerLibraryResult.NeedsUpdate
                        else -> ComputerLibraryResult.Unreachable
                    }
                }
            }.getOrDefault(ComputerLibraryResult.Unreachable)
        }

    suspend fun getParty(host: String, port: Int, code: String): PartyReply =
        partyCall(Request.Builder().url("https://$host:$port/api/party").withPairingCode(code).build())

    suspend fun addToParty(host: String, port: Int, code: String, id: String): PartyReply {
        val body = sharedJson.encodeToString(PartyAddRequest.serializer(), PartyAddRequest(id))
        return partyCall(
            Request.Builder().url("https://$host:$port/api/party/add")
                .post(body.toRequestBody("application/json".toMediaType()))
                .withPairingCode(code)
                .build()
        )
    }

    // The computer answers 401 or 403 once it removed this guest or ended the party.
    private suspend fun partyCall(request: Request): PartyReply =
        withContext(Dispatchers.IO) {
            runCatching {
                client(null).newCall(request).execute().use {
                    when (it.code) {
                        200 -> PartyReply.Shown(sharedJson.decodeFromString<PartyView>(it.body.string()))
                        401, 403 -> PartyReply.Ended
                        409 -> PartyReply.Queued
                        // A phone locked out for wrong codes is also turned away with 429, but with no reason given.
                        429 -> if (runCatching { sharedJson.decodeFromString<PartyError>(it.body.string()).error }.getOrNull() == "limit") {
                            PartyReply.Limit
                        } else {
                            PartyReply.Unreachable
                        }
                        400 -> PartyReply.Gone
                        else -> PartyReply.Unreachable
                    }
                }
            }.getOrDefault(PartyReply.Unreachable)
        }

    suspend fun playLibrary(host: String, port: Int, token: String, ids: List<String>, index: Int): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/library/play", LibraryPlayRequest(ids, index), LibraryPlayRequest.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun playQueueTrack(host: String, port: Int, index: Int, token: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/queue", QueueTrackRequest(index), QueueTrackRequest.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun checkIn(host: String, port: Int, token: String, state: PhoneCheckIn): PhoneCheckInReply =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${baseUrl(host, port, token)}/api/phone-state")
                    .post(sharedJson.encodeToString(PhoneCheckIn.serializer(), state).toRequestBody("application/json".toMediaType()))
                    .withPairingCode(token)
                    .build()
                client(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<PhoneCheckInReply>(it.body.string()) else PhoneCheckInReply()
                }
            }.getOrDefault(PhoneCheckInReply())
        }

    suspend fun handOff(host: String, port: Int, token: String, tracks: List<HandoffTrack>, positionMs: Long, playing: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val handoff = HandoffRequest(tracks, index = 0, positionMs = positionMs, playing = playing)
            runCatching {
                val request = Request.Builder()
                    .url("${baseUrl(host, port, token)}/api/handoff")
                    .post(sharedJson.encodeToString(HandoffRequest.serializer(), handoff).toRequestBody("application/json".toMediaType()))
                    .withPairingCode(token)
                    .build()
                client(null).newCall(request).execute().use {
                    // Older computers reply without a body.
                    val body = it.body.string()
                    it.isSuccessful && (body.isBlank() || sharedJson.decodeFromString<HandoffReply>(body).played)
                }
            }.getOrDefault(false)
        }

    suspend fun playNextOnDesktop(host: String, port: Int, token: String, track: HandoffTrack): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/queue/next", track, HandoffTrack.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun getLikes(host: String, port: Int, token: String): DesktopLikes? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/likes").withPairingCode(token).build()
                client(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<DesktopLikes>(it.body.string()) else null
                }
            }.getOrNull()
        }

    suspend fun changeLikes(host: String, port: Int, token: String, like: Set<String>, unlike: Set<String>): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/likes", LikesChange(like.toList(), unlike.toList()), LikesChange.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun sendListens(host: String, port: Int, token: String, listens: List<Listen>): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/listens", DesktopListens(listens), DesktopListens.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun getListens(host: String, port: Int, token: String, since: Long): DesktopListens? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/listens?since=$since").withPairingCode(token).build()
                client(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<DesktopListens>(it.body.string()) else null
                }
            }.getOrNull()
        }

    suspend fun getPlaylists(host: String, port: Int, token: String): List<DesktopPlaylist>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/playlists").withPairingCode(token).build()
                client(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<DesktopPlaylists>(it.body.string()).playlists else null
                }
            }.getOrNull()
        }

    suspend fun sendPlaylist(host: String, port: Int, token: String, playlist: DesktopPlaylist): PlaylistCopyResult? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${baseUrl(host, port, token)}/api/playlists")
                    .post(sharedJson.encodeToString(DesktopPlaylist.serializer(), playlist).toRequestBody("application/json".toMediaType()))
                    .withPairingCode(token)
                    .build()
                client(null).newCall(request).execute().use {
                    if (it.isSuccessful) sharedJson.decodeFromString<PlaylistCopyResult>(it.body.string()) else null
                }
            }.getOrNull()
        }

    suspend fun uploadBackup(host: String, port: Int, token: String, backupJson: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${baseUrl(host, port, token)}/api/backup")
                    .post(backupJson.toRequestBody("application/json".toMediaType()))
                    .withPairingCode(token)
                    .build()
                client(null).newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

    suspend fun downloadBackup(host: String, port: Int, token: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("${baseUrl(host, port, token)}/api/backup").withPairingCode(token).build()
                client(null).newCall(request).execute().use { if (it.isSuccessful) it.body.string() else null }
            }.getOrNull()
        }

    suspend fun moveQueueTrack(host: String, port: Int, from: Int, to: Int, token: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/queue/move", QueueMoveRequest(from, to), QueueMoveRequest.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun removeQueueTrack(host: String, port: Int, index: Int, token: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/queue/remove", QueueTrackRequest(index), QueueTrackRequest.serializer(), null, token) }
                .getOrDefault(false)
        }

    suspend fun setVolume(host: String, port: Int = 80, percent: Int, network: Network? = null, token: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/volume", VolumeRequest(percent), VolumeRequest.serializer(), network, token) }
                .getOrDefault(false)
        }

    suspend fun seek(host: String, port: Int = 80, positionMs: Long, network: Network? = null, token: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/seek", SeekRequest(positionMs), SeekRequest.serializer(), network, token) }
                .getOrDefault(false)
        }

    suspend fun renameDevice(host: String, port: Int = 80, name: String, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/device/name", DeviceNameRequest(name), DeviceNameRequest.serializer(), network) }
                .getOrDefault(false)
        }

    suspend fun setWifiMode(host: String, port: Int = 80, mode: String, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/wifi/mode", WifiModeRequest(mode), WifiModeRequest.serializer(), network) }
                .getOrDefault(false)
        }

    private fun postEmpty(host: String, port: Int, path: String, network: Network?): Boolean {
        val request = Request.Builder().url("http://$host:$port$path").post("".toRequestBody()).build()
        val response = client(network).newCall(request).execute()
        return response.use { it.isSuccessful }
    }

    suspend fun factoryReset(host: String, port: Int = 80, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postEmpty(host, port, "/api/device/reset", network) }.getOrDefault(false)
        }

    suspend fun restartDevice(host: String, port: Int = 80, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postEmpty(host, port, "/api/device/restart", network) }.getOrDefault(false)
        }

    suspend fun rescanLibrary(host: String, port: Int = 80, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postEmpty(host, port, "/api/library/rescan", network) }.getOrDefault(false)
        }

    suspend fun syncDeviceTime(host: String, port: Int = 80, epochMs: Long, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/device/time", SetTimeRequest(epochMs), SetTimeRequest.serializer(), network) }
                .getOrDefault(false)
        }

    suspend fun listFiles(host: String, port: Int = 80, path: String, network: Network? = null): List<DeviceFileEntry>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "http://$host:$port/api/files".toHttpUrl().newBuilder().addQueryParameter("path", path).build()
                val request = Request.Builder().url(url).build()
                val response = client(network).newCall(request).execute()
                response.use {
                    if (!it.isSuccessful) return@runCatching null
                    sharedJson.decodeFromString<List<DeviceFileEntry>>(it.body.string())
                }
            }.getOrNull()
        }

    suspend fun deleteFile(host: String, port: Int = 80, path: String, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "http://$host:$port/api/files".toHttpUrl().newBuilder().addQueryParameter("path", path).build()
                val request = Request.Builder().url(url).delete().build()
                val response = client(network).newCall(request).execute()
                response.use { it.isSuccessful }
            }.getOrDefault(false)
        }

    suspend fun updateFirmwareFromUrl(host: String, port: Int = 80, url: String, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { postJson(host, port, "/api/ota/from-url", OtaFromUrlRequest(url), OtaFromUrlRequest.serializer(), network) }
                .getOrDefault(false)
        }

    suspend fun uploadFirmware(host: String, port: Int = 80, firmwareFile: File, network: Network? = null): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("file", firmwareFile.name, firmwareFile.asRequestBody("application/octet-stream".toMediaType()))
                    .build()
                val request = Request.Builder()
                    .url("http://$host:$port/api/ota")
                    .header("X-Firmware-Sha256", sha256Hex(firmwareFile))
                    .post(body)
                    .build()
                val response = deviceUploadHttpClient(network).newCall(request).execute()
                response.use {
                    if (!it.isSuccessful) return@runCatching false
                    sharedJson.decodeFromString<OkResponse>(it.body.string()).ok
                }
            }.getOrDefault(false)
        }
}

// The hardware player has no pairing code; the desktop app requires one.
// Headers must be ASCII, so the model name shown on the desktop is reduced to it.
internal val deviceName = Build.MODEL.filter { it in ' '..'~' }.ifBlank { "Android phone" }

/** Made once per install and kept out of Android's own backups, so a phone set up from another one isn't taken for it. */
internal var installId = ""
    private set

internal fun giveThisInstallItsId(context: Context) {
    val file = File(context.noBackupFilesDir, "install_id")
    // A full phone keeps a new ID for this run only, rather than not opening.
    installId = runCatching { file.readText() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        ?: UUID.randomUUID().toString().also { runCatching { file.writeText(it) } }
}

private fun Request.Builder.withInstallId(): Request.Builder = if (installId.isEmpty()) this else header("X-Install-Id", installId)

private fun Request.Builder.withPairingCode(token: String?): Request.Builder =
    if (token == null) this else header("Authorization", "Bearer $token").header("X-Device-Name", deviceName).withInstallId()

private fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
