package io.github.extrbxy.soundbridge.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.extrbxy.soundbridge.R
import kotlin.math.abs

private data class SectionDrag(val tile: StudioTile, val grabY: Float, val height: Int)

@Composable
internal fun StudioLayoutEditor(
    layout: StudioLayout,
    onLayout: (StudioLayout) -> Unit,
    modifier: Modifier = Modifier
) {
    val list = rememberLazyListState()
    val handles = remember { mutableMapOf<StudioTile, LayoutCoordinates>() }
    val currentLayout by rememberUpdatedState(layout)
    val save by rememberUpdatedState(onLayout)
    var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var drag by remember { mutableStateOf<SectionDrag?>(null) }
    var draft by remember { mutableStateOf<StudioLayout?>(null) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    val activeLayout = draft ?: layout
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val maxSpeed = with(LocalDensity.current) { 760.dp.toPx() }

    fun moveDraft(moving: SectionDrag): StudioLayout? {
        val before = draft ?: return null
        val info = list.layoutInfo
        val after = before.reorder(moving, fingerY, info)
        if (after != before) {
            val first = list.firstVisibleItemIndex
            if (info.visibleItemsInfo.any { it.index == first && it.key == moving.tile.stableId }) {
                // Keep the viewport, rather than scrolling to follow the dragged item's key.
                list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
            }
            draft = after
        }
        return after
    }

    // The gesture lives above the lazy list, so scrolling a row out of view won't cancel it.
    Box(
        modifier
            .clipToBounds()
            .onGloballyPositioned { viewport = it }
            .pointerInput(list) {
                awaitEachGesture {
                    val pass = PointerEventPass.Initial
                    val down = awaitFirstDown(requireUnconsumed = true, pass = pass)
                    val bounds = viewport?.takeIf { it.isAttached } ?: return@awaitEachGesture
                    val tile = handles.entries.firstOrNull { (_, handle) ->
                        handle.isAttached &&
                            bounds.localBoundingBoxOf(handle).contains(down.position)
                    }?.key ?: return@awaitEachGesture

                    var dropped = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent(pass)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed || event.changes.count { it.pressed } > 1) break
                            if (!change.pressed) {
                                if (drag != null) {
                                    change.consume()
                                    dropped = true
                                }
                                break
                            }
                            if (drag == null) {
                                val delta = change.position - down.position
                                if (abs(delta.x) > viewConfiguration.touchSlop &&
                                    abs(delta.x) > abs(delta.y)
                                ) {
                                    break
                                }
                                if (abs(delta.y) <= viewConfiguration.touchSlop) continue
                                val item = list.layoutInfo.visibleItemsInfo.firstOrNull {
                                    it.key == tile.stableId
                                } ?: break
                                // Read the visual row offset, which may still be animating.
                                val handle = handles[tile]?.takeIf { it.isAttached } ?: break
                                val handleTop = bounds.localBoundingBoxOf(
                                    handle,
                                    clipBounds = false
                                ).top
                                val rowTop = handleTop - 4.dp.toPx()
                                fingerY = change.position.y
                                draft = currentLayout
                                drag = SectionDrag(tile, down.position.y - rowTop, item.size)
                            } else {
                                fingerY = change.position.y
                            }
                            change.consume()
                            val moving = drag ?: break
                            moveDraft(moving)
                        }
                    } finally {
                        val result = draft
                        draft = null
                        drag = null
                        if (dropped && result != null) save(result)
                    }
                }
            }
    ) {
        LaunchedEffect(drag) {
            val moving = drag ?: return@LaunchedEffect
            var previous = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val info = list.layoutInfo
                val result = moveDraft(moving) ?: break
                val group = result.groupOf(moving.tile)
                val step = (now - previous).coerceIn(0L, 33_000_000L) / 1_000_000_000f
                val distanceFromEnd = info.viewportEndOffset - fingerY
                val distanceFromStart = fingerY - info.viewportStartOffset
                val direction = when {
                    distanceFromStart < edge && moving.tile != group.first() ->
                        -((edge - distanceFromStart) / edge).coerceIn(0f, 1f)

                    distanceFromEnd < edge && moving.tile != group.last() ->
                        ((edge - distanceFromEnd) / edge).coerceIn(0f, 1f)

                    else -> 0f
                }
                if (direction != 0f) list.scrollBy(direction * maxSpeed * step)
                previous = now
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            userScrollEnabled = drag == null
        ) {
            item("instructions") {
                Text(
                    stringResource(R.string.studio_layout_summary),
                    Modifier.padding(vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            item("pinned-heading") {
                SectionGroupHeading(R.string.studio_layout_home_group)
                if (activeLayout.visible.isEmpty()) {
                    Text(
                        stringResource(R.string.studio_layout_empty),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            items(activeLayout.visible, key = StudioTile::stableId) { tile ->
                val moving = drag?.tile == tile
                EditableSectionCard(
                    tile,
                    pinned = true,
                    actions = activeLayout.actions(tile, save),
                    modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                        .dragPlaceholder(moving),
                    handle = Modifier.onGloballyPositioned { handles[tile] = it },
                    onToggle = { if (drag == null) save(currentLayout.hide(tile)) }
                )
            }
            if (activeLayout.hidden.isNotEmpty()) {
                item("additional-heading") {
                    SectionGroupHeading(R.string.studio_layout_additional)
                }
                items(activeLayout.hidden, key = StudioTile::stableId) { tile ->
                    val moving = drag?.tile == tile
                    EditableSectionCard(
                        tile,
                        pinned = false,
                        actions = activeLayout.actions(tile, save),
                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
                            .dragPlaceholder(moving),
                        handle = Modifier.onGloballyPositioned { handles[tile] = it },
                        onToggle = { if (drag == null) save(currentLayout.show(tile)) }
                    )
                }
            }
            if (activeLayout != StudioLayout.DEFAULT) {
                item("reset") {
                    TextButton(onClick = { if (drag == null) save(StudioLayout.DEFAULT) }) {
                        Text(stringResource(R.string.studio_layout_reset))
                    }
                }
            }
        }
        drag?.let { moving ->
            EditableSectionCard(
                moving.tile,
                pinned = moving.tile in activeLayout.visible,
                actions = emptyList(),
                lifted = true,
                modifier = Modifier.padding(horizontal = 16.dp)
                    .graphicsLayer { translationY = fingerY - moving.grabY }
                    .clearAndSetSemantics { hideFromAccessibility() }
            )
        }
    }
}

private fun StudioLayout.reorder(
    drag: SectionDrag,
    fingerY: Float,
    info: LazyListLayoutInfo
): StudioLayout {
    val group = groupOf(drag.tile)
    val from = group.indexOf(drag.tile)
    val firstIndex = if (drag.tile in visible) 2 else 3 + visible.size
    val center = fingerY - drag.grabY + drag.height / 2f
    val rows = info.visibleItemsInfo.mapNotNull { item ->
        val index = item.index - firstIndex
        val tile = group.getOrNull(index) ?: return@mapNotNull null
        // Ignore the old layout info until the lazy list has applied the previous move.
        if (tile.stableId != item.key) return@mapNotNull null
        DragRow(index, item.offset + item.size / 2f)
    }
    return moveTo(drag.tile, group[dragTarget(from, center, rows)])
}

@Composable
private fun StudioLayout.actions(
    tile: StudioTile,
    save: (StudioLayout) -> Unit
): List<CustomAccessibilityAction> {
    val group = groupOf(tile)
    val index = group.indexOf(tile)
    val name = stringResource(tile.title)
    val up = stringResource(R.string.studio_layout_up, name)
    val down = stringResource(R.string.studio_layout_down, name)
    return buildList {
        if (index > 0) {
            add(
                CustomAccessibilityAction(up) {
                    save(move(tile, -1))
                    true
                }
            )
        }
        if (index < group.lastIndex) {
            add(
                CustomAccessibilityAction(down) {
                    save(move(tile, 1))
                    true
                }
            )
        }
    }
}

private fun Modifier.dragPlaceholder(moving: Boolean): Modifier = if (!moving) {
    this
} else {
    graphicsLayer {
        alpha = 0f
    }.clearAndSetSemantics { hideFromAccessibility() }
}

@Composable
private fun SectionGroupHeading(label: Int) {
    Text(
        stringResource(label),
        Modifier.padding(start = 4.dp, top = 8.dp),
        style = MaterialTheme.typography.titleMedium
    )
}

@Composable
private fun EditableSectionCard(
    tile: StudioTile,
    pinned: Boolean,
    actions: List<CustomAccessibilityAction>,
    modifier: Modifier = Modifier,
    handle: Modifier = Modifier,
    lifted: Boolean = false,
    onToggle: () -> Unit = {}
) {
    val name = stringResource(tile.title)
    val dragLabel = stringResource(R.string.studio_layout_reorder, name)
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (lifted) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        shadowElevation = if (lifted) 6.dp else 0.dp
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(
                min = 60.dp
            ).padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                painterResource(tile.icon),
                contentDescription = null,
                modifier = Modifier.size(24.dp).align(Alignment.CenterVertically),
                tint = MaterialTheme.colorScheme.onSurface
            )
            Text(
                name,
                Modifier.weight(1f).align(Alignment.CenterVertically).padding(start = 9.dp),
                style = MaterialTheme.typography.titleMedium
            )
            val symbol = if (pinned) R.drawable.ic_studio_plus else R.drawable.ic_studio_minus
            val iconTint = if (pinned) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            if (lifted) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(symbol), contentDescription = null, tint = iconTint)
                }
            } else {
                IconToggleButton(checked = pinned, onCheckedChange = { onToggle() }) {
                    Icon(
                        painterResource(symbol),
                        contentDescription = stringResource(
                            if (pinned) {
                                R.string.studio_layout_hide
                            } else {
                                R.string.studio_layout_show
                            },
                            name
                        ),
                        tint = iconTint
                    )
                }
            }
            Box(
                handle.size(48.dp).semantics {
                    contentDescription = dragLabel
                    customActions = actions
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(R.drawable.ic_studio_drag),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
