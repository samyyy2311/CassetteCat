package `in`.caffeinelabs.cassettecat.data.stats

import java.time.Year
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

private const val YEAR_KIND = "cassettecat-year"

/** A year's listening as one person saved it to compare with a friend; the same file the desktop app writes. */
data class FriendYear(
    val year: Int,
    val listenedMs: Long,
    val plays: Long,
    val longestStreak: Long,
    val topArtists: List<String>
)

fun FriendYear.toJson(): String = buildJsonObject {
    put("kind", YEAR_KIND)
    put("version", 1)
    put("year", year)
    put("listenedMs", listenedMs)
    put("plays", plays)
    put("longestStreak", longestStreak)
    put("topArtists", buildJsonArray { topArtists.take(5).forEach { add(buildJsonObject { put("name", it) }) } })
}.toString()

/** Null for anything that isn't a year saved from CassetteCat, including one with numbers that can't be real. */
fun friendYearFromJson(text: String): FriendYear? {
    val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    fun number(key: String): Long? = (root[key] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it >= 0 }
    if ((root["kind"] as? JsonPrimitive)?.takeIf { it.isString }?.content != YEAR_KIND) return null
    if (number("version") != 1L) return null
    val year = (root["year"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it in 1..9999 } ?: return null
    val artists = root["topArtists"] as? JsonArray ?: return null
    if (artists.size > 5) return null
    val names = artists.map { entry ->
        ((entry as? JsonObject)?.get("name") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    }
    return FriendYear(
        year = year.toInt(),
        listenedMs = number("listenedMs") ?: return null,
        plays = number("plays") ?: return null,
        longestStreak = number("longestStreak")?.takeIf { it <= Year.of(year.toInt()).length() } ?: return null,
        topArtists = names
    )
}
