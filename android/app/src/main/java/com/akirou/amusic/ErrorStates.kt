package com.akirou.amusic

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val ErrorRed = Color(0xFFFF6B7A)

private class Problem(val title: String, val problem: String, val fix: String)

/** Turns an exception into words: what broke and what the person can do about it. */
private fun diagnose(e: Throwable): Problem {
    val chain = generateSequence(e) { it.cause }.take(6).toList()
    val code = chain.filterIsInstance<com.google.firebase.firestore.FirebaseFirestoreException>().firstOrNull()?.code?.name
    return when {
        code == "PERMISSION_DENIED" || code == "UNAUTHENTICATED" ->
            Problem("Account refused", "The server didn't accept your sign-in.", "Close the app fully, open it again, then tap Try again.")
        chain.any { it is java.net.UnknownHostException || it is java.net.ConnectException } ->
            Problem("No internet", "Your phone couldn't reach the server.", "Turn on Wi-Fi or mobile data, then tap Try again.")
        chain.any { it is java.net.SocketTimeoutException || it is kotlinx.coroutines.TimeoutCancellationException } ->
            Problem("Slow connection", "The server took too long to answer.", "Move to a better signal or switch network, then tap Try again.")
        code == "UNAVAILABLE" || chain.any { it is java.io.IOException } ->
            Problem("Connection problem", "The connection failed or the server is unavailable.", "Check your internet, wait a moment, then tap Try again.")
        else ->
            Problem("Something broke", "Unexpected error (${e.javaClass.simpleName}).", "Tap Try again. If it keeps happening, update the app or report this error name.")
    }
}

/** Full-area problem state with a Retry button. */
@Composable
internal fun ErrorScreen(error: Throwable, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    val p = diagnose(error)
    Column(
        modifier.fillMaxSize().padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(Color(0xFF17181F)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.CloudOff, null, tint = Color.White, modifier = Modifier.size(38.dp)) }
        Spacer(Modifier.height(22.dp))
        Text(p.title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("Problem: ${p.problem}", color = Color(0xFF8E8E98), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text("Fix: ${p.fix}", color = Color.White.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.White)
                .clickable(onClick = onRetry)
                .padding(horizontal = 34.dp, vertical = 12.dp),
        ) { Text("Try again", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
}

/** Small red message that sits right under the input it belongs to. */
@Composable
internal fun InlineError(message: String?) {
    if (message.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = ErrorRed, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(message, color = ErrorRed, fontSize = 13.sp)
    }
}
