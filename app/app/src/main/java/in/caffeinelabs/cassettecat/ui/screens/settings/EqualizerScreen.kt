package `in`.caffeinelabs.cassettecat.ui.screens.settings

import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import `in`.caffeinelabs.cassettecat.data.playback.CustomEqualizerPreset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.ui.components.AppDialog
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.playback.AutoEqProfile
import `in`.caffeinelabs.cassettecat.data.playback.AutoEqProfiles
import `in`.caffeinelabs.cassettecat.data.playback.EQ_BAND_HZ
import `in`.caffeinelabs.cassettecat.data.playback.EQ_LIMIT_MB
import `in`.caffeinelabs.cassettecat.data.playback.EqPreset
import `in`.caffeinelabs.cassettecat.ui.components.PressDepthIconButton
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import `in`.caffeinelabs.cassettecat.ui.util.hapticToggle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    listBottomPadding: Dp = 0.dp,
    viewModel: EqualizerViewModel = viewModel()
) {
    val levels by viewModel.levels.collectAsStateWithLifecycle()
    val isBassBoostSupported by viewModel.isBassBoostSupported.collectAsStateWithLifecycle()
    val isVirtualizerSupported by viewModel.isVirtualizerSupported.collectAsStateWithLifecycle()
    val isLoudnessEnhancerSupported by viewModel.isLoudnessEnhancerSupported.collectAsStateWithLifecycle()

    val isEnabled = levels.enabled
    val curveChanged = if (levels.advanced) {
        levels.filters.isNotEmpty() || levels.advancedPreampDb != 0f
    } else {
        levels.bandLevelsMb.any { it != 0 } || levels.preampGainMb != 0
    }
    val hasCustomModifications = curveChanged || levels.bassBoostStrength > 0 || levels.virtualizerStrength > 0 ||
        levels.loudnessNormalization
    val contentAlpha by animateFloatAsState(targetValue = if (isEnabled) 1.0f else 0.45f, label = "eqContentAlpha")

    var showAutoEqPicker by remember { mutableStateOf(false) }
    var selectedAutoEqName by remember { mutableStateOf<String?>(null) }
    // Another output brings its own curve, which isn't the calibration picked here.
    LaunchedEffect(levels.output) { selectedAutoEqName = null }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var deletingPreset by remember { mutableStateOf<CustomEqualizerPreset?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, top = 20.dp, end = 24.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PressDepthIconButton(
                iconRes = R.drawable.lucide_ic_chevron_left,
                contentDescription = stringResource(AppR.string.action_back),
                onClick = onBack
            )
            Text(
                stringResource(AppR.string.equalizer_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f)
            )
            AnimatedVisibility(visible = hasCustomModifications) {
                PressDepthIconButton(
                    iconRes = R.drawable.lucide_ic_rotate_ccw,
                    contentDescription = stringResource(AppR.string.equalizer_reset),
                    onClick = {
                        viewModel.reset()
                        selectedAutoEqName = null
                    }
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = isEnabled,
                onCheckedChange = hapticToggle { viewModel.setMasterEnabled(it) },
                colors = appSwitchColors()
            )
        }

        val range = -EQ_LIMIT_MB..EQ_LIMIT_MB
        val scrollState = rememberScrollState()

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scrollState)
                .alpha(contentAlpha)
                .padding(bottom = listBottomPadding + 32.dp)
        ) {
            SheetPickerRow(
                title = stringResource(AppR.string.equalizer_mode),
                subtitle = stringResource(
                    if (levels.advanced) AppR.string.equalizer_mode_advanced_description else AppR.string.equalizer_mode_simple_description
                ),
                iconRes = R.drawable.lucide_ic_sliders_horizontal,
                options = listOf(false, true),
                selected = levels.advanced,
                label = { stringResource(if (it) AppR.string.equalizer_mode_advanced else AppR.string.equalizer_mode_simple) },
                onSelect = viewModel::setAdvanced
            )
            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                ToggleRow(
                    title = stringResource(AppR.string.equalizer_per_output),
                    subtitle = stringResource(AppR.string.equalizer_per_output_description),
                    checked = levels.perOutput,
                    onCheckedChange = viewModel::setPerOutput,
                    iconRes = R.drawable.lucide_ic_headphones
                )
            }
            Spacer(Modifier.height(8.dp))

            if (levels.advanced) {
                AdvancedEqualizer(levels, isEnabled, viewModel)
            } else {
                Text(
                    stringResource(AppR.string.equalizer_headphone_calibration_section),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        .clickable(enabled = isEnabled) { showAutoEqPicker = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_headphones),
                        contentDescription = null,
                        tint = if (selectedAutoEqName != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedAutoEqName ?: stringResource(AppR.string.equalizer_select_headphone),
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = if (selectedAutoEqName != null) IbmPlexMonoFontFamily else MaterialTheme.typography.bodyMedium.fontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (selectedAutoEqName != null) {
                                stringResource(AppR.string.equalizer_autoeq_applied)
                            } else {
                                stringResource(AppR.string.equalizer_calibrated_models, AutoEqProfiles.profiles.size)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.lucide_ic_chevron_right),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(Modifier.height(20.dp))

                Text(
                    stringResource(AppR.string.equalizer_presets_section),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable(enabled = isEnabled) { showSavePresetDialog = true }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.lucide_ic_plus),
                                contentDescription = stringResource(AppR.string.equalizer_save_preset),
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(AppR.string.equalizer_save_preset),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    items(levels.customPresets, key = { it.id }) { preset ->
                        val isSelected = levels.selectedCustomPresetId == preset.id
                        PresetChip(
                            name = preset.name,
                            selected = isSelected,
                            enabled = isEnabled,
                            onClick = {
                                selectedAutoEqName = null
                                viewModel.applyCustomPreset(preset)
                            },
                            onDelete = { deletingPreset = preset }
                        )
                    }

                    items(EqPreset.entries) { preset ->
                        PresetChip(
                            name = presetLabel(preset),
                            selected = levels.selectedPresetIndex == preset.ordinal && levels.selectedCustomPresetId == null,
                            enabled = isEnabled,
                            onClick = {
                                selectedAutoEqName = null
                                viewModel.applyPreset(preset)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))

                Text(
                    stringResource(AppR.string.equalizer_frequency_bands_section),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )

                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    BipolarEqualizerBandSlider(
                        output = levels.output,
                        label = stringResource(AppR.string.equalizer_preamp),
                        valueMb = levels.preampGainMb,
                        rangeMb = range,
                        enabled = isEnabled,
                        onValueLiveChange = viewModel::setPreampLive,
                        onValueCommit = viewModel::setPreamp
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                    EQ_BAND_HZ.forEachIndexed { band, hz ->
                        BipolarEqualizerBandSlider(
                            output = levels.output,
                            label = formatFreqLabel(hz),
                            valueMb = levels.bandLevelsMb.getOrElse(band) { 0 },
                            rangeMb = range,
                            enabled = isEnabled,
                            onValueLiveChange = { levelMb -> viewModel.setBandLevelLive(band, levelMb) },
                            onValueCommit = { levelMb -> viewModel.setBandLevel(band, levelMb) }
                        )
                        if (band != EQ_BAND_HZ.lastIndex) {
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }

            if (isBassBoostSupported || isVirtualizerSupported) {
                Spacer(Modifier.height(20.dp))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                Spacer(Modifier.height(16.dp))

                Text(
                    stringResource(AppR.string.equalizer_audio_enhancements_section),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )

                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    if (isBassBoostSupported) {
                        UnipolarAudioSlider(
                            output = levels.output,
                            label = stringResource(AppR.string.equalizer_bass_boost),
                            value = levels.bassBoostStrength,
                            maxVal = 1000,
                            enabled = isEnabled,
                            displayFormatter = { "${(it / 10).coerceIn(0, 100)}%" },
                            onValueLiveChange = { viewModel.setBassBoostStrengthLive(it) },
                            onValueCommit = { viewModel.setBassBoostStrength(it) }
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    if (isVirtualizerSupported) {
                        UnipolarAudioSlider(
                            output = levels.output,
                            label = stringResource(AppR.string.equalizer_surround_virtualizer),
                            value = levels.virtualizerStrength,
                            maxVal = 1000,
                            enabled = isEnabled,
                            displayFormatter = { "${(it / 10).coerceIn(0, 100)}%" },
                            onValueLiveChange = { viewModel.setVirtualizerStrengthLive(it) },
                            onValueCommit = { viewModel.setVirtualizerStrength(it) }
                        )
                    }
                }
            }

            // Normalization runs on the phone's loudness effect, which some phones have without bass boost or virtualizer.
            if (isLoudnessEnhancerSupported) {
                Spacer(Modifier.height(20.dp))

                Text(
                    stringResource(AppR.string.equalizer_loudness_dynamics_section),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )

                Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                    ToggleRow(
                        title = stringResource(AppR.string.equalizer_loudness_normalization),
                        subtitle = stringResource(AppR.string.equalizer_loudness_normalization_description),
                        checked = levels.loudnessNormalization,
                        onCheckedChange = { viewModel.setLoudnessNormalization(it) },
                        iconRes = R.drawable.lucide_ic_volume_2,
                        enabled = isEnabled
                    )
                }
            }
        }
    }

    if (showAutoEqPicker) {
        AutoEqPickerSheet(
            currentSelected = selectedAutoEqName,
            onDismiss = { showAutoEqPicker = false },
            onSelect = { profile ->
                selectedAutoEqName = "${profile.brand} ${profile.name}"
                viewModel.applyAutoEq(profile)
                showAutoEqPicker = false
            }
        )
    }

    deletingPreset?.let { preset ->
        AppDialog(
            title = stringResource(AppR.string.equalizer_delete_title, preset.name),
            message = stringResource(AppR.string.equalizer_delete_message),
            onDismiss = { deletingPreset = null },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.action_delete),
            confirmStyle = PillStyle.DESTRUCTIVE,
            onConfirm = {
                viewModel.deleteCustomPreset(preset.id)
                deletingPreset = null
            }
        )
    }

    if (showSavePresetDialog) {
        var presetNameInput by remember { mutableStateOf("") }
        AppDialog(
            title = stringResource(AppR.string.equalizer_save_dialog_title),
            message = stringResource(AppR.string.equalizer_save_dialog_message),
            onDismiss = { showSavePresetDialog = false },
            dismissLabel = stringResource(AppR.string.action_cancel),
            confirmLabel = stringResource(AppR.string.action_save),
            confirmEnabled = presetNameInput.isNotBlank(),
            onConfirm = {
                viewModel.saveCurrentAsPreset(presetNameInput)
                showSavePresetDialog = false
            }
        ) {
            TextField(
                value = presetNameInput,
                onValueChange = { presetNameInput = it },
                placeholder = { Text(stringResource(AppR.string.equalizer_save_dialog_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoEqPickerSheet(
    currentSelected: String?,
    onDismiss: () -> Unit,
    onSelect: (AutoEqProfile) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    val filteredProfiles = remember(searchQuery) {
        if (searchQuery.isBlank()) {
            AutoEqProfiles.profiles
        } else {
            val q = searchQuery.trim().lowercase(Locale.US)
            AutoEqProfiles.profiles.filter {
                it.brand.lowercase(Locale.US).contains(q) || it.name.lowercase(Locale.US).contains(q)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 32.dp)
        ) {
            Text(
                stringResource(AppR.string.equalizer_calibration_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            Text(
                stringResource(AppR.string.equalizer_calibration_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
            )

            Spacer(Modifier.height(16.dp))

            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(AppR.string.equalizer_search_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(12.dp)),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredProfiles, key = { "${it.brand}_${it.name}" }) { profile ->
                    val fullName = "${profile.brand} ${profile.name}"
                    val isSelected = currentSelected == fullName
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(profile) }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                profile.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                profile.brand,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSelected) {
                            Icon(
                                painter = painterResource(R.drawable.lucide_ic_check),
                                contentDescription = stringResource(AppR.string.equalizer_selected),
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun presetLabel(preset: EqPreset): String = stringResource(
    when (preset) {
        EqPreset.FLAT -> AppR.string.equalizer_preset_flat
        EqPreset.BASS_BOOST -> AppR.string.equalizer_preset_bass_boost
        EqPreset.TREBLE_BOOST -> AppR.string.equalizer_preset_treble_boost
        EqPreset.VOCAL -> AppR.string.equalizer_preset_vocal
        EqPreset.LOUDNESS -> AppR.string.equalizer_preset_loudness
    }
)

internal fun formatFreqLabel(hz: Int): String =
    if (hz >= 1000) String.format(Locale.US, "%.1f kHz", hz / 1000f) else "$hz Hz"

// A saved preset also gets a delete button, so its chip sits a little tighter.
@Composable
private fun PresetChip(
    name: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val bg = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow
    val borderColor = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val fg = if (selected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(bg)
            .border(if (selected) 1.dp else 0.5.dp, borderColor, RoundedCornerShape(100.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(
                start = if (onDelete == null) 16.dp else 14.dp,
                end = if (onDelete == null) 16.dp else 6.dp,
                top = if (onDelete == null) 8.dp else 5.dp,
                bottom = if (onDelete == null) 8.dp else 5.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            name,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = fg
        )
        if (onDelete != null) {
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled, onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_x),
                    contentDescription = stringResource(AppR.string.equalizer_delete_preset),
                    tint = fg.copy(alpha = 0.6f),
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BipolarEqualizerBandSlider(
    output: String?,
    label: String,
    valueMb: Int,
    rangeMb: IntRange,
    enabled: Boolean,
    onValueLiveChange: (Int) -> Unit,
    onValueCommit: (Int) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    // The output these values belong to: another one coming in drops a drag under way, so it's never saved there.
    var dragValueMb by remember(output) { mutableStateOf<Float?>(null) }
    var previousSign by remember { mutableStateOf(if (valueMb >= 0) 1 else -1) }
    val displayedValueMb = dragValueMb ?: valueMb.toFloat()
    val min = rangeMb.first.toFloat()
    val max = rangeMb.last.toFloat()
    val validRange = if (max > min) min..max else -1500f..1500f

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = String.format(Locale.US, "%+.1f dB", displayedValueMb / 100f),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = if (displayedValueMb.roundToInt() != 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = enabled, onClickLabel = stringResource(AppR.string.equalizer_reset_value, label)) {
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        dragValueMb = null
                        onValueLiveChange(0)
                        onValueCommit(0)
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }

        key(output) {
            Slider(
                value = displayedValueMb.coerceIn(validRange),
                onValueChange = { raw ->
                    val currentSign = if (raw >= 0) 1 else -1
                    if (currentSign != previousSign) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        previousSign = currentSign
                    }
                    dragValueMb = raw
                    onValueLiveChange(raw.roundToInt())
                },
                onValueChangeFinished = {
                    val finalVal = (dragValueMb ?: valueMb.toFloat()).roundToInt()
                    onValueCommit(finalVal)
                    dragValueMb = null
                },
                valueRange = validRange,
                enabled = enabled,
                track = { sliderState -> BipolarEqTrack(sliderState) },
                thumb = { EqFaderThumb() }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnipolarAudioSlider(
    output: String?,
    label: String,
    value: Int,
    maxVal: Int,
    enabled: Boolean,
    displayFormatter: (Int) -> String,
    onValueLiveChange: (Int) -> Unit,
    onValueCommit: (Int) -> Unit,
    resetValue: Int = 0
) {
    val haptics = LocalHapticFeedback.current
    var dragValue by remember(output) { mutableStateOf<Float?>(null) }
    val displayedValue = dragValue ?: value.toFloat()
    val validRange = 0f..maxVal.toFloat().coerceAtLeast(1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = displayFormatter(displayedValue.roundToInt()),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = IbmPlexMonoFontFamily),
                color = if (displayedValue.roundToInt() != resetValue) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = enabled, onClickLabel = stringResource(AppR.string.equalizer_reset_value, label)) {
                        haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                        dragValue = null
                        onValueLiveChange(resetValue)
                        onValueCommit(resetValue)
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }

        key(output) {
            Slider(
                value = displayedValue.coerceIn(validRange),
                onValueChange = { raw ->
                    dragValue = raw
                    onValueLiveChange(raw.roundToInt())
                },
                onValueChangeFinished = {
                    val finalVal = (dragValue ?: value.toFloat()).roundToInt()
                    onValueCommit(finalVal)
                    dragValue = null
                },
                valueRange = validRange,
                enabled = enabled,
                track = { sliderState -> UnipolarTrack(sliderState) },
                thumb = { EqFaderThumb() }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BipolarEqTrack(sliderState: SliderState) {
    val grooveColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val activeColor = MaterialTheme.colorScheme.tertiary
    val centerMarkColor = MaterialTheme.colorScheme.outlineVariant

    val range = (sliderState.valueRange.endInclusive - sliderState.valueRange.start).coerceAtLeast(1f)
    val fraction = ((sliderState.value - sliderState.valueRange.start) / range).coerceIn(0f, 1f)
    // Where 0 dB sits, which is off centre on a range that cuts further than it boosts.
    val centerFraction = (-sliderState.valueRange.start / range).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(grooveColor)
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val centerX = size.width * centerFraction
            val thumbX = size.width * fraction

            drawLine(
                color = centerMarkColor,
                start = Offset(centerX, -4.dp.toPx()),
                end = Offset(centerX, size.height + 4.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )

            if (thumbX > centerX + 1f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(centerX, 0f),
                    size = Size(thumbX - centerX, size.height),
                    cornerRadius = CornerRadius(3.dp.toPx())
                )
            } else if (thumbX < centerX - 1f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(thumbX, 0f),
                    size = Size(centerX - thumbX, size.height),
                    cornerRadius = CornerRadius(3.dp.toPx())
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnipolarTrack(sliderState: SliderState) {
    val grooveColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val activeColor = MaterialTheme.colorScheme.tertiary

    val range = (sliderState.valueRange.endInclusive - sliderState.valueRange.start).coerceAtLeast(1f)
    val fraction = ((sliderState.value - sliderState.valueRange.start) / range).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(grooveColor)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(activeColor, RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun EqFaderThumb() {
    Box(
        modifier = Modifier
            .size(width = 12.dp, height = 24.dp)
            .shadow(3.dp, RoundedCornerShape(3.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.tertiary,
                        MaterialTheme.colorScheme.tertiaryContainer
                    )
                ),
                RoundedCornerShape(3.dp)
            )
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(3.dp)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(2.dp)
                .background(MaterialTheme.colorScheme.onTertiary, RoundedCornerShape(1.dp))
        )
    }
}
