package `in`.caffeinelabs.cassettecat.ui.screens.radio

import `in`.caffeinelabs.cassettecat.ui.screens.library.adaptiveColumns
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.R
import java.util.Locale
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.data.radio.RadioSortOrder
import `in`.caffeinelabs.cassettecat.data.radio.RadioStation
import `in`.caffeinelabs.cassettecat.data.radio.toSong
import `in`.caffeinelabs.cassettecat.data.settings.AppPreferencesRepository
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettings
import `in`.caffeinelabs.cassettecat.data.settings.ServiceSettingsRepository
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.ui.components.AlbumArt
import `in`.caffeinelabs.cassettecat.ui.components.EmptyState
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.playback.PlaybackViewModel
import `in`.caffeinelabs.cassettecat.ui.screens.library.SortDirection
import `in`.caffeinelabs.cassettecat.ui.screens.nowplaying.FullOpenBottomSheet
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.LocalAppPreferences
import `in`.caffeinelabs.cassettecat.ui.util.tapScale
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleChoice
import `in`.caffeinelabs.cassettecat.ui.util.tapScaleSelectable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SEARCH_DEBOUNCE_MS = 400L
private val QUICK_RADIO_TAGS = listOf("ALL", "pop", "rock", "electronic", "jazz", "lofi", "classical", "news", "ambient")

@Composable
fun RadioScreen(
    playbackViewModel: PlaybackViewModel,
    onNavigateToNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp,
    viewModel: RadioViewModel = viewModel()
) {
    val context = LocalContext.current
    val radioArtist = stringResource(AppR.string.source_radio)
    val preferences = LocalAppPreferences.current
    val asList = preferences.radioLayout == "LIST"
    val scope = rememberCoroutineScope()
    val appPreferences = remember { AppPreferencesRepository(context) }
    val serviceSettingsRepository = remember { ServiceSettingsRepository(context) }
    val serviceSettings by serviceSettingsRepository.settings.collectAsStateWithLifecycle(initialValue = ServiceSettings())
    val playbackState by playbackViewModel.playbackState.collectAsStateWithLifecycle()
    val currentSong = playbackState.currentSong
    val isPlaying = playbackState.isPlaying
    val favorites by viewModel.favoriteStations.collectAsStateWithLifecycle(initialValue = emptyList())
    val recentStations by viewModel.recentStations.collectAsStateWithLifecycle(initialValue = emptyList())
    val topStations by viewModel.topStations.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    val fetchFailed by viewModel.fetchFailed.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val sortDirection by viewModel.sortDirection.collectAsStateWithLifecycle()
    val countries by viewModel.countries.collectAsStateWithLifecycle()
    val selectedCountry by viewModel.selectedCountry.collectAsStateWithLifecycle()
    val states by viewModel.states.collectAsStateWithLifecycle()
    val selectedState by viewModel.selectedState.collectAsStateWithLifecycle()
    val languages by viewModel.languages.collectAsStateWithLifecycle()
    val selectedLanguage by viewModel.selectedLanguage.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val selectedTag by viewModel.selectedTag.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var showAddCustom by remember { mutableStateOf(false) }
    var showRefineSheet by remember { mutableStateOf(false) }
    var filterCategory by remember { mutableStateOf<RadioFilterCategory?>(null) }
    val anyFilterActive = selectedCountry != null || selectedState != null || selectedLanguage != null || selectedTag != null
    val isCustomized = anyFilterActive || sortOrder != RadioSortOrder.POPULARITY || sortDirection != SortDirection.DESCENDING

    fun play(station: RadioStation, queue: List<RadioStation>) {
        val isCurrent = currentSong != null && (currentSong.id == "radio:${station.uuid}" || currentSong.contentUri.toString() == station.streamUrl)
        if (isCurrent) {
            playbackViewModel.togglePlayPause()
            return
        }
        val stationIndex = queue.indexOfFirst { it.uuid == station.uuid }.coerceAtLeast(0)
        viewModel.recordPlay(station)
        playbackViewModel.play(queue.map { it.toSong(radioArtist) }, stationIndex, onFirstPlay = onNavigateToNowPlaying)
    }

    fun share(station: RadioStation) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${station.name}\n${station.streamUrl}")
        }
        context.startActivity(Intent.createChooser(intent, null))
    }

    val showingSearch = query.isNotBlank()
    val stations = if (showingSearch) searchResults else topStations

    Column(modifier = modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(AppR.string.radio_title), style = MaterialTheme.typography.headlineSmall)
                val subtitleText = when {
                    serviceSettings.offlineBlackoutMode -> stringResource(AppR.string.radio_offline_blackout)
                    isOffline -> stringResource(AppR.string.radio_offline)
                    anyFilterActive -> stringResource(AppR.string.radio_filtered_stations)
                    showingSearch -> pluralStringResource(AppR.plurals.radio_stations_found, stations.size, stations.size)
                    else -> stringResource(AppR.string.radio_subtitle)
                }
                Text(
                    subtitleText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isOffline) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PressDepthIconButton(
                    iconRes = if (asList) R.drawable.lucide_ic_layout_grid else R.drawable.lucide_ic_layout_list,
                    contentDescription = stringResource(if (asList) AppR.string.library_use_artwork_layout else AppR.string.library_use_list_layout),
                    onClick = { scope.launch { appPreferences.setRadioLayout(if (asList) "GRID" else "LIST") } }
                )
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_refresh_cw,
                    contentDescription = stringResource(AppR.string.radio_refresh_stations),
                    onClick = { viewModel.refresh() }
                )
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_sliders_horizontal,
                    contentDescription = stringResource(AppR.string.radio_refine_sort),
                    tint = if (isCustomized) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = {
                        filterCategory = null
                        showRefineSheet = true
                    }
                )
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_plus,
                    contentDescription = stringResource(AppR.string.radio_add_custom_station),
                    onClick = { showAddCustom = true }
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = {
                Text(
                    stringResource(AppR.string.radio_search_stations),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_search),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    PressDepthIconButton(
                        iconRes = R.drawable.lucide_ic_x,
                        contentDescription = stringResource(AppR.string.action_clear),
                        onClick = { query = "" }
                    )
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
        )
        LaunchedEffect(query) {
            if (query.isNotBlank()) delay(SEARCH_DEBOUNCE_MS)
            viewModel.search(query)
        }

        if (!isOffline) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(QUICK_RADIO_TAGS) { tag ->
                    val isSelected = if (tag == "ALL") selectedTag == null else selectedTag.equals(tag, ignoreCase = true)
                    val label = if (tag == "ALL") stringResource(AppR.string.radio_all).uppercase(Locale.ROOT) else tag.uppercase(Locale.ROOT)
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.tapScaleChoice(isSelected, Role.RadioButton) {
                            viewModel.setTag(if (tag == "ALL" || isSelected) null else tag)
                        }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = IbmPlexMonoFontFamily,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        val showCustomTagChip = selectedTag != null && !QUICK_RADIO_TAGS.any { it.equals(selectedTag, ignoreCase = true) }
        val hasActiveFilterChips = selectedCountry != null || selectedState != null || selectedLanguage != null || showCustomTagChip
        if (hasActiveFilterChips) {
            Spacer(Modifier.height(8.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedCountry != null) {
                    item(key = "country") {
                        ActiveFilterChip(
                            label = stringResource(AppR.string.radio_filter_country, selectedCountry.orEmpty()),
                            onRemove = { viewModel.setCountry(null) },
                            onClick = {
                                filterCategory = RadioFilterCategory.COUNTRY
                                showRefineSheet = true
                            }
                        )
                    }
                }
                if (selectedState != null) {
                    item(key = "state") {
                        ActiveFilterChip(
                            label = stringResource(AppR.string.radio_filter_state, selectedState.orEmpty()),
                            onRemove = { viewModel.setState(null) },
                            onClick = {
                                filterCategory = RadioFilterCategory.STATE
                                showRefineSheet = true
                            }
                        )
                    }
                }
                if (selectedLanguage != null) {
                    item(key = "language") {
                        ActiveFilterChip(
                            label = stringResource(AppR.string.radio_filter_language, selectedLanguage.orEmpty()),
                            onRemove = { viewModel.setLanguage(null) },
                            onClick = {
                                filterCategory = RadioFilterCategory.LANGUAGE
                                showRefineSheet = true
                            }
                        )
                    }
                }
                if (showCustomTagChip) {
                    item(key = "tag") {
                        ActiveFilterChip(
                            label = stringResource(AppR.string.radio_filter_tag, selectedTag.orEmpty()),
                            onRemove = { viewModel.setTag(null) },
                            onClick = {
                                filterCategory = RadioFilterCategory.TAG
                                showRefineSheet = true
                            }
                        )
                    }
                }
                item(key = "clear_all") {
                    Text(
                        stringResource(AppR.string.radio_clear_all),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { viewModel.resetFiltersAndSort() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (isOffline) {
            EmptyState(
                iconRes = R.drawable.lucide_ic_radio,
                title = stringResource(if (serviceSettings.offlineBlackoutMode) AppR.string.radio_offline_blackout else AppR.string.radio_you_are_offline),
                message = stringResource(if (serviceSettings.offlineBlackoutMode) AppR.string.radio_offline_blackout_message else AppR.string.radio_offline_message),
                modifier = Modifier.weight(1f)
            )
        } else if (stations.isEmpty() && (showingSearch || favorites.isEmpty() && recentStations.isEmpty())) {
            EmptyState(
                iconRes = R.drawable.lucide_ic_radio,
                title = when {
                    fetchFailed -> stringResource(AppR.string.radio_unreachable)
                    showingSearch -> stringResource(if (isSearching) AppR.string.radio_searching else AppR.string.radio_no_stations)
                    else -> stringResource(AppR.string.radio_loading)
                },
                message = when {
                    fetchFailed -> stringResource(AppR.string.radio_retry_message)
                    showingSearch -> stringResource(AppR.string.radio_search_empty_message)
                    else -> stringResource(AppR.string.radio_loading_message)
                },
                actionLabel = if (fetchFailed) stringResource(AppR.string.action_retry) else null,
                onAction = if (fetchFailed) { { viewModel.retry() } } else null,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (asList) 1 else adaptiveColumns(preferences.gridColumnCount)),
                modifier = Modifier.fillMaxSize().weight(1f),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = listBottomPadding + 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(if (asList) 12.dp else 20.dp)
            ) {
                if (!showingSearch && favorites.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SectionLabel(stringResource(AppR.string.radio_favorites), favorites.size)
                    }
                    items(favorites, key = { "fav-${it.uuid}" }) { station ->
                        val isCurrent = currentSong != null && (currentSong.id == "radio:${station.uuid}" || currentSong.contentUri.toString() == station.streamUrl)
                        RadioStationCard(
                            station = station,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                        asList = asList,
                            onClick = { play(station, favorites) },
                            onLongClick = { share(station) }
                        )
                    }
                }
                if (!showingSearch && recentStations.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SectionLabel(stringResource(AppR.string.radio_recently_played), recentStations.size)
                    }
                    items(recentStations, key = { "recent-${it.uuid}" }) { station ->
                        val isCurrent = currentSong != null && (currentSong.id == "radio:${station.uuid}" || currentSong.contentUri.toString() == station.streamUrl)
                        RadioStationCard(
                            station = station,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                        asList = asList,
                            onClick = { play(station, recentStations) },
                            onLongClick = { share(station) }
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SectionLabel(stringResource(if (showingSearch) AppR.string.radio_search_results else AppR.string.radio_top_stations), stations.size)
                }
                items(stations, key = { if (showingSearch) "search-${it.uuid}" else "top-${it.uuid}" }) { station ->
                    val isCurrent = currentSong != null && (currentSong.id == "radio:${station.uuid}" || currentSong.contentUri.toString() == station.streamUrl)
                    RadioStationCard(
                        station = station,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        asList = asList,
                        onClick = { play(station, stations) },
                        onLongClick = { share(station) }
                    )
                }
            }
        }
    }

    if (showAddCustom) {
        AddCustomStationDialog(
            onAdd = { name, url ->
                viewModel.addCustomStation(name, url)
                showAddCustom = false
            },
            onDismiss = { showAddCustom = false }
        )
    }

    if (showRefineSheet) {
        when (filterCategory) {
            null -> RadioRefineAndSortSheet(
                country = selectedCountry,
                state = selectedState,
                language = selectedLanguage,
                tag = selectedTag,
                sortOrder = sortOrder,
                sortDirection = sortDirection,
                onSelectCategory = { filterCategory = it },
                onSelectSort = { viewModel.setSortOrder(it) },
                onResetAll = { viewModel.resetFiltersAndSort() },
                onDismiss = { showRefineSheet = false }
            )
            RadioFilterCategory.COUNTRY -> NameFilterSheet(
                title = stringResource(AppR.string.radio_filter_by_country),
                options = countries,
                selected = selectedCountry,
                onSelect = { viewModel.setCountry(it) },
                onDismiss = { filterCategory = null }
            )
            RadioFilterCategory.STATE -> NameFilterSheet(
                title = stringResource(AppR.string.radio_filter_by_state),
                options = states,
                selected = selectedState,
                onSelect = { viewModel.setState(it) },
                onDismiss = { filterCategory = null }
            )
            RadioFilterCategory.LANGUAGE -> NameFilterSheet(
                title = stringResource(AppR.string.radio_filter_by_language),
                options = languages,
                selected = selectedLanguage,
                onSelect = { viewModel.setLanguage(it) },
                onDismiss = { filterCategory = null }
            )
            RadioFilterCategory.TAG -> NameFilterSheet(
                title = stringResource(AppR.string.radio_filter_by_tag),
                options = tags,
                selected = selectedTag,
                onSelect = { viewModel.setTag(it) },
                onDismiss = { filterCategory = null }
            )
        }
    }
}

@Composable
private fun RadioStationCard(
    station: RadioStation,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    asList: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val fallbackArtist = stringResource(AppR.string.source_radio)
    val song = remember(station.uuid) { station.toSong(fallbackArtist) }
    val corner = RoundedCornerShape(if (asList) 10.dp else 16.dp)
    val art: @Composable (Modifier) -> Unit = { artModifier ->
        Box(
            modifier = artModifier
                .aspectRatio(1f)
                .clip(corner)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .then(if (isCurrent) Modifier.border(2.dp, MaterialTheme.colorScheme.tertiary, corner) else Modifier)
        ) {
            AlbumArt(song = song, modifier = Modifier.fillMaxSize())
            if (isCurrent && !asList) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.tertiary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(if (isPlaying) R.drawable.lucide_ic_pause else R.drawable.lucide_ic_play),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
    val details: @Composable (Modifier) -> Unit = { detailsModifier ->
        Column(detailsModifier) {
            Text(
                station.name,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (asList) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Text(
                    text = if (song.artist.isNotBlank()) song.artist else station.country.ifEmpty { stringResource(AppR.string.radio_title) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (station.bitrate > 0) {
                    Spacer(Modifier.width(6.dp))
                    val isHd = station.bitrate >= 192
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (isHd) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = "${station.bitrate}k",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isHd) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
    val tappable = Modifier.fillMaxWidth().tapScaleSelectable(onClick = onClick, onLongClick = onLongClick)
    if (asList) {
        Row(tappable, verticalAlignment = Alignment.CenterVertically) {
            art(Modifier.size(56.dp))
            Spacer(Modifier.width(14.dp))
            details(Modifier.weight(1f))
            if (isCurrent) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    painter = painterResource(if (isPlaying) R.drawable.lucide_ic_pause else R.drawable.lucide_ic_play),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    } else {
        Column(tappable) {
            art(Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            details(Modifier)
        }
    }
}

@Composable
private fun radioSortOrderLabel(order: RadioSortOrder): String = stringResource(
    when (order) {
        RadioSortOrder.POPULARITY -> AppR.string.radio_sort_popularity
        RadioSortOrder.TRENDING -> AppR.string.radio_sort_trending
        RadioSortOrder.NAME -> AppR.string.radio_sort_name
        RadioSortOrder.COUNTRY -> AppR.string.radio_sort_country
        RadioSortOrder.BITRATE -> AppR.string.radio_sort_bitrate
    }
)

private enum class RadioFilterCategory { COUNTRY, STATE, LANGUAGE, TAG }

@Composable
private fun ActiveFilterChip(
    label: String,
    onRemove: () -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f), RoundedCornerShape(100.dp))
            .tapScale(onClick)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface
        )
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_x),
                contentDescription = stringResource(AppR.string.radio_remove_filter),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}



@Composable
private fun RadioRefineAndSortSheet(
    country: String?,
    state: String?,
    language: String?,
    tag: String?,
    sortOrder: RadioSortOrder,
    sortDirection: SortDirection,
    onSelectCategory: (RadioFilterCategory) -> Unit,
    onSelectSort: (RadioSortOrder) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val isCustomized = country != null || state != null || language != null || tag != null || sortOrder != RadioSortOrder.POPULARITY || sortDirection != SortDirection.DESCENDING

    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(AppR.string.radio_refine_sort),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                if (isCustomized) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .tapScale(onResetAll)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.lucide_ic_rotate_ccw),
                            contentDescription = stringResource(AppR.string.action_reset),
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            stringResource(AppR.string.action_reset),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                stringResource(AppR.string.radio_filter_by),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RadioFilterCategoryCard(
                    iconRes = R.drawable.lucide_ic_globe,
                    label = stringResource(AppR.string.radio_country),
                    selectedValue = country,
                    onClick = { onSelectCategory(RadioFilterCategory.COUNTRY) }
                )
                RadioFilterCategoryCard(
                    iconRes = R.drawable.lucide_ic_map_pin,
                    label = stringResource(AppR.string.radio_state),
                    selectedValue = state,
                    onClick = { onSelectCategory(RadioFilterCategory.STATE) }
                )
                RadioFilterCategoryCard(
                    iconRes = R.drawable.lucide_ic_languages,
                    label = stringResource(AppR.string.radio_language),
                    selectedValue = language,
                    onClick = { onSelectCategory(RadioFilterCategory.LANGUAGE) }
                )
                RadioFilterCategoryCard(
                    iconRes = R.drawable.lucide_ic_tag,
                    label = stringResource(AppR.string.radio_genre_tag),
                    selectedValue = tag,
                    onClick = { onSelectCategory(RadioFilterCategory.TAG) }
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                stringResource(AppR.string.radio_sort_stations_by),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RadioSortOrder.entries.forEach { option ->
                    val isSelected = option == sortOrder
                    val bg = if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow
                    val border = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    val tint = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(bg)
                            .border(1.dp, border, RoundedCornerShape(100.dp))
                            .tapScaleChoice(isSelected, Role.RadioButton) { onSelectSort(option) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            radioSortOrderLabel(option),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isSelected) {
                            Icon(
                                painter = painterResource(
                                    if (sortDirection == SortDirection.ASCENDING) R.drawable.lucide_ic_arrow_up else R.drawable.lucide_ic_arrow_down
                                ),
                                contentDescription = stringResource(
                                    if (sortDirection == SortDirection.ASCENDING) AppR.string.sort_ascending else AppR.string.sort_descending
                                ),
                                tint = tint,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioFilterCategoryCard(
    iconRes: Int,
    label: String,
    selectedValue: String?,
    onClick: () -> Unit
) {
    val isActive = selectedValue != null
    val bg = if (isActive) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow
    val border = if (isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .tapScale(onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = if (isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = selectedValue ?: stringResource(AppR.string.radio_all),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    fontFamily = if (isActive) IbmPlexMonoFontFamily else null
                ),
                color = if (isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                painter = painterResource(R.drawable.lucide_ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun NameFilterSheet(
    title: String,
    options: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val filtered = remember(options, filter) {
        if (filter.isBlank()) options else options.filter { it.contains(filter, ignoreCase = true) }
    }

    FullOpenBottomSheet(onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                if (selected != null) {
                    Text(
                        stringResource(AppR.string.action_clear),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onSelect(null)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text(stringResource(AppR.string.radio_search)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_search),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (filter.isNotEmpty()) {
                        PressDepthIconButton(
                            iconRes = R.drawable.lucide_ic_x,
                            contentDescription = stringResource(AppR.string.radio_clear_search),
                            onClick = { filter = "" }
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 6.dp)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .padding(top = 6.dp)
            ) {
                item {
                    NameFilterRow(
                        label = stringResource(AppR.string.radio_all),
                        selected = selected == null,
                        onClick = {
                            onSelect(null)
                            onDismiss()
                        }
                    )
                }
                items(filtered, key = { it }) { option ->
                    NameFilterRow(
                        label = option,
                        selected = option == selected,
                        onClick = {
                            onSelect(option)
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NameFilterRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tapScaleChoice(selected, Role.RadioButton, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) tint else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.lucide_ic_check),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, count: Int? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(vertical = 8.dp)
    ) {
        Text(
            text.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
            color = MaterialTheme.colorScheme.tertiary
        )
        if (count != null && count > 0) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AddCustomStationDialog(onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    val trimmedUrl = url.trim()
    val isUrlValid = trimmedUrl.startsWith("http://", ignoreCase = true) || trimmedUrl.startsWith("https://", ignoreCase = true)

    AppDialog(
        title = stringResource(AppR.string.radio_add_custom_station),
        onDismiss = onDismiss,
        dismissLabel = stringResource(AppR.string.action_cancel),
        confirmLabel = stringResource(AppR.string.radio_add),
        confirmEnabled = name.isNotBlank() && isUrlValid,
        onConfirm = { onAdd(name.trim(), trimmedUrl) }
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(AppR.string.radio_station_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text(stringResource(AppR.string.radio_stream_url)) },
            placeholder = { Text(stringResource(AppR.string.radio_stream_url_placeholder)) },
            singleLine = true,
            isError = url.isNotBlank() && !isUrlValid,
            supportingText = {
                if (url.isNotBlank() && !isUrlValid) Text(stringResource(AppR.string.radio_invalid_stream_url))
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

