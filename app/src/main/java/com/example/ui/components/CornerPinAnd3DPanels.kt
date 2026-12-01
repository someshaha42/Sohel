package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioStyleTheme
import kotlin.math.abs

@Composable
fun CornerPinToolPanel(
    canUndo: Boolean,
    isAddPointMode: Boolean = false,
    puppetPinCount: Int = 0,
    onToggleAddPointMode: () -> Unit = {},
    onClearPuppetPins: () -> Unit = {},
    onUndo: () -> Unit,
    onConfirm: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Corner Pin",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (isAddPointMode) {
                    "Tap layer to pin ($puppetPinCount)"
                } else {
                    "Drag corners or Add Point"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = isAddPointMode,
                onClick = onToggleAddPointMode,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.AddLocationAlt,
                        contentDescription = "Add Point",
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Add Point", fontWeight = FontWeight.SemiBold) },
                modifier = Modifier.testTag("corner_pin_add_point_toggle")
            )

            if (puppetPinCount > 0) {
                OutlinedButton(
                    onClick = onClearPuppetPins,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("corner_pin_clear_pins_button")
                ) {
                    Icon(Icons.Rounded.Clear, contentDescription = "Clear Pins", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear ($puppetPinCount)")
                }
            }

            OutlinedButton(
                onClick = onUndo,
                enabled = canUndo,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("corner_pin_undo_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = "Undo Corner Pin",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Undo", fontWeight = FontWeight.SemiBold)
            }

            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MinimalistRoyalBlue,
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("corner_pin_confirm_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Confirm Corner Pin",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Confirm", fontWeight = FontWeight.Bold)
            }
        }
    }
}



@Composable
fun DrawerDragCloseHandle(
    onDragDeltaY: (Float) -> Unit,
    onDragFinish: () -> Unit,
    pillColor: Color = StudioStyleTheme.colors.glassBorderHighlight,
    modifier: Modifier = Modifier
) {
    val liveOnDragDeltaY by rememberUpdatedState(onDragDeltaY)
    val liveOnDragFinish by rememberUpdatedState(onDragFinish)
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(30.dp)
            .onGloballyPositioned { handleCoords = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val activeId = down.id
                    fun toRootY(localPos: androidx.compose.ui.geometry.Offset): Float {
                        val c = handleCoords
                        return if (c != null && c.isAttached) c.localToRoot(localPos).y else localPos.y
                    }
                    val startRootY = toRootY(down.position)
                    var lastRootY = startRootY
                    var pastSlop = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == activeId } ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) break
                            val curRootY = toRootY(change.position)
                            val deltaY = curRootY - lastRootY
                            lastRootY = curRootY
                            if (!pastSlop) {
                                val totalDy = curRootY - startRootY
                                if (abs(totalDy) >= viewConfiguration.touchSlop * 0.5f) {
                                    pastSlop = true
                                    change.consume()
                                    liveOnDragDeltaY(totalDy)
                                }
                            } else if (deltaY != 0f) {
                                change.consume()
                                liveOnDragDeltaY(deltaY)
                            }
                        }
                    } finally {
                        liveOnDragFinish()
                    }
                }
            }
            .testTag("tool_drawer_drag_close_handle"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(pillColor)
        )
    }
}

