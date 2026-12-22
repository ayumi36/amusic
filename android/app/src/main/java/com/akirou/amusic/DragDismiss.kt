package com.akirou.amusic

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt

/**
 * Lets the content be dragged down to close it (like a bottom sheet). The drag starts once the content
 * inside is scrolled to the top; a long drag or a fast flick down calls [onDismiss], anything less springs back.
 */
@Composable
fun DragToDismiss(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val drag = remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(1) }
    val dismiss by rememberUpdatedState(onDismiss)

    val connection = remember {
        object : NestedScrollConnection {
            // dragging back up: first undo the drag, then let the content scroll
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || drag.floatValue <= 0f || available.y >= 0f) return Offset.Zero
                val take = maxOf(available.y, -drag.floatValue)
                drag.floatValue += take
                return Offset(0f, take)
            }

            // content already at the top and the finger keeps going down: move the whole screen
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                drag.floatValue += available.y
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag.floatValue <= 0f) return Velocity.Zero
                val close = drag.floatValue > height * 0.22f || available.y > 1500f
                if (close) {
                    dismiss() // the screen's exit animation carries on from where the finger left it
                } else {
                    animate(drag.floatValue, 0f, animationSpec = spring(stiffness = 400f)) { v, _ -> drag.floatValue = v }
                }
                return available
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { height = it.height }
            .nestedScroll(connection)
            .offset { IntOffset(0, drag.floatValue.roundToInt()) },
    ) {
        content()
    }
}
