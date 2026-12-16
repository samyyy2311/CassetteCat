package `in`.caffeinelabs.cassettecat.data.library

import `in`.caffeinelabs.cassettecat.data.streaming.sharedHttpClient
import `in`.caffeinelabs.cassettecat.data.streaming.sharedJson
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request

@Serializable
private data class WikipediaExtractResponse(val query: WikipediaQuery? = null)

@Serializable
private data class WikipediaQuery(val pages: Map<String, WikipediaPage>? = null)

@Serializable
private data class WikipediaPage(val extract: String? = null, val pageprops: Map<String, String>? = null)

@Serializable
private data class AudioDbBiographyResponse(val artists: List<AudioDbBiography>? = null)

@Serializable
private data class AudioDbBiography(val strArtist: String? = null, val strBiographyEN: String? = null)

data class ArtistBiography(val text: String, val source: String)

private val MUSIC_WORDS = Regex(
    """\b(bands?|singers?|vocalists?|musicians?|music|musical|songwriters?|rappers?|hip[- ]hop|composers?|djs?|duo|orchestra|choir|guitarists?|drummers?|bassists?|pianists?|violinists?|saxophonists?|trumpeters?|cellists?|organists?|(boy|girl|pop|rock|jazz|vocal|chamber) (group|ensemble)|record producers?|albums?)\b""",
    RegexOption.IGNORE_CASE
)

// An article under the bare name can be about anything, such as a river or a saint; a musician's says so at its start.
internal fun isAboutMusic(text: String): Boolean = MUSIC_WORDS.containsMatchIn(text.take(400))

class WikipediaInfoLoader {
    companion object {
        private val summaryCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    }

    suspend fun fetchAlbumSummary(album: String, artist: String): String? {
        val primaryArtist = artist.substringBefore(',').substringBefore('&').trim()
        if (album.isBlank() || primaryArtist.isBlank()) return null
        return fetchSummary("$album ($primaryArtist album)")
    }

    suspend fun fetchArtistBiography(
        artist: String,
        wikipediaEnabled: Boolean,
        audioDbEnabled: Boolean
    ): ArtistBiography? {
        if (wikipediaEnabled) {
            val bio = fetchSummary("$artist (band)")
                ?: fetchSummary("$artist (musician)")
                ?: fetchSummary("$artist (singer)")
                ?: fetchSummary(artist)?.takeIf(::isAboutMusic)
            bio?.let { return ArtistBiography(it, "Wikipedia · CC BY-SA") }
        }
        if (audioDbEnabled) {
            fetchAudioDbBiography(artist)?.let { return ArtistBiography(it, "TheAudioDB") }
        }
        return null
    }

    suspend fun fetchSummary(title: String): String? {
        summaryCache[title]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val encodedTitle = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
                val url = "https://en.wikipedia.org/w/api.php?action=query&format=json&prop=extracts%7Cpageprops&ppprop=disambiguation&exintro=true&explaintext=true&redirects=true&titles=$encodedTitle"
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .build()
                val body = sharedHttpClient.newCall(request).execute().use {
                    if (!it.isSuccessful) return@runCatching null
                    it.body.string()
                }
                sharedJson.decodeFromString<WikipediaExtractResponse>(body)
                    .query?.pages?.values?.firstOrNull()
                    // A list of everything with that name.
                    ?.takeUnless { it.pageprops.orEmpty().containsKey("disambiguation") }
                    ?.extract?.trim()?.ifEmpty { null }
            }.getOrNull()
        }?.also { summaryCache[title] = it }
    }

    private suspend fun fetchAudioDbBiography(artist: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://www.theaudiodb.com/api/v1/json/123/search.php?s=${URLEncoder.encode(artist, "UTF-8")}"
            val request = Request.Builder()
                .url(url)
                .build()
            val body = sharedHttpClient.newCall(request).execute().use {
                if (!it.isSuccessful) return@runCatching null
                it.body.string()
            }
            sharedJson.decodeFromString<AudioDbBiographyResponse>(body)
                .artists
                ?.firstOrNull { it.strArtist?.isSameArtistAs(artist) == true }
                ?.strBiographyEN
                ?.trim()
                ?.ifEmpty { null }
        }.getOrNull()
    }
}
