package `in`.caffeinelabs.cassettecat.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.playback.EQ_ADVANCED_PREAMP_DB
import `in`.caffeinelabs.cassettecat.data.playback.EQ_BAND_Q
import `in`.caffeinelabs.cassettecat.data.playback.EQ_FILTER_GAIN_DB
import `in`.caffeinelabs.cassettecat.data.playback.EQ_FILTER_HZ
import `in`.caffeinelabs.cassettecat.data.playback.EQ_FILTER_Q
import `in`.caffeinelabs.cassettecat.data.playback.EQ_MAX_FILTERS
import `in`.caffeinelabs.cassettecat.data.playback.EqFilter
import `in`.caffeinelabs.cassettecat.data.playback.EqFilterType
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.playback.responseDb
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private val CURVE_RANGE_DB = EQ_FILTER_GAIN_DB.endInclusive
private const val CURVE_POINTS = 120

/** Where frequencies and gains sit on the curve: 20 Hz to 20 kHz across, and a filter's full gain range up and down. */
private class CurveGeometry(private val width: Float, height: Float, density: Density) {
    private val inset = with(density) { 14.dp.toPx() }
    private val labelArea = with(density) { 24.dp.toPx() }
    private val middle = (height - labelArea) / 2
    val plotHeight = height - labelArea

    // Inset like the gains, so a point at 20 Hz or 20 kHz isn't cut in half by the rounded edge.
    fun x(hz: Double) = inset + (ln(hz / 20) / ln(1000.0)).toFloat() * (width - 2 * inset)
    fun y(db: Double) = middle - (db.coerceIn(-CURVE_RANGE_DB.toDouble(), CURVE_RANGE_DB.toDouble()) / CURVE_RANGE_DB).toFloat() * (middle - inset)
    fun hz(x: Float) = 20f * 1000f.pow(((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f))
    fun db(y: Float) = ((middle - y) / (middle - inset) * CURVE_RANGE_DB).coerceIn(-CURVE_RANGE_DB, CURVE_RANGE_DB)
}

// Below 100 Hz the slider's steps are under a hertz apart, so tenths keep each step its own frequency.
private fun roundHz(hz: Float) = when {
    hz < 100 -> (hz * 10).roundToInt() / 10f
    hz < 1000 -> hz.roundToInt().toFloat()
    else -> (hz / 10).roundToInt() * 10f
}

@Composable
internal fun AdvancedEqualizer(levels: EqualizerLevels, enabled: Boolean, viewModel: EqualizerViewModel) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    // Held while a point or slider is dragged, so the curve follows before anything is saved.
    var dragged by remember { mutableStateOf<List<EqFilter>?>(null) }
    val filters = dragged ?: levels.filters
    // Turning the equalizer off, or moving to another output, cancels a drag before it's let go, so the curve goes back
    // to what was saved.
    LaunchedEffect(enabled, levels.output) { dragged = null }
    // Leaving mid-drag drops the unsaved sound too, as long as the drag's output is still the one playing.
    val output by rememberUpdatedState(levels.output)
    DisposableEffect(Unit) { onDispose { if (dragged != null) viewModel.dropPreview(output) } }
    val shown = selected.coerceIn(0, (filters.size - 1).coerceAtLeast(0))
    val fileMessage by viewModel.fileMessage.collectAsStateWithLifecycle()
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importFilters)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let(viewModel::exportFilters)
    }
    fun live(changed: List<EqFilter>) {
        dragged = changed
        viewModel.setFiltersLive(changed)
    }
    fun commit(changed: List<EqFilter>, output: String? = levels.output) {
        viewModel.setFilters(changed, output)
        dragged = null
    }

    Column(Modifier.padding(horizontal = 24.dp)) {
        EqualizerCurve(
            filters = filters,
            selected = shown,
            enabled = enabled,
            output = levels.output,
            onSelect = { selected = it },
            onDrag = ::live,
            onRelease = ::commit
        )
        Text(
            stringResource(if (filters.isEmpty()) AppR.string.equalizer_curve_empty else AppR.string.equalizer_curve_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )
    }

    filters.getOrNull(shown)?.let { filter ->
        fun changed(change: (EqFilter) -> EqFilter) = filters.mapIndexed { i, f -> if (i == shown) change(f) else f }
        Spacer(Modifier.height(20.dp))
        SectionLabel(stringResource(AppR.string.equalizer_filter_number, shown + 1))
        SheetPickerRow(
            title = stringResource(AppR.string.equalizer_filter_type),
            subtitle = stringResource(AppR.string.equalizer_filter_type_description),
            iconRes = R.drawable.lucide_ic_audio_lines,
            options = EqFilterType.entries,
            selected = filter.type,
            label = { filterTypeLabel(it) },
            enabled = enabled,
            onSelect = { type -> commit(changed { it.copy(type = type) }) }
        )
        Column(Modifier.padding(horizontal = 24.dp)) {
            UnipolarAudioSlider(
                output = levels.output,
                label = stringResource(AppR.string.equalizer_filter_frequency),
                value = sliderStep(filter.hz, EQ_FILTER_HZ),
                maxVal = SLIDER_STEPS,
                enabled = enabled,
                displayFormatter = { formatFreqLabel(roundHz(fromSliderStep(it, EQ_FILTER_HZ)).roundToInt()) },
                onValueLiveChange = { step -> live(changed { it.copy(hz = roundHz(fromSliderStep(step, EQ_FILTER_HZ))) }) },
                onValueCommit = { step -> commit(changed { it.copy(hz = roundHz(fromSliderStep(step, EQ_FILTER_HZ))) }) },
                resetValue = sliderStep(1000f, EQ_FILTER_HZ)
            )
            Spacer(Modifier.height(8.dp))
            BipolarEqualizerBandSlider(
                output = levels.output,
                label = stringResource(AppR.string.equalizer_filter_gain),
                valueMb = (filter.gainDb * 100).roundToInt(),
                rangeMb = (EQ_FILTER_GAIN_DB.start * 100).roundToInt()..(EQ_FILTER_GAIN_DB.endInclusive * 100).roundToInt(),
                enabled = enabled,
                onValueLiveChange = { mb -> live(changed { it.copy(gainDb = mb / 100f) }) },
                onValueCommit = { mb -> commit(changed { it.copy(gainDb = mb / 100f) }) }
            )
            Spacer(Modifier.height(8.dp))
            UnipolarAudioSlider(
                output = levels.output,
                label = stringResource(AppR.string.equalizer_filter_width),
                value = sliderStep(filter.q, EQ_FILTER_Q),
                maxVal = SLIDER_STEPS,
                enabled = enabled,
                displayFormatter = { String.format(Locale.US, "Q %.2f", fromSliderStep(it, EQ_FILTER_Q)) },
                onValueLiveChange = { step -> live(changed { it.copy(q = fromSliderStep(step, EQ_FILTER_Q)) }) },
                onValueCommit = { step -> commit(changed { it.copy(q = fromSliderStep(step, EQ_FILTER_Q)) }) },
                resetValue = sliderStep(EQ_BAND_Q, EQ_FILTER_Q)
            )
        }
        Column(Modifier.padding(horizontal = 4.dp)) {
            ActionRow(
                title = stringResource(AppR.string.equalizer_filter_remove),
                subtitle = stringResource(AppR.string.equalizer_filter_remove_description),
                iconRes = R.drawable.lucide_ic_trash_2,
                enabled = enabled,
                onClick = { viewModel.removeFilter(shown) }
            )
        }
    }

    Spacer(Modifier.height(20.dp))
    SectionLabel(stringResource(AppR.string.equalizer_filters_section))
    Column(Modifier.padding(horizontal = 24.dp)) {
        BipolarEqualizerBandSlider(
            output = levels.output,
            label = stringResource(AppR.string.equalizer_preamp),
            valueMb = (levels.advancedPreampDb * 100).roundToInt(),
            rangeMb = (EQ_ADVANCED_PREAMP_DB.start * 100).roundToInt()..(EQ_ADVANCED_PREAMP_DB.endInclusive * 100).roundToInt(),
            enabled = enabled,
            onValueLiveChange = { mb -> viewModel.setAdvancedPreampLive(mb / 100f) },
            onValueCommit = { mb -> viewModel.setAdvancedPreamp(mb / 100f) }
        )
    }
    Column(Modifier.padding(horizontal = 4.dp)) {
        if (filters.size < EQ_MAX_FILTERS) {
            ActionRow(
                title = stringResource(AppR.string.equalizer_add_filter),
                subtitle = stringResource(AppR.string.equalizer_add_filter_description),
                iconRes = R.drawable.lucide_ic_plus,
                enabled = enabled,
                onClick = { selected = viewModel.addFilter() }
            )
        }
        ActionRow(
            title = stringResource(AppR.string.equalizer_prevent_clipping),
            subtitle = stringResource(AppR.string.equalizer_prevent_clipping_description),
            iconRes = R.drawable.lucide_ic_shield_check,
            enabled = enabled,
            onClick = { viewModel.preventClipping() }
        )
        ActionRow(
            title = stringResource(AppR.string.equalizer_import),
            subtitle = stringResource(AppR.string.equalizer_import_description),
            iconRes = R.drawable.lucide_ic_upload,
            enabled = enabled,
            onClick = { importLauncher.launch(arrayOf("text/*")) }
        )
        if (filters.isNotEmpty()) {
            ActionRow(
                title = stringResource(AppR.string.equalizer_export),
                subtitle = stringResource(AppR.string.equalizer_export_description),
                iconRes = R.drawable.lucide_ic_download,
                enabled = enabled,
                onClick = { exportLauncher.launch("equalizer.txt") }
            )
            ActionRow(
                title = stringResource(AppR.string.equalizer_clear),
                subtitle = stringResource(AppR.string.equalizer_clear_description),
                iconRes = R.drawable.lucide_ic_rotate_ccw,
                enabled = enabled,
                onClick = { viewModel.clearFilters() }
            )
        }
    }
    fileMessage?.let {
        Text(
            stringResource(it),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
    }
}

private const val SLIDER_STEPS = 1000

// Frequency and width are spread on a log scale, as each step up the slider should sound like the same change.
private fun sliderStep(value: Float, range: ClosedFloatingPointRange<Float>): Int =
    (ln(value / range.start) / ln(range.endInclusive / range.start) * SLIDER_STEPS).roundToInt()

private fun fromSliderStep(step: Int, range: ClosedFloatingPointRange<Float>): Float =
    range.start * (range.endInclusive / range.start).pow(step.toFloat() / SLIDER_STEPS)

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

@Composable
private fun EqualizerCurve(
    filters: List<EqFilter>,
    selected: Int,
    enabled: Boolean,
    output: String?,
    onSelect: (Int) -> Unit,
    onDrag: (List<EqFilter>) -> Unit,
    onRelease: (List<EqFilter>, String?) -> Unit
) {
    val accent = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val handleFill = MaterialTheme.colorScheme.surface
    val handleText = MaterialTheme.colorScheme.onSurface
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = IbmPlexMonoFontFamily, fontSize = 10.sp, color = label)
    val numberStyle = MaterialTheme.typography.labelSmall.copy(color = handleText)
    val currentFilters by rememberUpdatedState(filters)
    val currentSelected by rememberUpdatedState(selected)
    val description = pluralStringResource(AppR.plurals.equalizer_curve_description, filters.size, filters.size)
    val selectLabels = filters.indices.map { stringResource(AppR.string.equalizer_select_filter, it + 1) }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .semantics {
                contentDescription = description
                // Without a pointer, each filter is picked from the accessibility actions instead of by its point.
                customActions = selectLabels.mapIndexed { i, label -> CustomAccessibilityAction(label) { onSelect(i); true } }
            }
            // A new output cancels a drag under way, so the curve it started on isn't saved to the new one.
            .pointerInput(enabled, output) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val geometry = CurveGeometry(size.width.toFloat(), size.height.toFloat(), this)
                    val start = currentFilters
                    val reach = 28.dp.toPx()
                    fun pointOf(filter: EqFilter) = Offset(geometry.x(filter.hz.toDouble()), geometry.y(filter.gainDb.toDouble()))
                    val near = start.indices
                        .map { it to (pointOf(start[it]) - down.position).getDistance() }
                        .filter { it.second <= reach }
                        .sortedBy { it.second }
                    val closest = near.firstOrNull()?.second ?: return@awaitEachGesture
                    // Points on top of each other are picked in turn by tapping again.
                    val stacked = near.filter { it.second <= closest + 1f }.map { it.first }.sorted()
                    val hit = stacked.getOrNull(stacked.indexOf(currentSelected) + 1) ?: stacked.first()
                    onSelect(hit)
                    down.consume()
                    var working = start
                    // The point keeps its distance from the finger, so it doesn't jump to where the finger landed.
                    var grab = pointOf(start[hit]) - down.position
                    var startSpan: Float? = null
                    var startQ = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        event.changes.forEach { it.consume() }
                        val filter = working[hit]
                        val moved = if (pressed.size >= 2) {
                            // Spreading two fingers widens the filter, the way a pinch zooms out.
                            val span = (pressed[0].position - pressed[1].position).getDistance().coerceAtLeast(1f)
                            val first = startSpan ?: span.also { startSpan = it; startQ = filter.q }
                            filter.copy(q = (startQ * first / span).coerceIn(EQ_FILTER_Q))
                        } else {
                            // The finger left after a pinch moves the point again, and a second pinch starts from here.
                            if (startSpan != null) grab = pointOf(filter) - pressed[0].position
                            startSpan = null
                            val at = pressed[0].position + grab
                            filter.copy(hz = roundHz(geometry.hz(at.x)), gainDb = (geometry.db(at.y) * 10).roundToInt() / 10f)
                        }
                        if (moved != filter) {
                            working = working.toMutableList().apply { this[hit] = moved }
                            onDrag(working)
                        }
                    }
                    if (working !== start) onRelease(working, output)
                }
            }
    ) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val geometry = CurveGeometry(size.width, size.height, this)
        for (db in listOf(12, 6, 0, -6, -12)) {
            val y = geometry.y(db.toDouble())
            drawLine(grid.copy(alpha = if (db == 0) 0.9f else 0.4f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            drawText(textMeasurer, if (db > 0) "+$db" else "$db", Offset(8.dp.toPx(), y - 14.dp.toPx()), labelStyle)
        }
        for ((hz, text) in listOf(100 to "100", 1000 to "1K", 10_000 to "10K")) {
            val x = geometry.x(hz.toDouble())
            drawLine(grid.copy(alpha = 0.4f), Offset(x, 0f), Offset(x, geometry.plotHeight), 1.dp.toPx())
            val measured = textMeasurer.measure(text, labelStyle)
            drawText(measured, topLeft = Offset(x - measured.size.width / 2f, size.height - measured.size.height - 4.dp.toPx()))
        }

        // Drawn without the preamp, so each point sits on the part of the curve it shapes.
        val line = Path()
        for (i in 0 until CURVE_POINTS) {
            val hz = 20.0 * 1000.0.pow(i / (CURVE_POINTS - 1.0))
            val point = Offset(geometry.x(hz), geometry.y(responseDb(filters, hz)))
            if (i == 0) line.moveTo(point.x, point.y) else line.lineTo(point.x, point.y)
        }
        drawPath(line, accent, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        filters.forEachIndexed { index, filter ->
            val center = Offset(geometry.x(filter.hz.toDouble()), geometry.y(filter.gainDb.toDouble()))
            val isSelected = index == selected
            val radius = (if (isSelected) 15 else 13).dp.toPx()
            drawCircle(handleFill, radius, center)
            drawCircle(accent, radius, center, style = Stroke(width = (if (isSelected) 3f else 1.5f).dp.toPx()))
            val number = textMeasurer.measure("${index + 1}", numberStyle)
            drawText(number, topLeft = center - Offset(number.size.width / 2f, number.size.height / 2f))
        }
    }
}

@Composable
private fun filterTypeLabel(type: EqFilterType): String = stringResource(
    when (type) {
        EqFilterType.PEAK -> AppR.string.equalizer_filter_peak
        EqFilterType.LOW_SHELF -> AppR.string.equalizer_filter_low_shelf
        EqFilterType.HIGH_SHELF -> AppR.string.equalizer_filter_high_shelf
    }
)
