package com.akirou.amusic

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * Touch feedback, four kinds, each for a different kind of control:
 *
 *   PressScale   cards, tiles, covers, pills: shrinks a little while held and bounces back (the app default)
 *   PressDim     text links / lyric lines: fades while held
 *   PressPop     icon buttons and play buttons: shrinks more, bounces, plus a light haptic tick on release
 *   PressRipple  list rows, menu items, wide tiles, tabs: the Material ripple, bounded to the (clipped) shape
 *
 * Use the rippleClickable / dimClickable / popClickable helpers below; a plain clickable gets PressScale.
 */

private enum class Kind { Scale, Dim, Pop }

private class PressIndication(
    private val kind: Kind,
    private val depth: Float,
    private val haptic: Boolean,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressNode(interactionSource, kind, depth, haptic)

    override fun hashCode(): Int = (kind.hashCode() * 31 + depth.hashCode()) * 31 + if (haptic) 1 else 0

    override fun equals(other: Any?): Boolean =
        other is PressIndication && other.kind == kind && other.depth == depth && other.haptic == haptic
}

private class PressNode(
    private val source: InteractionSource,
    private val kind: Kind,
    private val depth: Float,
    private val haptic: Boolean,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val p = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> p.animateTo(1f, tween(80)) { invalidateDraw() }
                    is PressInteraction.Release -> {
                        if (haptic) {
                            runCatching {
                                currentValueOf(LocalHapticFeedback).performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        p.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)) { invalidateDraw() }
                    }
                    is PressInteraction.Cancel -> p.animateTo(0f, tween(120)) { invalidateDraw() }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val v = p.value
        if (kind == Kind.Dim) {
            val a = (1f - (1f - depth) * v.coerceIn(0f, 1f)).coerceIn(0f, 1f)
            if (a >= 0.999f) {
                drawContent()
            } else {
                drawIntoCanvas { c ->
                    c.saveLayer(Rect(0f, 0f, size.width, size.height), Paint().apply { alpha = a })
                    drawContent()
                    c.restore()
                }
            }
        } else {
            val s = 1f - (1f - depth) * v
            if (s == 1f) {
                drawContent()
            } else {
                scale(s, s, center) { this@draw.drawContent() }
            }
        }
    }
}

val PressScale: Indication = PressIndication(Kind.Scale, 0.96f, false)
val PressDim: Indication = PressIndication(Kind.Dim, 0.55f, false)
val PressPop: Indication = PressIndication(Kind.Pop, 0.82f, true)
val PressRipple: Indication = ripple()

private fun Modifier.clickableWith(indication: Indication?, enabled: Boolean, onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = indication,
        enabled = enabled,
        onClick = onClick,
    )
}

/** Rows, list/menu items, wide tiles, tabs. */
fun Modifier.rippleClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = clickableWith(PressRipple, enabled, onClick)

/** Text links and other bare labels. */
fun Modifier.dimClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = clickableWith(PressDim, enabled, onClick)

/** No touch feedback at all (profile picture). */
fun Modifier.plainClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        onClick = onClick,
    )
}

/** Round icon / play buttons. */
fun Modifier.popClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = clickableWith(PressPop, enabled, onClick)

/** Tappable with no press effect at all (the profile picture on Home). */
fun Modifier.plainClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier = clickableWith(null, enabled, onClick)

/** Same as the Material IconButton, but with the "pop" feedback instead of a ripple. */
@Composable
fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .clip(CircleShape)
            .background(if (enabled) colors.containerColor else colors.disabledContainerColor)
            .clickable(
                interactionSource = source,
                indication = PressPop,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides (if (enabled) colors.contentColor else colors.disabledContentColor),
            content = content,
        )
    }
}
