package com.akirou.amusic

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF0B0B0D)
private val CardBg = Color(0xFF17171A)
private val CardBorder = Color(0xFF2A2A2F)
private val Muted = Color(0xFF8E8E98)
private val Violet = Color(0xFFA67DF3)
private val Blue = Color(0xFF8B62E0)

/**
 * First-run state. [active] = the login / "what do you like" pages are still to be shown (checked once at launch).
 *  - login page: only when signed out and the user has not tapped "Skip for now" before
 *  - taste pages: only until they were finished once (or the user already follows someone)
 */
object OnboardingPref {
    var active by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun needsLogin(ctx: Context): Boolean =
        Auth.currentName() == null && !prefs(ctx).getBoolean("login_skipped", false)

    fun needsPicks(ctx: Context): Boolean =
        !prefs(ctx).getBoolean("onboarded", false) && Cloud.following.isEmpty()

    fun load(ctx: Context) {
        active = needsLogin(ctx) || needsPicks(ctx)
    }

    fun skipLogin(ctx: Context) {
        prefs(ctx).edit().putBoolean("login_skipped", true).apply()
    }

    fun saveGenres(ctx: Context, ids: Set<String>) {
        prefs(ctx).edit().putStringSet("genres", ids.toSet()).apply()
    }

    fun genres(ctx: Context): Set<String> = prefs(ctx).getStringSet("genres", emptySet())?.toSet() ?: emptySet()

    /** Search words of the chosen genres: Home uses them until real artists / plays are known. */
    fun genreTerms(ctx: Context): List<String> {
        val chosen = genres(ctx)
        return Genres.filter { it.id in chosen }.map { it.term }.take(6)
    }

    fun finish(ctx: Context) {
        prefs(ctx).edit().putBoolean("onboarded", true).apply()
        active = false
    }
}

// ---------------------------------------------------------------- data

private data class Genre(val id: String, val emoji: String, val label: String, val term: String)

private val Genres = listOf(
    Genre("pop", "\uD83C\uDFA4", "Pop", "pop"),
    Genre("hiphop", "\uD83C\uDFA7", "Hip-Hop", "hip hop"),
    Genre("bollywood", "\uD83C\uDFAC", "Bollywood", "bollywood"),
    Genre("punjabi", "\uD83E\uDD41", "Punjabi", "punjabi"),
    Genre("kpop", "\uD83D\uDC9C", "K-Pop", "kpop"),
    Genre("lofi", "\u2615", "Lo-fi", "lofi"),
    Genre("rock", "\uD83C\uDFB8", "Rock", "rock"),
    Genre("edm", "\u26A1", "EDM", "edm"),
    Genre("romantic", "\u2764\uFE0F", "Romantic", "romantic"),
    Genre("sad", "\uD83C\uDF27\uFE0F", "Sad", "sad"),
    Genre("indie", "\uD83C\uDF3F", "Indie", "indie"),
    Genre("anime", "\uD83C\uDF38", "Anime / J-Pop", "anime"),
    Genre("classical", "\uD83C\uDFBB", "Classical & Retro", "classical"),
    Genre("devotional", "\uD83D\uDE4F", "Devotional", "devotional"),
    Genre("latin", "\uD83D\uDC83", "Latin", "latin"),
    Genre("rnb", "\uD83C\uDFB9", "R&B", "rnb"),
)

private data class Pick(val name: String, val hindi: Boolean, val genres: Set<String>)

private fun p(name: String, hindi: Boolean, vararg g: String) = Pick(name, hindi, g.toSet())

private val Intl = listOf(
    p("Taylor Swift", false, "pop", "romantic"),
    p("Justin Bieber", false, "pop", "rnb"),
    p("The Weeknd", false, "rnb", "pop"),
    p("BTS", false, "kpop"),
    p("Drake", false, "hiphop", "rnb"),
    p("Ariana Grande", false, "pop", "rnb"),
    p("Billie Eilish", false, "pop", "indie", "sad"),
    p("Dua Lipa", false, "pop", "edm"),
    p("Ed Sheeran", false, "pop", "romantic"),
    p("Post Malone", false, "hiphop", "pop"),
    p("Bad Bunny", false, "latin", "hiphop"),
    p("Olivia Rodrigo", false, "pop", "sad"),
    p("Eminem", false, "hiphop"),
    p("Coldplay", false, "rock", "pop"),
    p("Imagine Dragons", false, "rock"),
    p("Harry Styles", false, "pop", "rock"),
    p("Travis Scott", false, "hiphop"),
    p("Kendrick Lamar", false, "hiphop"),
    p("Bruno Mars", false, "pop", "rnb"),
    p("Blackpink", false, "kpop"),
    p("Stray Kids", false, "kpop"),
    p("YOASOBI", false, "anime", "pop"),
    p("Ado", false, "anime"),
    p("Alan Walker", false, "edm"),
    p("Marshmello", false, "edm"),
    p("Shakira", false, "latin", "pop"),
    p("Karol G", false, "latin"),
    p("Arctic Monkeys", false, "rock", "indie"),
    p("Linkin Park", false, "rock"),
    p("Lana Del Rey", false, "indie", "sad"),
    p("SZA", false, "rnb"),
    p("Joji", false, "lofi", "sad", "rnb"),
    p("Nujabes", false, "lofi"),
)

private val Hindi = listOf(
    p("Arijit Singh", true, "bollywood", "romantic", "sad"),
    p("Anuv Jain", true, "indie", "romantic", "sad"),
    p("Vishal-Shekhar", true, "bollywood"),
    p("Zubeen Garg", true, "bollywood", "romantic"),
    p("A.R. Rahman", true, "bollywood", "classical"),
    p("Sachin-Jigar", true, "bollywood"),
    p("Atif Aslam", true, "bollywood", "romantic", "sad"),
    p("Shreya Ghoshal", true, "bollywood", "romantic", "classical"),
    p("Karan Aujla", true, "punjabi", "hiphop"),
    p("Diljit Dosanjh", true, "punjabi"),
    p("Sidhu Moose Wala", true, "punjabi", "hiphop"),
    p("AP Dhillon", true, "punjabi", "hiphop"),
    p("Badshah", true, "hiphop", "punjabi", "bollywood"),
    p("Yo Yo Honey Singh", true, "hiphop", "punjabi"),
    p("Pritam", true, "bollywood", "romantic"),
    p("Jubin Nautiyal", true, "bollywood", "romantic", "devotional"),
    p("Darshan Raval", true, "bollywood", "romantic"),
    p("Neha Kakkar", true, "bollywood", "punjabi"),
    p("Sonu Nigam", true, "bollywood", "romantic"),
    p("Kishore Kumar", true, "classical", "romantic"),
    p("Mohit Chauhan", true, "bollywood", "indie"),
    p("Prateek Kuhad", true, "indie", "romantic"),
    p("Raftaar", true, "hiphop"),
    p("Divine", true, "hiphop"),
    p("King", true, "pop", "hiphop"),
    p("Sunidhi Chauhan", true, "bollywood"),
    p("Lata Mangeshkar", true, "classical", "romantic"),
    p("Mohammed Rafi", true, "classical", "romantic"),
    p("Jagjit Singh", true, "classical", "sad"),
    p("Kailash Kher", true, "devotional", "bollywood"),
    p("Anuradha Paudwal", true, "devotional"),
    p("Seedhe Maut", true, "hiphop"),
)

/** International and Hindi artists alternating, so "For You" looks mixed like the Spotify page. */
private val Picks: List<Pick> = run {
    val n = maxOf(Intl.size, Hindi.size)
    (0 until n).flatMap { i -> listOfNotNull(Intl.getOrNull(i), Hindi.getOrNull(i)) }
}

private data class Tile(val name: String, val image: String = "", val subs: Long = 0L)

// ---------------------------------------------------------------- flow

/** Login (first page) -> "what do you like" genres -> artists. The followed artists + genres build the Home feed. */
@Composable
fun OnboardingFlow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by rememberSaveable { mutableStateOf(if (OnboardingPref.needsLogin(ctx)) "login" else "genres") }
    var genres by remember { mutableStateOf(OnboardingPref.genres(ctx)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun next() {
        if (OnboardingPref.needsPicks(ctx)) stage = "genres" else OnboardingPref.finish(ctx)
    }

    fun runAuth(block: suspend () -> Unit) {
        scope.launch {
            loading = true
            error = null
            try {
                block()
                AccountPref.set(ctx, Auth.currentName())
                AccountPref.savePhoto(ctx, Auth.photoUrl())
                // a returning user already has follows in the cloud: pull them so the taste pages are skipped
                runCatching { Cloud.pull() }
                next()
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Auth.message(e)
            } finally {
                loading = false
            }
        }
    }

    when (stage) {
        "login" -> LoginScreen(
            loading = loading,
            error = error,
            onLogin = { e, pw ->
                if (e.isBlank() || pw.isBlank()) error = "Enter email and password"
                else runAuth { Auth.emailLogin(e, pw) }
            },
            onSignUp = { e, pw ->
                if (e.isBlank() || pw.isBlank()) error = "Enter email and password"
                else runAuth { Auth.emailSignUp(e, pw) }
            },
            onGoogle = { runAuth { Auth.google(ctx) } },
            onForgot = { e ->
                if (e.isBlank()) {
                    error = "Enter your email above first"
                } else {
                    scope.launch {
                        try {
                            Auth.sendReset(e)
                            error = null
                            Toast.makeText(ctx, "Reset link sent to $e", Toast.LENGTH_LONG).show()
                        } catch (ex: kotlin.coroutines.cancellation.CancellationException) {
                            throw ex
                        } catch (ex: Exception) {
                            error = Auth.message(ex)
                        }
                    }
                }
            },
            // first page of the app: back leaves the app instead of going "back" to nothing
            onBack = { (ctx as? android.app.Activity)?.finish() },
            onSkip = {
                OnboardingPref.skipLogin(ctx)
                error = null
                next()
            },
        )
        "genres" -> GenreStep(initial = genres) {
            genres = it
            OnboardingPref.saveGenres(ctx, it)
            stage = "artists"
        }
        else -> {
            BackHandler { stage = "genres" }
            ArtistStep(genres = genres) { OnboardingPref.finish(ctx) }
        }
    }
}

// ---------------------------------------------------------------- step 2: genres

@Composable
private fun GenreStep(initial: Set<String>, onNext: (Set<String>) -> Unit) {
    var sel by remember { mutableStateOf(initial) }
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(40.dp))
            Text(
                "What do you like\nto listen to?",
                color = Color.White,
                fontSize = 32.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text("Pick a few. We will shape your Home around them.", color = Muted, fontSize = 15.sp)
            Spacer(Modifier.height(24.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 120.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(Genres, key = { it.id }) { g ->
                    val on = g.id in sel
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (on) Violet.copy(alpha = 0.22f) else CardBg)
                            .border(1.5.dp, if (on) Violet else CardBorder, RoundedCornerShape(18.dp))
                            .clickable { sel = if (on) sel - g.id else sel + g.id }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(g.emoji, fontSize = 22.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            g.label,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        PillButton(
            label = if (sel.isEmpty()) "Skip" else "Next",
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp),
            onClick = { onNext(sel) },
        )
    }
}

@Composable
private fun PillButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(54.dp)
            .widthIn(min = 170.dp)
            .clip(RoundedCornerShape(27.dp))
            .background(Brush.horizontalGradient(listOf(Violet, Blue)))
            .clickable(onClick = onClick)
            .padding(horizontal = 36.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
}

// ---------------------------------------------------------------- step 3: artists

@Composable
private fun ArtistStep(genres: Set<String>, onDone: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf<Map<String, ArtistInfo>>(emptyMap()) }
    var hits by remember { mutableStateOf<List<ArtistHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            hits = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(450)
        hits = runCatching { NewPipeResolver.searchArtists(q) }.getOrDefault(emptyList())
        searching = false
    }

    val forYou = remember(genres) {
        val mine = Picks.filter { pk -> pk.genres.any { it in genres } }
        mine + Picks.filter { it !in mine }
    }
    val tiles: List<Tile> = if (query.isNotBlank()) {
        hits.map { Tile(cleanArtist(it.name), it.image, it.subs) }.distinctBy { slug(it.name) }
    } else {
        when (tab) {
            1 -> Picks.filter { !it.hindi }
            2 -> Picks.filter { it.hindi }
            else -> forYou
        }.map { Tile(it.name) }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Spacer(Modifier.height(32.dp))
            Text(
                "Choose artists you like.",
                color = Color.White,
                fontSize = 32.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(18.dp))
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search", color = Muted) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                },
                shape = RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = CardBg,
                    unfocusedContainerColor = CardBg,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Violet,
                    focusedLeadingIconColor = Color.White,
                    unfocusedLeadingIconColor = Color.White,
                    focusedTrailingIconColor = Muted,
                    unfocusedTrailingIconColor = Muted,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            )
            if (query.isBlank()) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("For You", "International", "Hindi").forEachIndexed { i, label ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (tab == i) Violet else CardBg)
                                .clickable { tab = i }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        ) {
                            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(tiles, key = { slug(it.name) }) { t ->
                        ArtistTile(t, selected = slug(t.name) in picked) { info ->
                            val id = slug(t.name)
                            picked = if (id in picked) picked - id else picked + (id to info)
                        }
                    }
                }
                if (tiles.isEmpty() && query.isNotBlank()) {
                    Box(Modifier.fillMaxSize().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
                        if (searching) CircularProgressIndicator(Modifier.size(28.dp), color = Violet, strokeWidth = 2.5.dp)
                        else Text("No artists found", color = Muted, fontSize = 15.sp)
                    }
                }
            }
        }
        PillButton(
            label = if (picked.isEmpty()) "Skip" else "Done (${picked.size})",
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp),
            onClick = {
                picked.values.forEach { a -> if (!Cloud.isFollowing(a.name)) Cloud.toggleFollow(a) }
                onDone()
            },
        )
    }
}

@Composable
private fun ArtistTile(t: Tile, selected: Boolean, onClick: (ArtistInfo) -> Unit) {
    val ctx = LocalContext.current
    var info by remember(t.name) {
        mutableStateOf(ArtistRepo.cached(t.name) ?: if (t.image.isNotBlank()) ArtistInfo(t.name, t.image, t.subs) else null)
    }
    LaunchedEffect(t.name) {
        val cur = info
        if (cur == null || cur.image.isBlank()) {
            ArtistRepo.find(ctx, t.name)?.let { info = it }
        }
    }
    val cur = info
    Column(
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
        ) { onClick(cur ?: ArtistInfo(t.name, t.image, t.subs)) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (selected) Modifier.border(3.dp, Violet, CircleShape).padding(5.dp) else Modifier)
                    .clip(CircleShape)
                    .background(CardBg),
                contentAlignment = Alignment.Center,
            ) {
                if (cur != null && cur.image.isNotBlank()) {
                    AsyncImage(
                        model = cur.image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.Person, null, tint = Muted, modifier = Modifier.size(36.dp))
                }
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Violet),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            t.name,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
