package com.akirou.amusic

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject

/** An account used on this phone. Only what the list shows: never a password or a token. */
data class SavedAccount(val email: String, val name: String, val photo: String, val method: String)

/** Kept in its own prefs file, so wiping one account's data does not forget the others. */
object AccountList {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic_accounts", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<SavedAccount> = runCatching {
        val a = JSONArray(prefs(ctx).getString("list", "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            SavedAccount(o.getString("e"), o.optString("n"), o.optString("p"), o.optString("m"))
        }
    }.getOrDefault(emptyList())

    /** Adds or refreshes the signed-in account. */
    fun remember(ctx: Context) {
        val email = Auth.email()?.takeIf { it.isNotBlank() } ?: return
        val me = SavedAccount(email, Auth.currentName().orEmpty(), Auth.photoUrl().orEmpty(), Auth.signInMethod())
        val a = JSONArray()
        (all(ctx).filterNot { it.email == email } + me).forEach {
            a.put(JSONObject().put("e", it.email).put("n", it.name).put("p", it.photo).put("m", it.method))
        }
        prefs(ctx).edit().putString("list", a.toString()).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(onClose: () -> Unit, onPick: (SavedAccount) -> Unit, onAdd: () -> Unit) {
    val ctx = LocalContext.current
    val current = Auth.email()
    val accounts = remember(current) {
        AccountList.remember(ctx)
        AccountList.all(ctx).sortedByDescending { it.email == current }
    }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Color(0xFF16161A), contentColor = Color.White) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Text("Accounts", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            accounts.forEach { acc ->
                val active = acc.email == current
                Row(
                    Modifier.fillMaxWidth().clickable { if (active) onClose() else onPick(acc) }.padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                        Text(acc.name.ifBlank { acc.email }.take(1).uppercase(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        val dp = Auth.dpUrl(acc.photo, 144)
                        if (dp != null) AsyncImage(model = dp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(acc.name.ifBlank { acc.email }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(acc.email, fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (active) Icon(Icons.Rounded.Check, "Current account", tint = Accent)
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Icon(Icons.Rounded.Add, null)
                Text("Add account")
            }
        }
    }
}
