package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import io.github.extrbxy.soundbridge.device.EqualizerState
import kotlin.math.roundToInt

@Composable
internal fun StudioCard(content: @Composable ColumnScope.() -> Unit) {
    if (LocalStudioNested.current) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
        return
    }
    val minHeight = when (LocalStudioTile.current) {
        StudioTile.TOUCH, StudioTile.AUTO_PAUSE,
        StudioTile.HEAD_GESTURES, StudioTile.SIDETONE -> 136.dp

        StudioTile.DSEE, StudioTile.MEDIA -> 112.dp

        StudioTile.VOLUME -> 145.dp

        else -> 0.dp
    }
    Card(
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

internal val LocalStudioTile = staticCompositionLocalOf<StudioTile?> { null }
internal val LocalStudioNested = staticCompositionLocalOf { false }

@Composable
internal fun StudioHeading(label: Int, modifier: Modifier = Modifier) {
    if (LocalStudioNested.current && LocalStudioTile.current?.title == label) return
    Row(
        modifier.semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LocalStudioTile.current?.let { tile ->
            Icon(
                painterResource(tile.icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun StudioDisclosure(
    label: Int,
    expanded: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val state =
        stringResource(
            if (expanded) R.string.studio_layout_expanded else R.string.studio_layout_collapsed
        )
    TextButton(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            stateDescription =
                state
        },
        enabled = enabled,
        onClick = onClick
    ) {
        Text(
            stringResource(label),
            Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Icon(
            painterResource(
                if (expanded) R.drawable.ic_studio_collapse else R.drawable.ic_studio_expand
            ),
            contentDescription = null
        )
    }
}

@Composable
internal fun StudioBusyIndicator(busy: Boolean, description: String?) {
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp).clearAndSetSemantics {
                    if (description != null) {
                        contentDescription = description
                        liveRegion = LiveRegionMode.Polite
                    }
                },
                strokeWidth = 2.dp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioLevelSlider(
    level: Int,
    label: String,
    enabled: Boolean,
    onChange: (Int) -> Unit,
    onFinished: () -> Unit,
    displayedValue: String? = null
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (enabled) colors.primary else colors.outline.copy(alpha = 0.55f)
    val rail = colors.outline.copy(alpha = if (enabled) 0.7f else 0.35f)
    val majorMarks = colors.onSurfaceVariant.copy(alpha = if (enabled) 0.88f else 0.62f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val readout = displayedValue ?: stringResource(R.string.studio_level_readout, level)

    Slider(
        value = level.coerceIn(1, 20).toFloat(),
        onValueChange = { onChange(it.roundToInt()) },
        onValueChangeFinished = onFinished,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = label
            stateDescription = readout
        },
        enabled = enabled,
        valueRange = 1f..20f,
        steps = 18,
        thumb = {
            Canvas(Modifier.size(width = 22.dp, height = 28.dp)) {
                val faceHeight = 24.dp.toPx()
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(0f, (size.height - faceHeight) / 2f),
                    size = Size(size.width, faceHeight),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )
                // The center groove is the reading index; the side grooves frame the grip.
                for (groove in -1..1) {
                    val x = center.x + groove * 4.dp.toPx()
                    drawLine(
                        color = if (enabled) colors.onPrimary else colors.surface,
                        start = Offset(x, center.y - 5.dp.toPx()),
                        end = Offset(x, center.y + 5.dp.toPx()),
                        strokeWidth = if (groove == 0) 1.75.dp.toPx() else 1.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        },
        track = { slider ->
            Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                fun x(fraction: Float) = size.width * if (rtl) 1f - fraction else fraction

                val y = center.y
                drawLine(rail, Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
                drawLine(
                    accent,
                    Offset(x(0f), y),
                    Offset(x(slider.coercedValueAsFraction), y),
                    3.dp.toPx(),
                    StrokeCap.Round
                )
                for (mark in 1..20) {
                    val position = x((mark - 1) / 19f)
                    val major = mark == 1 || mark % 5 == 0
                    drawLine(
                        color = if (major) majorMarks else rail,
                        start = Offset(position, y + 11.dp.toPx()),
                        end = Offset(position, y + (if (major) 17 else 15).dp.toPx()),
                        strokeWidth = if (major) 1.25.dp.toPx() else 1.dp.toPx()
                    )
                }
            }
        }
    )
}

@Composable
internal fun EqualizerPlot(confirmed: EqualizerState, bands: List<Int>, height: Dp = 64.dp) {
    if (bands.size < 2 || bands.size != confirmed.frequencies.size ||
        confirmed.maxLevel <= 0
    ) {
        return
    }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.weight(1f).height(height)) {
            val left = 5.dp.toPx()
            val right = size.width - left
            if (right <= left) return@Canvas
            val top = 7.dp.toPx()
            val bottom = size.height - top
            val zero = confirmed.maxLevel / 2
            val fullScale = maxOf(zero, confirmed.maxLevel - zero)
            val zeroY = center.y
            fun position(index: Int, level: Int): Offset {
                val gain = level.coerceIn(0, confirmed.maxLevel) - zero
                return Offset(
                    left + (right - left) * index / (bands.size - 1),
                    zeroY - (bottom - top) * gain / (2f * fullScale)
                )
            }

            for (index in bands.indices) {
                val x = position(index, 0).x
                drawLine(colors.outlineVariant, Offset(x, top), Offset(x, bottom), 1.dp.toPx())
            }
            drawLine(
                colors.onSurfaceVariant.copy(alpha = 0.76f),
                Offset(left, zeroY),
                Offset(right, zeroY),
                1.dp.toPx()
            )
            val points = bands.mapIndexed(::position)
            points.zipWithNext().forEach { (from, to) ->
                drawLine(colors.primary, from, to, 2.dp.toPx(), StrokeCap.Round)
            }
            points.forEach { drawCircle(colors.primary, radius = 1.8.dp.toPx(), center = it) }
        }
        // The graph is optional context; the accessible band sliders provide the actual values.
        Text(
            stringResource(R.string.studio_eq_zero),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}
