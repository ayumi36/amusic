package com.akirou.amusic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Height of the floating bottom nav (bar + gap + system nav bar). Scrolling pages add it to their bottom padding. */
val LocalNavInset = compositionLocalOf { 0.dp }

/**
 * The header gradient picture: res/drawable-nodpi/gradient.webp (about 6:5, 1080x900; runs from the very top of the
 * screen, under the status bar, down to just below the Daily Mix card).
 * 0 = not added yet: the header then draws its code gradient instead.
 */
@Composable
fun rememberHeroRes(): Int {
    val ctx = LocalContext.current
    return remember { ctx.resources.getIdentifier("gradient", "drawable", ctx.packageName) }
}
