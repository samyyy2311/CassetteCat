package `in`.caffeinelabs.cassettecat.data.scrobble

import kotlinx.coroutines.SupervisorJob
import android.content.Context
import `in`.caffeinelabs.cassettecat.data.library.Song
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ScrobbleManager(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val repository = ScrobbleSettingsRepository(context)
    private val serviceSettingsRepository = ServiceSettingsRepository(context)
    private val listenBrainzClient = ListenBrainzClient()

    init {
        ScrobbleOutbox.start(context)
    }

    // Playing-now can report a problem, but only a saved listen clears one.
    private suspend fun recordNowPlayingProblem(token: String, problem: String?) {
        val current = repository.settings.first().listenBrainz
        if (problem.isNullOrEmpty() || current.userToken != token) return
        if (problem != current.problem) repository.setListenBrainzProblem(problem)
    }

    fun onTrackStarted(song: Song) {
        scope.launch {
            val serviceSettings = serviceSettingsRepository.settings.first()
            if (serviceSettings.offlineBlackoutMode) return@launch

            val settings = repository.settings.first()
            if (settings.listenBrainz.enabled && settings.listenBrainz.userToken.isNotBlank()) {
                val token = settings.listenBrainz.userToken
                recordNowPlayingProblem(token, listenBrainzClient.submitNowPlaying(token, song))
            }
            ScrobbleAccount.entries.forEach { account ->
                val config = settings.account(account)
                if (config.enabled && config.sessionKey.isNotBlank()) {
                    account.client?.updateNowPlaying(config.sessionKey, song)
                }
            }
        }
    }

    // Loves wait in the outbox, so ones made offline go out later.
    fun love(songs: List<Song>, loved: Boolean) {
        ScrobbleOutbox.add(context, OutboxItem.Kind.LOVE, songs, loved = loved)
    }

    fun syncLikes(library: List<Song>, likedIds: Set<String>) {
        ScrobbleOutbox.syncLikes(context, library, likedIds)
    }

    fun onTrackPlayed(song: Song, startedAtMs: Long) {
        ScrobbleOutbox.add(context, OutboxItem.Kind.SCROBBLE, listOf(song), listenedAtSec = startedAtMs / 1000L)
    }
}
