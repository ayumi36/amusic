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

/** Full-area problem state with a Retry button. */
@Composable
internal fun ErrorScreen(title: String, message: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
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
        Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, color = Color(0xFF8E8E98), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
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
