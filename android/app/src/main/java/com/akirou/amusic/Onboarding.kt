package com.akirou.amusic

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private val Ink = Color(0xFF080A11)
private val CardBg = Color(0xFF17181F)
private val Muted = Color(0xFF8E8E98)
private const val MIN_PICKS = 3

/**
 * First-run state. [active] = the login / "what do you like" pages are still to be shown (checked once at launch).
 * The picks are saved in users/{uid}/style/picks.
 */
object OnboardingPref {
    var active by mutableStateOf(false)
        private set

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("amusic", Context.MODE_PRIVATE)

    fun needsLogin(ctx: Context): Boolean =
        Auth.currentName() == null

    fun needsPicks(ctx: Context): Boolean =
        !prefs(ctx).getBoolean("onboarded", false) && Cloud.following.isEmpty()

    fun load(ctx: Context) {
        active = needsLogin(ctx) || needsPicks(ctx)
        flush(ctx)
    }

    private fun styleDoc(uid: String) =
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("style").document("picks")

    // ---- picks are kept on the phone first; sending them to the database is retried quietly until it works

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var syncJob: Job? = null

    private fun uid(): String? = FirebaseAuth.getInstance().currentUser?.uid

    fun draftArtists(ctx: Context): List<ArtistInfo> {
        val p = prefs(ctx)
        if (p.getString("pick_uid", null) != uid()) return emptyList()
        return runCatching {
            val a = JSONArray(p.getString("pick_artists", "[]") ?: "[]")
            (0 until a.length()).map { a.getJSONObject(it) }
                .map { ArtistInfo(it.getString("name"), it.optString("image"), it.optLong("subs")) }
        }.getOrDefault(emptyList())
    }

    fun keepArtists(ctx: Context, list: List<ArtistInfo>, done: Boolean = false) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("name", it.name).put("image", it.image).put("subs", it.subs)) }
        prefs(ctx).edit().putString("pick_artists", a.toString()).putString("pick_uid", uid())
            .putBoolean("artists_done", done).apply()
    }

    fun keepGenres(ctx: Context, ids: Set<String>) {
        prefs(ctx).edit().putStringSet("genres", ids.toSet()).putString("picks_uid", uid()).apply()
    }

    fun hasLocalPicks(ctx: Context): Boolean =
        prefs(ctx).getString("picks_uid", null) == uid() && genres(ctx).isNotEmpty()

    /** Followed artists that may not be on the server yet: a pull must not drop them. */
    fun pendingFollows(ctx: Context): Set<String> {
        val p = prefs(ctx)
        if (p.getString("sync_pending", null) != uid() || !p.getBoolean("artists_done", false)) return emptySet()
        return draftArtists(ctx).map { it.id }.toSet()
    }

    fun saveGenres(ctx: Context, ids: Set<String>) {
        keepGenres(ctx, ids)
        markPending(ctx)
    }

    fun saveArtists(ctx: Context, list: List<ArtistInfo>) {
        keepArtists(ctx, list, done = true)
        markPending(ctx)
    }

    private fun markPending(ctx: Context) {
        val u = uid() ?: return
        prefs(ctx).edit().putString("sync_pending", u).apply()
        flush(ctx)
    }

    private fun pendingData(ctx: Context): Pair<Map<String, Any>, List<ArtistInfo>> {
        val artists = if (prefs(ctx).getBoolean("artists_done", false)) draftArtists(ctx).take(200) else emptyList()
        val data = mutableMapOf<String, Any>()
        val g = genres(ctx).sorted()
        if (g.isNotEmpty()) data["genres"] = g
        if (artists.isNotEmpty()) data["artists"] = artists.map { it.name }
        return data to artists
    }

    /** Sends whatever is still waiting. Silent: waits longer after each failure and also runs again on app start. */
    fun flush(ctx: Context) {
        if (syncJob?.isActive == true) return
        val app = ctx.applicationContext
        syncJob = syncScope.launch {
            var wait = 5_000L
            while (true) {
                val u = uid() ?: break
                if (prefs(app).getString("sync_pending", null) != u) break
                val (data, artists) = pendingData(app)
                if (data.isEmpty()) break
                val sent = try {
                    styleDoc(u).set(data, SetOptions.merge()).await()
                    val following = FirebaseFirestore.getInstance().collection("users").document(u).collection("following")
                    artists.filter { Cloud.isFollowing(it.name) }.forEach { a ->
                        following.document(a.id).set(
                            mapOf(
                                "name" to a.name.take(80), "image" to a.image, "subs" to a.subs,
                                "ts" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
                            ),
                        ).await()
                    }
                    true
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                // something may have changed while sending: only clear when what was sent is still current
                if (sent && pendingData(app).first == data) {
                    prefs(app).edit().remove("sync_pending").apply()
                    break
                }
                delay(wait)
                wait = (wait * 2).coerceAtMost(5 * 60_000L)
            }
        }
    }

    /** Null when the account can be read from the server, otherwise what went wrong. */
    suspend fun reachAccount(): Throwable? {
        val u = uid() ?: return null
        return try {
            withTimeout(12_000) { styleDoc(u).get(Source.SERVER).await() }
            null
        } catch (e: TimeoutCancellationException) {
            e
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
    }

    /** After login: the account's saved picks win. [legacy] = genres saved on the user document by older builds. */
    suspend fun syncStyle(ctx: Context, uid: String, legacy: List<String>) {
        // newer picks are still waiting on this phone: don't replace them with the older server copy
        if (prefs(ctx).getString("sync_pending", null) == uid) {
            flush(ctx)
            return
        }
        val doc = runCatching { styleDoc(uid).get().await() }.getOrNull()
        val saved = (doc?.get("genres") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val remote = saved.ifEmpty { legacy }
        if (remote.isEmpty()) {
            genres(ctx).takeIf { it.isNotEmpty() }?.let { saveGenres(ctx, it) }
            return
        }
        val done = legacy.isNotEmpty() || !(doc?.get("artists") as? List<*>).isNullOrEmpty()
        val edit = prefs(ctx).edit().putStringSet("genres", remote.toSet())
        if (done) edit.putBoolean("onboarded", true)
        edit.apply()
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

private class Genre(val id: String, val term: String, val card: Mood)

private fun g(id: String, icon: ImageVector, label: String, blurb: String, term: String, color: Long) = Genre(
    id, term,
    Mood("g_$id", icon, label, blurb, "$term songs", "new $term songs", Color(color), Color(0xFF15151C)),
)

private val Genres = listOf(
    g("pop", Icons.Rounded.Mic, "Pop", "Big hooks", "pop", 0xFFB0487A),
    g("hiphop", Icons.Rounded.Headphones, "Hip-Hop", "Bars and beats", "hip hop", 0xFF7A52B5),
    g("bollywood", Icons.Rounded.Movie, "Bollywood", "Film hits", "bollywood", 0xFFC2622F),
    g("punjabi", Icons.Rounded.Celebration, "Punjabi", "Full energy", "punjabi", 0xFFB58A2F),
    g("kpop", Icons.Rounded.AutoAwesome, "K-Pop", "From Seoul", "kpop", 0xFF8A4FC2),
    g("lofi", Icons.Rounded.Coffee, "Lo-fi", "Slow and easy", "lofi", 0xFF6B7A52),
    g("rock", Icons.Rounded.Bolt, "Rock", "Loud guitars", "rock", 0xFFA83C3C),
    g("edm", Icons.Rounded.GraphicEq, "EDM", "Drop the beat", "edm", 0xFF2F86B5),
    g("romantic", Icons.Rounded.Favorite, "Romantic", "For the heart", "romantic", 0xFFB0405A),
    g("sad", Icons.Rounded.Cloud, "Sad", "Feel it out", "sad", 0xFF5B6896),
    g("indie", Icons.Rounded.Spa, "Indie", "Fresh voices", "indie", 0xFF2F7A63),
    g("anime", Icons.Rounded.TheaterComedy, "J-Pop", "Anime themes", "anime", 0xFFC25A80),
    g("classical", Icons.Rounded.Piano, "Classical", "Timeless", "classical", 0xFF8A6A45),
    g("devotional", Icons.Rounded.SelfImprovement, "Devotional", "Peace of mind", "devotional", 0xFFC27A2F),
    g("latin", Icons.Rounded.Whatshot, "Latin", "Dance floor", "latin", 0xFFB5452F),
    g("rnb", Icons.Rounded.Album, "R&B", "Smooth soul", "rnb", 0xFF4F5AB5),
    g("assamese", Icons.Rounded.Waves, "Assamese", "Songs of Assam", "assamese", 0xFF2F8A7A),
    g("bengali", Icons.Rounded.LibraryMusic, "Bengali", "Sweet melodies", "bengali", 0xFF9A4A62),
    g("tamil", Icons.Rounded.MusicNote, "Tamil", "Kollywood", "tamil", 0xFF3F7AA8),
    g("telugu", Icons.Rounded.Speaker, "Telugu", "Tollywood", "telugu", 0xFF5A8A3F),
    g("bhojpuri", Icons.Rounded.Radio, "Bhojpuri", "Desi beats", "bhojpuri", 0xFFA86A2F),
    g("haryanvi", Icons.Rounded.Equalizer, "Haryanvi", "Desi swag", "haryanvi", 0xFF7A8A2F),
    g("ghazal", Icons.Rounded.NightsStay, "Ghazal", "Poetry in song", "ghazal", 0xFF5F4A8A),
    g("party", Icons.Rounded.Nightlife, "Party", "Turn it up", "party", 0xFF9A3FA8),
    g("phonk", Icons.Rounded.Speed, "Phonk", "Drift mode", "phonk", 0xFF6A2F4A),
    g("metal", Icons.Rounded.LocalFireDepartment, "Metal", "Heavy", "metal", 0xFF5A5A66),
    g("jazz", Icons.Rounded.LocalBar, "Jazz", "Late night", "jazz", 0xFF8A5A2F),
    g("afro", Icons.Rounded.Public, "Afrobeats", "Feel the groove", "afrobeats", 0xFF2F8A52),
    g("country", Icons.Rounded.Landscape, "Country", "Open road", "country", 0xFF8A7A3F),
    g("instrumental", Icons.Rounded.Queue, "Instrumental", "No words", "instrumental", 0xFF3F6A8A),
)

private data class Pick(val name: String, val hindi: Boolean, val genres: Set<String>)

private fun p(name: String, hindi: Boolean, vararg g: String) = Pick(name, hindi, g.toSet())

private val Intl = listOf(
    p("Taylor Swift", false, "pop", "romantic"), p("Justin Bieber", false, "pop", "rnb"),
    p("The Weeknd", false, "rnb", "pop"), p("BTS", false, "kpop"), p("Drake", false, "hiphop", "rnb"),
    p("Ariana Grande", false, "pop", "rnb"), p("Billie Eilish", false, "pop", "indie", "sad"),
    p("Dua Lipa", false, "pop", "edm", "party"), p("Ed Sheeran", false, "pop", "romantic"),
    p("Post Malone", false, "hiphop", "pop"), p("Bad Bunny", false, "latin", "hiphop"),
    p("Olivia Rodrigo", false, "pop", "sad"), p("Eminem", false, "hiphop"), p("Coldplay", false, "rock", "pop"),
    p("Imagine Dragons", false, "rock"), p("Harry Styles", false, "pop", "rock"), p("Travis Scott", false, "hiphop"),
    p("Kendrick Lamar", false, "hiphop"), p("Bruno Mars", false, "pop", "rnb"), p("Blackpink", false, "kpop"),
    p("Stray Kids", false, "kpop"), p("YOASOBI", false, "anime", "pop"), p("Ado", false, "anime"),
    p("Alan Walker", false, "edm"), p("Marshmello", false, "edm"), p("Shakira", false, "latin", "pop"),
    p("Karol G", false, "latin"), p("Arctic Monkeys", false, "rock", "indie"), p("Linkin Park", false, "rock", "metal"),
    p("Lana Del Rey", false, "indie", "sad"), p("SZA", false, "rnb"), p("Joji", false, "lofi", "sad", "rnb"),
    p("Nujabes", false, "lofi", "instrumental", "jazz"), p("Metallica", false, "metal"), p("Burna Boy", false, "afro"),
    p("Luke Combs", false, "country"), p("Kordhell", false, "phonk"),
)

private val Hindi = listOf(
    p("Arijit Singh", true, "bollywood", "romantic", "sad"), p("Anuv Jain", true, "indie", "romantic", "sad"),
    p("Vishal-Shekhar", true, "bollywood"), p("Zubeen Garg", true, "assamese", "bollywood"),
    p("A.R. Rahman", true, "bollywood", "classical", "tamil"), p("Sachin-Jigar", true, "bollywood"),
    p("Atif Aslam", true, "bollywood", "romantic", "sad"), p("Shreya Ghoshal", true, "bollywood", "romantic", "bengali"),
    p("Karan Aujla", true, "punjabi", "hiphop"), p("Diljit Dosanjh", true, "punjabi"),
    p("Sidhu Moose Wala", true, "punjabi", "hiphop"), p("AP Dhillon", true, "punjabi", "hiphop"),
    p("Badshah", true, "hiphop", "punjabi", "party"), p("Yo Yo Honey Singh", true, "hiphop", "punjabi", "party"),
    p("Pritam", true, "bollywood", "romantic"), p("Jubin Nautiyal", true, "bollywood", "romantic", "devotional"),
    p("Darshan Raval", true, "bollywood", "romantic"), p("Neha Kakkar", true, "bollywood", "punjabi"),
    p("Sonu Nigam", true, "bollywood", "romantic"), p("Kishore Kumar", true, "classical", "romantic"),
    p("Mohit Chauhan", true, "bollywood", "indie"), p("Prateek Kuhad", true, "indie", "romantic"),
    p("Raftaar", true, "hiphop"), p("Divine", true, "hiphop"), p("King", true, "pop", "hiphop"),
    p("Sunidhi Chauhan", true, "bollywood"), p("Lata Mangeshkar", true, "classical", "romantic"),
    p("Mohammed Rafi", true, "classical", "romantic"), p("Jagjit Singh", true, "ghazal", "sad"),
    p("Kailash Kher", true, "devotional", "bollywood"), p("Anuradha Paudwal", true, "devotional"),
    p("Seedhe Maut", true, "hiphop"), p("Anirudh Ravichander", true, "tamil", "telugu"), p("Sid Sriram", true, "telugu", "tamil"),
    p("Pawan Singh", true, "bhojpuri"), p("Gulzaar Chhaniwala", true, "haryanvi"), p("Anupam Roy", true, "bengali"),
)

/** International and Indian artists alternating, so "For You" looks mixed. */
private val Picks: List<Pick> = run {
    val n = maxOf(Intl.size, Hindi.size)
    (0 until n).flatMap { i -> listOfNotNull(Intl.getOrNull(i), Hindi.getOrNull(i)) }
}

private fun forYou(genres: Set<String>): List<Pick> {
    val mine = Picks.filter { pk -> pk.genres.any { it in genres } }
    return mine + Picks.filter { it !in mine }
}

private data class Tile(val name: String, val image: String = "", val subs: Long = 0L)

/** Artist circles are about 110dp wide: ask Google for that size, not the 512px one. */
private fun thumb(url: String): String =
    if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) url.replace(Regex("=(s|w)\\d+.*$"), "=s288-c") else url

// ---------------------------------------------------------------- flow

/** Login -> genres -> artists -> loading. */
@Composable
fun OnboardingFlow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by rememberSaveable { mutableStateOf(if (OnboardingPref.needsLogin(ctx)) "login" else "sync") }
    var genres by remember { mutableStateOf(OnboardingPref.genres(ctx)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun runAuth(block: suspend () -> Unit) {
        scope.launch {
            loading = true
            error = null
            try {
                block()
                AccountPref.set(ctx, Auth.currentName())
                AccountPref.savePhoto(ctx, Auth.photoUrl())
                AccountList.remember(ctx)
                // a returning user already has picks in the cloud: the sync page pulls them first
                stage = "sync"
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = Auth.message(e)
            } finally {
                loading = false
            }
        }
    }

    // start on the first genre covers right away (also while the login page is up)
    LaunchedEffect(Unit) {
        Genres.take(12).forEach { g -> launch { MoodCovers.ensure(ctx, g.card) } }
    }

    AnimatedContent(
        stage,
        modifier = Modifier.fillMaxSize().background(Ink),
        transitionSpec = {
            (fadeIn(tween(550, delayMillis = 150)) + slideInHorizontally(tween(550, delayMillis = 150)) { it / 6 }) togetherWith
                fadeOut(tween(300))
        },
        label = "onboarding",
    ) { s ->
        when (s) {
            "login" -> LoginScreen(
                loading = loading,
                error = error,
                onCode = { e, c -> runAuth { Auth.codeLogin(e, c) } },
                onGoogle = { runAuth { Auth.google(ctx) } },
                onBack = { (ctx as? android.app.Activity)?.finish() },
                firstLaunch = true,
            )
            "sync" -> SyncStep {
                genres = OnboardingPref.genres(ctx)
                if (OnboardingPref.needsPicks(ctx)) stage = "genres" else OnboardingPref.finish(ctx)
            }
            "genres" -> GenreStep(initial = genres) {
                genres = it
                OnboardingPref.saveGenres(ctx, it)
                stage = "artists"
            }
            "artists" -> {
                BackHandler { stage = "genres" }
                ArtistStep(genres = genres) { picked ->
                    picked.forEach { a -> if (!Cloud.isFollowing(a.name)) Cloud.toggleFollow(a) }
                    OnboardingPref.saveArtists(ctx, picked)
                    stage = "building"
                }
            }
            else -> BuildingStep { OnboardingPref.finish(ctx) }
        }
    }
}

// ---------------------------------------------------------------- account sync

@Composable
private fun SyncStep(onReady: () -> Unit) {
    val ctx = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(attempt) {
        failure = null
        // picks already on this phone: carry on even offline, they are sent later
        val problem = if (OnboardingPref.hasLocalPicks(ctx)) null else OnboardingPref.reachAccount()
        if (problem == null) {
            runCatching { Cloud.pull() }
            onReady()
        } else {
            failure = problem
        }
    }
    Box(Modifier.fillMaxSize().background(Ink), contentAlignment = Alignment.Center) {
        val f = failure
        if (f != null) {
            ErrorScreen(f) { attempt++ }
        } else {
            DotsLoader(color = Color.White)
        }
    }
}

// ---------------------------------------------------------------- genres

@Composable
private fun Header(title: String, sub: String) {
    Column(Modifier.padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(32.dp))
        Text(title, color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(sub, color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(18.dp))
    }
}

/** Bottom button: stays off until [MIN_PICKS] are chosen. */
@Composable
private fun BottomBar(count: Int, modifier: Modifier, onClick: () -> Unit) {
    val ready = count >= MIN_PICKS
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Ink))
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 16.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(27.dp))
                .background(if (ready) Color.White else Color(0xFF28282F))
                .clickable(enabled = ready, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (ready) "Continue" else "Choose ${MIN_PICKS - count} more",
                color = if (ready) Color.Black else Muted,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun GenreStep(initial: Set<String>, onNext: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    var sel by remember { mutableStateOf(initial) }
    // look up the artist pictures while the person is still here, so the next page opens filled
    LaunchedEffect(sel.size >= MIN_PICKS) {
        if (sel.size >= MIN_PICKS) forYou(sel).take(18).forEach { pk -> launch { ArtistRepo.find(ctx, pk.name) } }
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Header("What do you like to listen to?", "Choose at least $MIN_PICKS.")
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 130.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(Genres, key = { it.id }) { genre ->
                    val on = genre.id in sel
                    fun toggle() {
                        sel = if (on) sel - genre.id else sel + genre.id
                        OnboardingPref.keepGenres(ctx, sel)
                    }
                    Box {
                        MoodTile(genre.card, Modifier.fillMaxWidth(), rotate = false) { toggle() }
                        if (on) {
                            Box(Modifier.matchParentSize().border(2.5.dp, Color.White, RoundedCornerShape(18.dp)))
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape).background(Color.White),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Check, "Chosen", tint = Color.Black, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
        BottomBar(sel.size, Modifier.align(Alignment.BottomCenter)) { onNext(sel) }
    }
}

// ---------------------------------------------------------------- artists

@Composable
private fun ArtistStep(genres: Set<String>, onDone: (List<ArtistInfo>) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val ctx = LocalContext.current
    var picked by remember { mutableStateOf(OnboardingPref.draftArtists(ctx).associateBy { slug(it.name) }) }
    var hits by remember { mutableStateOf<List<ArtistHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(query, attempt) {
        val q = query.trim()
        failure = null
        if (q.length < 2) {
            hits = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(450)
        hits = try {
            NewPipeResolver.searchArtists(q)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = e
            emptyList()
        }
        searching = false
    }

    val mine = remember(genres) { forYou(genres) }
    val tiles: List<Tile> = if (query.isNotBlank()) {
        hits.map { Tile(cleanArtist(it.name), it.image, it.subs) }.distinctBy { slug(it.name) }
    } else {
        when (tab) {
            1 -> Picks.filter { !it.hindi }
            2 -> Picks.filter { it.hindi }
            else -> mine
        }.map { Tile(it.name) }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        // only the list moves up for the keyboard: the button stays at the bottom of the screen
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Header("Pick your artists", "Follow at least $MIN_PICKS to build your feed.")
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                decorationBox = { field ->
                    Row(
                        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(50)).background(CardBg)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = Muted, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Search artists", color = Muted, fontSize = 14.sp)
                            field()
                        }
                        if (query.isNotEmpty()) {
                            Icon(
                                Icons.Rounded.Close, "Clear", tint = Muted,
                                modifier = Modifier.clip(CircleShape).clickable { query = "" }.padding(4.dp).size(18.dp),
                            )
                        }
                    }
                },
            )
            if (query.isBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("For You", "International", "Indian").forEachIndexed { i, label ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (tab == i) Color.White else CardBg)
                                .clickable { tab = i }
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                        ) {
                            Text(label, color = if (tab == i) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 130.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(tiles, key = { slug(it.name) }) { t ->
                        ArtistTile(t, selected = slug(t.name) in picked) { info ->
                            val id = slug(t.name)
                            picked = if (id in picked) picked - id else picked + (id to info)
                            OnboardingPref.keepArtists(ctx, picked.values.toList())
                        }
                    }
                }
                // artists fade out under the chips instead of being cut by a hard edge
                Box(Modifier.fillMaxWidth().height(32.dp).background(Brush.verticalGradient(listOf(Ink, Color.Transparent))))
                if (tiles.isEmpty() && query.isNotBlank()) {
                    val f = failure
                    if (searching) SearchSkeleton()
                    else if (f != null) ErrorScreen(f) { attempt++ }
                    else Box(Modifier.fillMaxSize().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
                        Text("No artists found", color = Muted, fontSize = 15.sp)
                    }
                }
            }
        }
        BottomBar(picked.size, Modifier.align(Alignment.BottomCenter)) { onDone(picked.values.toList()) }
    }
}

/** Placeholder artists that gently pulse while a search is running. */
@Composable
private fun SearchSkeleton() {
    val pulse = rememberInfiniteTransition(label = "skeleton")
    val a by pulse.animateFloat(0.45f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "alpha")
    val tone = CardBg.copy(alpha = a)
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        repeat(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(3) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(tone))
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.width(64.dp).height(11.dp).clip(RoundedCornerShape(50)).background(tone))
                    }
                }
            }
        }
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
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .then(if (selected) Modifier.border(2.5.dp, Color.White, CircleShape).padding(5.dp) else Modifier)
                .clip(CircleShape)
                .background(CardBg),
            contentAlignment = Alignment.Center,
        ) {
            Text(t.name.take(1).uppercase(), color = Muted, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (cur != null && cur.image.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(ctx).data(thumb(cur.image)).crossfade(300).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (selected) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, "Chosen", tint = Color.White, modifier = Modifier.size(34.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            t.name,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.8f),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- loading

@Composable
private fun BuildingStep(onDone: () -> Unit) {
    val lines = listOf("Saving your taste", "Finding songs you'll love", "Making your feed")
    var line by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        repeat(lines.size) {
            line = it
            delay(1300)
        }
        onDone()
    }
    BackHandler {}
    val wave = rememberInfiniteTransition(label = "wave")
    Column(
        Modifier.fillMaxSize().background(Ink),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(Modifier.height(56.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(5) { i ->
                val h by wave.animateFloat(
                    0.25f, 1f,
                    infiniteRepeatable(tween(420 + i * 90), RepeatMode.Reverse),
                    label = "bar$i",
                )
                Box(Modifier.width(7.dp).fillMaxHeight(h).clip(RoundedCornerShape(4.dp)).background(Color.White))
            }
        }
        Spacer(Modifier.height(28.dp))
        Text("Hang tight", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        AnimatedContent(line, transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(200)) }, label = "line") {
            Text(lines[it], color = Muted, fontSize = 14.sp)
        }
    }
}
