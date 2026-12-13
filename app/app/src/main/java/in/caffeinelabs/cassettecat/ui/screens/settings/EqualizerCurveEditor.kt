package `in`.caffeinelabs.cassettecat.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.R
import `in`.caffeinelabs.cassettecat.R as AppR
import `in`.caffeinelabs.cassettecat.data.playback.EQ_FILTER_Q
import `in`.caffeinelabs.cassettecat.data.playback.EQ_MAX_FILTERS
import `in`.caffeinelabs.cassettecat.data.playback.EqFilter
import `in`.caffeinelabs.cassettecat.data.playback.EqFilterType
import `in`.caffeinelabs.cassettecat.data.playback.EqualizerLevels
import `in`.caffeinelabs.cassettecat.data.playback.responseDb
import `in`.caffeinelabs.cassettecat.ui.components.PillButton
import `in`.caffeinelabs.cassettecat.ui.components.PillStyle
import `in`.caffeinelabs.cassettecat.ui.theme.IbmPlexMonoFontFamily
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private const val CURVE_RANGE_DB = 15f
private const val CURVE_POINTS = 120

/** Where frequencies and gains sit on the curve: 20 Hz to 20 kHz across, ±15 dB up and down. */
private class CurveGeometry(private val width: Float, height: Float, density: Density) {
    private val inset = with(density) { 14.dp.toPx() }
    private val labelArea = with(density) { 24.dp.toPx() }
    private val middle = (height - labelArea) / 2
    val plotHeight = height - labelArea

    fun x(hz: Double) = (ln(hz / 20) / ln(1000.0)).toFloat() * width
    fun y(db: Double) = middle - (db.coerceIn(-CURVE_RANGE_DB.toDouble(), CURVE_RANGE_DB.toDouble()) / CURVE_RANGE_DB).toFloat() * (middle - inset)
    fun hz(x: Float) = 20f * 1000f.pow((x / width).coerceIn(0f, 1f))
    fun db(y: Float) = ((middle - y) / (middle - inset) * CURVE_RANGE_DB).coerceIn(-CURVE_RANGE_DB, CURVE_RANGE_DB)
}

private fun roundHz(hz: Float) = if (hz < 1000) hz.roundToInt().toFloat() else (hz / 10).roundToInt() * 10f

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdvancedEqualizer(levels: EqualizerLevels, enabled: Boolean, viewModel: EqualizerViewModel) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    // Held while a point is dragged, so the curve follows the finger before anything is saved.
    var dragged by remember { mutableStateOf<List<EqFilter>?>(null) }
    val filters = dragged ?: levels.filters
    val shown = selected.coerceIn(0, (filters.size - 1).coerceAtLeast(0))
    val fileMessage by viewModel.fileMessage.collectAsStateWithLifecycle()
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importFilters)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let(viewModel::exportFilters)
    }

    Column(Modifier.padding(horizontal = 24.dp)) {
        EqualizerCurve(
            filters = filters,
            selected = shown,
            enabled = enabled,
            onSelect = { selected = it },
            onDrag = {
                dragged = it
                viewModel.setFiltersLive(it)
            },
            onRelease = {
                viewModel.setFilters(it)
                dragged = null
            }
        )
        Text(
            stringResource(if (filters.isEmpty()) AppR.string.equalizer_curve_empty else AppR.string.equalizer_curve_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )

        filters.getOrNull(shown)?.let { filter ->
            fun update(change: (EqFilter) -> EqFilter) =
                viewModel.setFilters(filters.mapIndexed { i, f -> if (i == shown) change(f) else f })
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(AppR.string.equalizer_filter_number, shown + 1),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                PillButton(
                    text = stringResource(AppR.string.equalizer_filter_remove),
                    onClick = { viewModel.removeFilter(shown) },
                    style = PillStyle.PLAIN,
                    enabled = enabled
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilterTypeField(filter.type, enabled, Modifier.weight(1f)) { type -> update { it.copy(type = type) } }
                EqNumberField(stringResource(AppR.string.equalizer_filter_frequency), filter.hz, 0, enabled, Modifier.weight(1f)) { hz ->
                    update { it.copy(hz = hz) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EqNumberField(stringResource(AppR.string.equalizer_filter_gain), filter.gainDb, 1, enabled, Modifier.weight(1f)) { gain ->
                    update { it.copy(gainDb = gain) }
                }
                EqNumberField(stringResource(AppR.string.equalizer_filter_width), filter.q, 2, enabled, Modifier.weight(1f)) { q ->
                    update { it.copy(q = q) }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.Bottom
        ) {
            EqNumberField(
                stringResource(AppR.string.equalizer_preamp),
                levels.advancedPreampDb,
                1,
                enabled,
                Modifier.width(112.dp),
                onCommit = viewModel::setAdvancedPreamp
            )
            PillButton(stringResource(AppR.string.equalizer_prevent_clipping), viewModel::preventClipping, style = PillStyle.PLAIN, enabled = enabled)
            if (filters.size < EQ_MAX_FILTERS) {
                PillButton(
                    text = stringResource(AppR.string.equalizer_add_filter),
                    onClick = { selected = viewModel.addFilter() },
                    enabled = enabled,
                    iconRes = R.drawable.lucide_ic_plus
                )
            }
            PillButton(stringResource(AppR.string.equalizer_import), { importLauncher.launch(arrayOf("text/*")) }, style = PillStyle.PLAIN, enabled = enabled)
            PillButton(
                stringResource(AppR.string.equalizer_export),
                { exportLauncher.launch("equalizer.txt") },
                style = PillStyle.PLAIN,
                enabled = enabled && filters.isNotEmpty()
            )
            PillButton(stringResource(AppR.string.equalizer_clear), viewModel::clearFilters, style = PillStyle.PLAIN, enabled = enabled && filters.isNotEmpty())
        }
        fileMessage?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun EqualizerCurve(
    filters: List<EqFilter>,
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onDrag: (List<EqFilter>) -> Unit,
    onRelease: (List<EqFilter>) -> Unit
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
    val description = pluralStringResource(AppR.plurals.equalizer_curve_description, filters.size, filters.size)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(240.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .semantics { contentDescription = description }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val geometry = CurveGeometry(size.width.toFloat(), size.height.toFloat(), this)
                    val start = currentFilters
                    val reach = 28.dp.toPx()
                    val hit = start.indices
                        .map { it to (Offset(geometry.x(start[it].hz.toDouble()), geometry.y(start[it].gainDb.toDouble())) - down.position).getDistance() }
                        .filter { it.second <= reach }
                        .minByOrNull { it.second }?.first ?: return@awaitEachGesture
                    onSelect(hit)
                    down.consume()
                    var working = start
                    var startSpan: Float? = null
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        event.changes.forEach { it.consume() }
                        val filter = working[hit]
                        val moved = if (pressed.size >= 2) {
                            // Spreading two fingers widens the filter, the way a pinch zooms out.
                            val span = (pressed[0].position - pressed[1].position).getDistance().coerceAtLeast(1f)
                            val first = startSpan ?: span.also { startSpan = it }
                            filter.copy(q = (start[hit].q * first / span).coerceIn(EQ_FILTER_Q))
                        } else if (startSpan == null) {
                            val at = pressed[0].position
                            filter.copy(hz = roundHz(geometry.hz(at.x)), gainDb = (geometry.db(at.y) * 10).roundToInt() / 10f)
                        } else {
                            filter
                        }
                        if (moved != filter) {
                            working = working.toMutableList().apply { this[hit] = moved }
                            onDrag(working)
                        }
                    }
                    if (working !== start) onRelease(working)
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
        val zero = geometry.y(0.0)
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, zero)
            lineTo(0f, zero)
            close()
        }
        drawPath(fill, accent.copy(alpha = 0.08f))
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

@Composable
private fun FilterTypeField(type: EqFilterType, enabled: Boolean, modifier: Modifier, onSelect: (EqFilterType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        FieldLabel(stringResource(AppR.string.equalizer_filter_type))
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(filterTypeLabel(type), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(
                    painter = painterResource(R.drawable.lucide_ic_chevron_down),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                EqFilterType.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(filterTypeLabel(option)) },
                        onClick = {
                            open = false
                            onSelect(option)
                        }
                    )
                }
            }
        }
    }
}

// The value is applied when the keyboard's Done is pressed or the field loses focus, so a half-typed number isn't heard.
@Composable
private fun EqNumberField(label: String, value: Float, decimals: Int, enabled: Boolean, modifier: Modifier, onCommit: (Float) -> Unit) {
    val formatted = String.format(Locale.US, "%.${decimals}f", value)
    var text by remember(formatted) { mutableStateOf(formatted) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    fun commit() {
        if (text == formatted) return
        val parsed = text.replace(',', '.').toFloatOrNull()
        if (parsed == null) text = formatted else onCommit(parsed)
    }
    Column(modifier) {
        FieldLabel(label)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            enabled = enabled,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = IbmPlexMonoFontFamily),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label }
                .onFocusChanged {
                    if (focused && !it.isFocused) commit()
                    focused = it.isFocused
                }
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}
