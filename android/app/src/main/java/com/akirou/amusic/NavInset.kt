package com.akirou.amusic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Calendar

/** Height of the floating bottom nav (bar + gap + system nav bar). Scrolling pages add it to their bottom padding. */
val LocalNavInset = compositionLocalOf { 0.dp }

/**
 * The day-of-week banner the user added: res/drawable-nodpi/hero_1 (Sunday) ... hero_7 (Saturday), 16:9.
 * If today's picture is missing the next one that exists is used; 0 = none added.
 */
@Composable
fun rememberHeroRes(): Int {
    val ctx = LocalContext.current
    return remember {
        val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) // 1 = Sunday
        var found = 0
        for (i in 0..6) {
            val n = (dow - 1 + i) % 7 + 1
            val id = ctx.resources.getIdentifier("hero_$n", "drawable", ctx.packageName)
            if (id != 0) {
                found = id
                break
            }
        }
        found
    }
}
