package com.akirou.amusic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import java.util.Calendar

// ---------------------------------------------------------------- Shell

/** Gives every page the height of the floating nav, then shows the shell. */
@Composable
fun Shell(vm: AppVm) {
    var navInset by remember { mutableStateOf(0.dp) }
    androidx.compose.runtime.CompositionLocalProvider(LocalNavInset provides navInset) {
        ShellBody(vm) { navInset = it }
    }
}

@Composable
private fun ShellBody(vm: AppVm, onNavInset: (androidx.compose.ui.unit.Dp) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showFavs by rememberSaveable { mutableStateOf(false) }
    var showDevice by rememberSaveable { mutableStateOf(false) }
    var showFollowing by rememberSaveable { mutableStateOf(false) }
    var showDownloads by rememberSaveable { mutableStateOf(false) }
    var showNotifications by rememberSaveable { mutableStateOf(false) }
    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var showLogin by rememberSaveable { mutableStateOf(false) }
    var showAccounts by rememberSaveable { mutableStateOf(false) }
    var loginEmail by rememberSaveable { mutableStateOf("") }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showRecent by rememberSaveable { mutableStateOf(false) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showProfile by rememberSaveable { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var artistName by rememberSaveable { mutableStateOf<String?>(null) }
    var moodId by rememberSaveable { mutableStateOf<String?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var authLoading by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        AccountPref.set(ctx, Auth.currentName())
        AccountPref.savePhoto(ctx, Auth.photoUrl())
    }
    fun runAuth(block: suspend () -> Unit) {
        scope.launch {
            authLoading = true
            authError = null
            try {
                block()
                AccountPref.set(ctx, Auth.currentName())
                AccountPref.savePhoto(ctx, Auth.photoUrl())
                AccountList.remember(ctx)
                showLogin = false
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                authError = Auth.message(e)
            } finally {
                authLoading = false
            }
        }
    }
    val playerOpen = vm.showPlayer && vm.current != null
    BackHandler(enabled = playerOpen) { vm.showPlayer = false }
    BackHandler(enabled = !playerOpen && !showLogin && !showSettings && !showHistory && artistName == null && tab != 0) { tab = 0 }
    BackHandler(enabled = !playerOpen && showRecent && artistName == null) { showRecent = false }
    BackHandler(enabled = !playerOpen && showFavs) { showFavs = false }
    BackHandler(enabled = !playerOpen && showDevice) { showDevice = false }
    BackHandler(enabled = !playerOpen && !showLogin && showFollowing && artistName == null) { showFollowing = false }
    BackHandler(enabled = !playerOpen && !showLogin && playlistId != null) { playlistId = null }
    BackHandler(enabled = !playerOpen && !showLogin && artistName != null) { artistName = null }
    BackHandler(enabled = !playerOpen && !showLogin && artistName == null && moodId != null) { moodId = null }
    BackHandler(enabled = !playerOpen && !showLogin && showHistory) { showHistory = false }
    BackHandler(enabled = !playerOpen && !showLogin && showSettings) { showSettings = false }
    BackHandler(enabled = !playerOpen && !showLogin && showProfile) { showProfile = false }
    BackHandler(enabled = !playerOpen && !showLogin && showMenu) { showMenu = false }
    BackHandler(enabled = !playerOpen && !showLogin && showDownloads) { showDownloads = false }
    BackHandler(enabled = !playerOpen && !showLogin && showNotifications) { showNotifications = false }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // the artist page draws its picture under the status bar, so it skips the status-bar padding
        // (the profile page keeps a solid status bar, its photo starts below it)
        val homeTop = tab == 0 && !showProfile && !showSettings && !showHistory && !showRecent && !showFavs && !showDevice &&
            moodId == null && artistName == null && !showFollowing && playlistId == null && !showDownloads && !showNotifications
        // which page is on screen: a new key restarts the page-enter animation
        val pageKey = when {
            showProfile -> "profile"
            showDownloads -> "downloads"
            showNotifications -> "notifications"
            showSettings -> "settings"
            showHistory -> "history"
            showRecent -> "recent"
            showFavs -> "favs"
            showDevice -> "device"
            moodId != null && artistName == null -> "mood:$moodId"
            artistName != null -> "artist:$artistName"
            showFollowing -> "following"
            playlistId != null -> "playlist:$playlistId"
            else -> "tab$tab"
        }
        // the Home header gradient runs under the status bar, so Home skips the status-bar padding too
        Box(Modifier.fillMaxSize().then(if (artistName == null && moodId == null && !homeTop) Modifier.statusBarsPadding() else Modifier)) {
            Box(Modifier.fillMaxSize()) {
                // the pages scroll under the floating mini player + nav
                Box(Modifier.fillMaxSize()) {
                androidx.compose.runtime.key(pageKey) {
                Box(Modifier.fillMaxSize().pageEnter(pageKey.startsWith("tab"))) {
                when {
                    showProfile -> ProfileScreen(onBack = { showProfile = false }, onSignedOut = { showProfile = false; OnboardingPref.load(ctx) })
                    showDownloads -> DownloadsScreen(vm) { showDownloads = false }
                    showNotifications -> NotificationsScreen { showNotifications = false }
                    showSettings -> SettingsScreen { showSettings = false }
                    showHistory -> HistoryScreen(vm, "History") { showHistory = false }
                    showRecent -> HistoryScreen(vm, "Recently Played") { showRecent = false }
                    showFavs -> FavouritesScreen(vm) { showFavs = false }
                    showDevice -> SongsScreen(vm, onBack = { showDevice = false })
                    moodId != null && artistName == null -> MoodScreen(
                        vm,
                        moodId.orEmpty(),
                        onBack = { moodId = null },
                        goArtist = { moodId = null; artistName = it },
                    )
                    artistName != null -> ArtistScreen(vm, artistName.orEmpty()) { artistName = null }
                    showFollowing -> FollowingScreen(onBack = { showFollowing = false }, goArtist = { artistName = it })
                    playlistId != null -> PlaylistScreen(vm, playlistId.orEmpty()) { playlistId = null }
                    else -> when (tab) {
                        0 -> HomeScreen(
                            vm,
                            goFavs = { showFavs = true },
                            goLibrary = { showDevice = true },
                            goPlaylist = { playlistId = it },
                            goSearch = { searchFocusPending = true; tab = 1 },
                            goProfile = { showMenu = true },
                            goArtist = { artistName = it },
                            goRecent = { showRecent = true },
                            goFollowing = { showFollowing = true },
                            goMood = { moodId = it },
                            goNotifications = { showNotifications = true },
                        )
                        1 -> OnlineSearchScreen(vm, goArtist = { artistName = it }, openMenu = { showMenu = true })
                        2 -> PlaceholderScreen("AI", Icons.Rounded.AutoAwesome)
                        else -> LibraryScreen(
                            vm,
                            openMenu = { showMenu = true },
                            goLiked = { showFavs = true },
                            goArtist = { artistName = it },
                            goPlaylist = { playlistId = it },
                        )
                    }
                }
                }
                }
                }
                // mini player + nav are one floating glass stack over the content (the profile page is full screen: neither)
                // settings is full screen too: the Floating Island already shows what is playing
                if (!showProfile && !showSettings) {
                    Column(Modifier.align(Alignment.BottomCenter)) {
                        AnimatedVisibility(
                            visible = vm.current != null || vm.isLoading,
                            enter = miniPlayerEnter(),
                            exit = miniPlayerExit(),
                        ) { MiniPlayer(vm) }
                        GlassBottomNav(
                            tab,
                            onCreate = { showCreate = true },
                            createOpen = showCreate,
                            onMeasured = { px -> onNavInset(with(density) { px.toDp() }) },
                        ) { tab = it; showFavs = false; showDevice = false; showFollowing = false; playlistId = null; showSettings = false; showHistory = false; showRecent = false; showProfile = false; showDownloads = false; showNotifications = false; artistName = null; moodId = null }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = playerOpen,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            DragToDismiss(onDismiss = { vm.showPlayer = false }) { NowPlayingScreen(vm) }
        }
        SideMenu(
            visible = showMenu,
            onClose = { showMenu = false },
            onLogin = { showMenu = false; loginEmail = ""; showLogin = true },
            onProfile = { showMenu = false; showProfile = true },
            onDownloads = { showMenu = false; showSettings = false; showProfile = false; showHistory = false; showDownloads = true },
            onHistory = { showMenu = false; showRecent = false; showHistory = true },
            onFollowing = { showMenu = false; showFollowing = true },
            onSwitchAccount = { showMenu = false; showAccounts = true },
            onSettings = { showMenu = false; showSettings = true },
            onHelp = { showMenu = false; comingSoon(ctx, "Help & Feedback") },
        )
        if (showCreate) CreateSheet(
            onDismiss = { showCreate = false },
            onOpenPlaylist = { id ->
                showCreate = false
                playlistId = id
            },
        )
        if (showAccounts) AccountSheet(
            onClose = { showAccounts = false },
            onPick = { acc ->
                showAccounts = false
                loginEmail = if (acc.method == "Google") "" else acc.email
                showLogin = true
                if (acc.method == "Google") runAuth { Auth.google(ctx) }
            },
            onAdd = { showAccounts = false; loginEmail = ""; showLogin = true },
        )
        if (showLogin) LoginScreen(
            initialEmail = loginEmail,
            loading = authLoading,
            error = authError,
            onCode = { e, c -> runAuth { Auth.codeLogin(e, c) } },
            onGoogle = { runAuth { Auth.google(ctx) } },
            onBack = { authError = null; showLogin = false },
        )
    }
}

/** 4-tab bottom bar: no indicator pill, the active tab only changes colour. */
@Composable
fun BottomNav(selected: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        "Home" to Icons.Rounded.Home,
        "Search" to Icons.Rounded.Search,
        "AI" to Icons.Rounded.AutoAwesome,
        "Library" to Icons.Rounded.LibraryMusic,
    )
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 8.dp, bottom = 6.dp),
        ) {
            items.forEachIndexed { i, (label, icon) ->
                val c = if (i == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(i) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, contentDescription = null, tint = c, modifier = Modifier.size(24.dp))
                    Text(
                        label,
                        color = c,
                        fontSize = 11.sp,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
fun PlaceholderScreen(title: String, icon: ImageVector) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Coming soon", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun PermissionScreen(onAllow: () -> Unit, onSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text("Amusic needs access to your music", fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Songs are read from your phone, nothing is uploaded anywhere.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAllow) { Text("Allow access") }
        TextButton(onClick = onSettings) { Text("Open app settings") }
    }
}

// ---------------------------------------------------------------- Home

@Composable
@Suppress("unused")
private fun LegacyHome(vm: AppVm, goFavs: () -> Unit, goSongs: () -> Unit) {
    val recent = remember(vm.songs) { vm.songs.sortedByDescending { it.dateAdded }.take(12) }
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when {
        hour < 12 -> "Good morning"
        hour < 17 -> "Good afternoon"
        else -> "Good evening"
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp + LocalNavInset.current)) {
        item {
            Text(
                "Amusic",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(start = 20.dp, top = 16.dp),
            )
            Text(
                "$greeting \uD83D\uDC4B",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp),
            )
            Text(
                "What do you want to play today?",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, top = 4.dp),
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ActionCard(
                    icon = { Icon(Icons.Rounded.Shuffle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)) },
                    title = "Shuffle all",
                    subtitle = "Play your vibes",
                    modifier = Modifier.weight(1f),
                ) { vm.shuffleAll() }
                ActionCard(
                    icon = { Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)) },
                    title = "Favourites",
                    subtitle = "${vm.songs.count { it.id in vm.favs } + vm.favOnline.size} songs",
                    modifier = Modifier.weight(1f),
                ) { goFavs() }
            }
        }
        item { FeedSection(vm) }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("For you", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "See all",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    modifier = Modifier.dimClickable { goSongs() },
                )
            }
            Spacer(Modifier.height(12.dp))
            if (vm.loaded && recent.isEmpty()) {
                Text(
                    "No songs found on this device",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(recent, key = { _, s -> s.id }) { i, s ->
                    Column(Modifier.width(128.dp).clickable { vm.play(recent, i) }) {
                        Box {
                            Artwork(s, Modifier.size(128.dp), 20.dp, 384)
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(8.dp)
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.92f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = PlayerAccent, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        NowTitle(s.title, vid = s.vid, artist = s.artist, style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                        Text(
                            s.artist,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionCard(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 3.dp,
        modifier = modifier.clip(shape).clickable(onClick = onClick),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { icon() }
            Spacer(Modifier.height(10.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------- Songs

@Composable
fun SongsScreen(vm: AppVm, onBack: (() -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    // storage access is asked here, the first time the page is opened
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val perm = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
    else android.Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed() = androidx.core.content.ContextCompat.checkSelfPermission(ctx, perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(allowed()) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        if (ok) vm.load()
    }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(perm) }
    // coming back from the system settings page
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !granted && allowed()) {
                granted = true
                vm.load()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    if (!granted) {
        Column(Modifier.fillMaxSize()) {
            if (onBack != null) PageHeader("Device songs", onBack)
            PermissionScreen(
                onAllow = { launcher.launch(perm) },
                onSettings = {
                    ctx.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.fromParts("package", ctx.packageName, null),
                        ),
                    )
                },
            )
        }
        return
    }
    val list = remember(vm.songs, query) {
        if (query.isBlank()) vm.songs
        else vm.songs.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    }
    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            PageHeader("Device songs", onBack, query, { query = it })
        } else {
            Text("Songs", Modifier.padding(start = 20.dp, top = 12.dp, bottom = 10.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            CompactSearchField(query, { query = it }, "Search songs")
        }
        Spacer(Modifier.height(8.dp))
        if (vm.loaded && list.isEmpty()) {
            if (query.isBlank()) {
                EmptyState(
                    EmptyArt.Music,
                    "No songs on this device",
                    "Songs you download or copy to your phone will show up here.",
                )
            } else {
                EmptyState(EmptyArt.Search, "No matches", "Nothing on this device matches \"$query\".")
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(list, key = { _, s -> s.id }) { i, s ->
                SongRow(s, active = vm.current?.id == s.id, vm = vm) { vm.play(list, i) }
            }
        }
    }
}

// ---------------------------------------------------------------- Now Playing

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private fun LegacyNowPlaying(vm: AppVm) {
    val song = vm.current ?: return
    var panel by remember { mutableStateOf("") }
    val white = Color.White
    val dim = Color.White.copy(alpha = 0.55f)

    Column(
        Modifier
            .fillMaxSize()
            .background(coverBrush(song))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showPlayer = false }) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = white)
            }
            Text(
                "Now Playing",
                modifier = Modifier.weight(1f),
                color = white,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            PlayerOverflow(vm, song)
        }

        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (panel == "queue") {
                QueueList(vm)
            } else if (panel == "lyrics") {
                LyricsPanel(song)
            } else {
                val side = minOf(maxWidth - 24.dp, maxHeight)
                Artwork(song, Modifier.size(side), 18.dp, 800)
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(song.title, color = white, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist.removeSuffix(" - Topic"), color = white.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { vm.toggleFav(song.id) }) {
                val fav = song.id in vm.favs
                Icon(
                    if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = null,
                    tint = white,
                )
            }
        }

        val dur = song.durationMs.coerceAtLeast(1L)
        var drag by remember { mutableStateOf<Float?>(null) }
        val prog = (vm.positionMs.toFloat() / dur).coerceIn(0f, 1f)
        Slider(
            value = drag ?: prog,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { vm.seekTo((it * dur).toLong()) }
                drag = null
            },
            colors = SliderDefaults.colors(
                thumbColor = white,
                activeTrackColor = white,
                inactiveTrackColor = white.copy(alpha = 0.25f),
            ),
            thumb = { Box(Modifier.padding(top = 4.dp).size(12.dp).clip(CircleShape).background(white)) },
            track = {
                Box(Modifier.fillMaxWidth().height(3.dp).background(white.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxWidth(drag ?: prog).fillMaxHeight().background(white))
                }
            },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(drag?.let { (it * dur).toLong() } ?: vm.positionMs), color = dim, fontSize = 12.sp)
            Text(fmt(song.durationMs), color = dim, fontSize = 12.sp)
        }

        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.toggleShuffle() }) {
                Icon(Icons.Rounded.Shuffle, null, tint = if (vm.shuffle) white else dim)
            }
            IconButton(onClick = { vm.prev() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, null, tint = white, modifier = Modifier.size(36.dp))
            }
            Box(
                Modifier.size(68.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).popClickable { vm.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (vm.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = white,
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(onClick = { vm.next() }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, null, tint = white, modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = { vm.cycleRepeat() }) {
                Icon(
                    if (vm.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    null,
                    tint = if (vm.repeat != Player.REPEAT_MODE_OFF) white else dim,
                )
            }
        }

        PlayerActions(vm, song, panel) { panel = it }
    }
}

@Composable
internal fun QueueList(vm: AppVm) {
    val idx = vm.queue.indexOfFirst { it.id == vm.current?.id }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (idx - 1).coerceAtLeast(0))
    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(vm.queue, key = { i, _ -> i }) { i, s ->
            val active = s.id == vm.current?.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .rippleClickable { vm.playQueueIndex(i) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(s, Modifier.size(44.dp), 10.dp, 160)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    NowTitle(s.title, vid = s.vid, artist = s.artist, color = Color.White, style = androidx.compose.material3.LocalTextStyle.current.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                    Text(s.artist, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                }
                Text(fmt(s.durationMs), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
        }
    }
}
