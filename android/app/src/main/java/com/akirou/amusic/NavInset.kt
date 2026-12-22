package com.akirou.amusic

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.dp

/** Height of the floating bottom nav (bar + gap + system nav bar). Scrolling pages add it to their bottom padding. */
val LocalNavInset = compositionLocalOf { 0.dp }
