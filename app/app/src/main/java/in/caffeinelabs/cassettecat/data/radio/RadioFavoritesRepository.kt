package `in`.caffeinelabs.cassettecat.data.radio

import `in`.caffeinelabs.cassettecat.data.readable
import `in`.caffeinelabs.cassettecat.data.SavedJson
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import `in`.caffeinelabs.cassettecat.data.resetWhenDamaged
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.radioFavoritesDataStore by preferencesDataStore(name = "radio_favorites", corruptionHandler = resetWhenDamaged)
private val savedStations = SavedJson("favorite_stations_json", ListSerializer(RadioStation.serializer()), emptyList()) { old, new ->
    (old + new).distinctBy { it.uuid }
}

class RadioFavoritesRepository(private val context: Context) {
    val favoriteStations: Flow<List<RadioStation>> = context.radioFavoritesDataStore.readable().map(savedStations::read)

    suspend fun add(station: RadioStation) {
        update { list -> if (list.any { it.uuid == station.uuid }) list else list + station }
    }

    suspend fun remove(uuid: String) {
        update { list -> list.filterNot { it.uuid == uuid } }
    }

    private suspend fun update(transform: (List<RadioStation>) -> List<RadioStation>) {
        context.radioFavoritesDataStore.edit { prefs ->
            savedStations.write(prefs, transform(savedStations.read(prefs)))
        }
    }
}
