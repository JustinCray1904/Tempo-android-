package com.example.ui.screens
import androidx.compose.ui.res.painterResource
import com.example.R

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.Album
import com.example.data.model.Artist
import com.example.data.model.MusicSubTab
import com.example.data.model.PlaylistSummary
import com.example.data.model.Track
import com.example.data.model.formatDuration
import com.example.ui.components.AnimatedEqualizerBars
import com.example.ui.components.CollectionDetailPage
import com.example.ui.components.CollectionDrawerSheet
import com.example.ui.components.SlidingUnderlineTabs
import com.example.ui.components.TempoArtwork
import com.example.ui.components.TempoBreathingEmptyEmblem
import com.example.ui.components.TempoModalBottomSheet
import com.example.ui.icons.TempoIcons
import com.example.ui.motion.LocalMotionConfig
import com.example.ui.motion.tempoPressScale
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.example.data.media.TrackDetailsInfo
import com.example.data.model.formatFileSize
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import com.example.data.model.AudioSortOrder
import com.example.intelligence.SmartMoodCategory
import com.example.intelligence.StackedTrack
import com.example.intelligence.TrackListenStats
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import com.example.ui.theme.LocalTempoPalette
import com.example.ui.theme.MonoTimeStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    subTab: MusicSubTab,
    tracks: List<Track>,
    stackedTracks: List<StackedTrack> = emptyList(),
    albums: List<Album>,
    artists: List<Artist>,
    playlists: List<PlaylistSummary>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    isScanning: Boolean,
    isLibraryLoaded: Boolean = true,
    searchQuery: String,
    audioModActive: Boolean,
    bottomContentPadding: Dp,
    selectedMood: SmartMoodCategory = SmartMoodCategory.ALL,
    sortOrder: AudioSortOrder = AudioSortOrder.TITLE_ASC,
    mostPlayed: Pair<Track, TrackListenStats>? = null,
    mostPlayedTracks: List<Pair<Track, TrackListenStats>> = emptyList(),
    recentlyPlayedTracks: List<Track> = emptyList(),
    forgottenGems: List<Track> = emptyList(),
    artworkRevisions: Map<String, Int> = emptyMap(),
    hashForTrack: (Track) -> String = { it.id },
    songsScrollIndex: Int = 0,
    songsScrollOffset: Int = 0,
    albumsScrollIndex: Int = 0,
    albumsScrollOffset: Int = 0,
    artistsScrollIndex: Int = 0,
    artistsScrollOffset: Int = 0,
    onSaveSongsScroll: (Int, Int) -> Unit = { _, _ -> },
    onSaveAlbumsScroll: (Int, Int) -> Unit = { _, _ -> },
    onSaveArtistsScroll: (Int, Int) -> Unit = { _, _ -> },
    onSelectSubTab: (MusicSubTab) -> Unit,
    onSelectMood: (SmartMoodCategory) -> Unit = {},
    onSelectSortOrder: (AudioSortOrder) -> Unit = {},
    onSearchChange: (String) -> Unit,
    onScanMusic: () -> Unit,
    onImportFiles: () -> Unit,
    onImportFolder: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onTrueShuffle: (List<Track>) -> Unit = { onPlayTracks(it.shuffled(), 0) },
    onDjFlow: (List<Track>) -> Unit = { onPlayTracks(it, 0) },
    onStartRadio: (Track) -> Unit = { onPlayTracks(listOf(it), 0) },
    onEnqueueNext: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddTrackToPlaylist: (Long, Track) -> Unit,
    onCreatePlaylistWithTrack: (String, Track) -> Unit,
    onDeleteTrack: (Track) -> Unit,
    onShareTrack: (Track) -> Unit,
    onLoadTrackDetails: suspend (Track) -> TrackDetailsInfo,
    onOpenAudioMod: () -> Unit,
    onOpenAlbumDrawer: ((Album) -> Unit)? = null,
    onOpenArtistDrawer: ((Artist) -> Unit)? = null
) {
    val context = LocalContext.current
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val haptics = LocalHapticFeedback.current
    var searchOpen by remember { mutableStateOf(searchQuery.isNotEmpty()) }
    var selectedAlbum by remember { mutableStateOf<Album?>(null) }
    var selectedArtist by remember { mutableStateOf<Artist?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var deleteConfirmTrack by remember { mutableStateOf<Track?>(null) }
    var detailsTrack by remember { mutableStateOf<Track?>(null) }
    var setAsTrack by remember { mutableStateOf<Track?>(null) }
    var versionsSheetStacked by remember { mutableStateOf<StackedTrack?>(null) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var statsDetailPage by remember { mutableStateOf<StatsDetailType?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tempo",
                    style = MaterialTheme.typography.displaySmall,
                    color = palette.inkPrimary
                )
                Text(
                    text = if (tracks.isEmpty()) "Offline Music Studio"
                    else "${tracks.size} ${if (tracks.size == 1) "track" else "tracks"} ready offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkMuted
                )
            }

            IconButton(
                onClick = {
                    motion.tick(haptics)
                    onOpenAudioMod()
                },
                modifier = Modifier.testTag("music_audio_mod_button")
            ) {
                Icon(
                    imageVector = TempoIcons.AudioModWave,
                    contentDescription = "Open Audio Mod",
                    tint = if (audioModActive) palette.primary else palette.inkSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) onSearchChange("")
                },
                modifier = Modifier.testTag("music_search_button")
            ) {
                Icon(
                    painter = painterResource(if (searchOpen) R.drawable.ic_ui_close else R.drawable.ic_ui_search),
                    contentDescription = "Search music",
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(23.dp)
                )
            }

            IconButton(
                onClick = {
                    motion.tick(haptics)
                    onScanMusic()
                },
                modifier = Modifier.testTag("music_rescan_button")
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        color = palette.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_refresh),
                        contentDescription = "Rescan device music",
                        tint = palette.inkSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Expandable instant search bar
        AnimatedVisibility(
            visible = searchOpen,
            enter = expandVertically(tween(motion.tabTransitionDurationMs)) + fadeIn(),
            exit = shrinkVertically(tween(motion.tabTransitionDurationMs)) + fadeOut()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search songs, albums, artists...", color = palette.inkMuted) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_ui_search), null, tint = palette.inkSecondary) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(painterResource(R.drawable.ic_ui_close), "Clear search", tint = palette.inkSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primary,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface,
                    focusedTextColor = palette.inkPrimary,
                    unfocusedTextColor = palette.inkPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("music_search_input")
            )
        }

        val pagerState = rememberPagerState(
            initialPage = MusicSubTab.entries.indexOf(subTab),
            pageCount = { MusicSubTab.entries.size }
        )
        val hasLibraryContent = !(!isLibraryLoaded && tracks.isEmpty()) &&
            !(tracks.isEmpty() && searchQuery.isEmpty() && selectedMood == SmartMoodCategory.ALL)
        val tabPagePosition = if (hasLibraryContent) {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (MusicSubTab.entries.size - 1).toFloat())
        } else {
            MusicSubTab.entries.indexOf(subTab).toFloat()
        }

        // Text sub-tabs with sliding underline (Songs / Albums / Artists)
        SlidingUnderlineTabs(
            options = MusicSubTab.entries.map { it.label },
            selectedIndex = MusicSubTab.entries.indexOf(subTab),
            pagePosition = tabPagePosition,
            onSelect = { onSelectSubTab(MusicSubTab.entries[it]) },
            modifier = Modifier.padding(horizontal = 16.dp),
            testTagPrefix = "music_tab"
        )

        if (!isLibraryLoaded && tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = bottomContentPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = palette.primary,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(30.dp)
                )
            }
        } else if (tracks.isEmpty() && searchQuery.isEmpty() && selectedMood == SmartMoodCategory.ALL) {
            MusicEmptyState(
                isScanning = isScanning,
                bottomContentPadding = bottomContentPadding,
                onScanMusic = onScanMusic,
                onImportFiles = onImportFiles,
                onImportFolder = onImportFolder
            )
        } else {
            val tabAnimMs = motion.tabTransitionDurationMs
            LaunchedEffect(subTab, tabAnimMs) {
                val targetPage = MusicSubTab.entries.indexOf(subTab)
                if (pagerState.currentPage != targetPage) {
                    if (tabAnimMs <= 0) {
                        pagerState.scrollToPage(targetPage)
                    } else {
                        pagerState.animateScrollToPage(
                            page = targetPage,
                            animationSpec = tween(durationMillis = tabAnimMs, easing = FastOutSlowInEasing)
                        )
                    }
                }
            }
            LaunchedEffect(pagerState.settledPage) {
                val settledTab = MusicSubTab.entries[pagerState.settledPage]
                if (settledTab != subTab) {
                    onSelectSubTab(settledTab)
                }
            }
            val stackedByUri = remember(stackedTracks) { stackedTracks.associateBy { it.primary.uri } }
            val onOpenFilterStable = remember { { showFilterSheet = true } }
            val onOpenSortStable = remember { { showSortSheet = true } }
            val onRequestAddToPlaylistStable = remember { { t: Track -> addToPlaylistTrack = t } }
            val onRequestDeleteStable = remember { { t: Track -> deleteConfirmTrack = t } }
            val onRequestDetailsStable = remember { { t: Track -> detailsTrack = t } }
            val onRequestSetAsStable = remember { { t: Track -> setAsTrack = t } }
            val onShowVersionsStable = remember { { item: StackedTrack -> versionsSheetStacked = item } }
            val onOpenAlbumStable = remember(albums, onSelectSubTab, onOpenAlbumDrawer) {
                { track: Track ->
                    onSelectSubTab(MusicSubTab.ALBUMS)
                    val found = albums.firstOrNull { a -> a.tracks.any { it.uri == track.uri } }
                    if (found != null) {
                        if (onOpenAlbumDrawer != null) onOpenAlbumDrawer(found) else selectedAlbum = found
                    }
                }
            }
            val onOpenArtistStable = remember(artists, onSelectSubTab, onOpenArtistDrawer) {
                { track: Track ->
                    onSelectSubTab(MusicSubTab.ARTISTS)
                    val found = artists.firstOrNull { a -> a.tracks.any { it.uri == track.uri } }
                    if (found != null) {
                        if (onOpenArtistDrawer != null) onOpenArtistDrawer(found) else selectedArtist = found
                    }
                }
            }
            val onSelectAlbumStable = remember(onOpenAlbumDrawer) {
                { album: Album ->
                    if (onOpenAlbumDrawer != null) onOpenAlbumDrawer(album) else selectedAlbum = album
                }
            }
            val onSelectArtistStable = remember(onOpenArtistDrawer) {
                { artist: Artist ->
                    if (onOpenArtistDrawer != null) onOpenArtistDrawer(artist) else selectedArtist = artist
                }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 2,
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapAnimationSpec = tween(
                        durationMillis = tabAnimMs.coerceAtLeast(1),
                        easing = FastOutSlowInEasing
                    )
                ),
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("music_subtab_pager")
            ) { page ->
                when (MusicSubTab.entries[page]) {
                    MusicSubTab.SONGS -> SongsList(
                        tracks = tracks,
                        stackedByUri = stackedByUri,
                        searchQuery = searchQuery,
                        artworkRevisions = artworkRevisions,
                        hashForTrack = hashForTrack,
                        selectedMood = selectedMood,
                        sortOrder = sortOrder,
                        mostPlayed = if (searchQuery.isEmpty()) mostPlayed else null,
                        mostPlayedTracks = if (searchQuery.isEmpty()) mostPlayedTracks else emptyList(),
                        recentlyPlayedTracks = if (searchQuery.isEmpty()) recentlyPlayedTracks else emptyList(),
                        forgottenGems = if (searchQuery.isEmpty()) forgottenGems else emptyList(),
                        onOpenMostPlayed = { statsDetailPage = StatsDetailType.MOST_PLAYED },
                        onOpenRecentlyPlayed = { statsDetailPage = StatsDetailType.RECENTLY_PLAYED },
                        currentTrackUri = currentTrackUri,
                        isPlaying = isPlaying,
                        bottomContentPadding = bottomContentPadding,
                        initialScrollIndex = songsScrollIndex,
                        initialScrollOffset = songsScrollOffset,
                        onSaveScroll = onSaveSongsScroll,
                        onOpenFilter = onOpenFilterStable,
                        onOpenSort = onOpenSortStable,
                        onPlayTracks = onPlayTracks,
                        onTrueShuffle = onTrueShuffle,
                        onDjFlow = onDjFlow,
                        onStartRadio = onStartRadio,
                        onEnqueueNext = onEnqueueNext,
                        onToggleFavorite = onToggleFavorite,
                        onRequestAddToPlaylist = onRequestAddToPlaylistStable,
                        onRequestDelete = onRequestDeleteStable,
                        onShareTrack = onShareTrack,
                        onRequestDetails = onRequestDetailsStable,
                        onOpenAlbum = onOpenAlbumStable,
                        onOpenArtist = onOpenArtistStable,
                        onRequestSetAs = onRequestSetAsStable,
                        onShowVersions = onShowVersionsStable
                    )
                    MusicSubTab.ALBUMS -> AlbumsGrid(
                        albums = albums,
                        artworkRevisions = artworkRevisions,
                        hashForTrack = hashForTrack,
                        bottomContentPadding = bottomContentPadding,
                        initialScrollIndex = albumsScrollIndex,
                        initialScrollOffset = albumsScrollOffset,
                        onSaveScroll = onSaveAlbumsScroll,
                        onSelectAlbum = onSelectAlbumStable
                    )
                    MusicSubTab.ARTISTS -> ArtistsList(
                        artists = artists,
                        artworkRevisions = artworkRevisions,
                        hashForTrack = hashForTrack,
                        bottomContentPadding = bottomContentPadding,
                        initialScrollIndex = artistsScrollIndex,
                        initialScrollOffset = artistsScrollOffset,
                        onSaveScroll = onSaveArtistsScroll,
                        onSelectArtist = onSelectArtistStable
                    )
                }
            }
        }
    }

    // Full-page Most Played / Recently Played detail screens (matching playlist detail layout)
    when (statsDetailPage) {
        StatsDetailType.MOST_PLAYED -> {
            val mpTracks = remember(mostPlayedTracks) { mostPlayedTracks.map { it.first } }
            val playCountByUri = remember(mostPlayedTracks) {
                mostPlayedTracks.associate { (t, s) -> t.uri to s.playCount }
            }
            val coverTrack = mpTracks.firstOrNull()
            val coverTrackHash = coverTrack?.let(hashForTrack)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (palette.isLiquidGlass) {
                            androidx.compose.ui.graphics.lerp(Color(0xFF12131A), palette.background.copy(alpha = 1f), 0.20f).copy(alpha = 1f)
                        } else palette.background
                    )
            ) {
                CollectionDetailPage(
                    typeLabel = "Top Songs",
                    metaSummary = "${mpTracks.size} ${if (mpTracks.size == 1) "song" else "songs"} • 5+ plays",
                    title = "Most played",
                    subtitle = "Your highest-play tracks",
                    coverArtUri = coverTrack?.albumArtUri,
                    coverTrackHash = coverTrackHash,
                    coverRevision = coverTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                    tracks = mpTracks,
                    currentTrackUri = currentTrackUri,
                    isPlaying = isPlaying,
                    bottomContentPadding = bottomContentPadding,
                    backTestTag = "most_played_detail_back",
                    searchTestTag = "most_played_detail_search",
                    emptyTitle = "No top songs yet",
                    emptyMessage = "Play a song at least 5 times to see it here.",
                    onBack = { statsDetailPage = null },
                    onPlayTrack = { list, idx -> onPlayTracks(list, idx) },
                    onShufflePlay = { list -> if (list.isNotEmpty()) onTrueShuffle(list) },
                    onToggleFavorite = onToggleFavorite,
                    onAddToPlaylist = { track -> addToPlaylistTrack = track },
                    onEnqueueNext = onEnqueueNext,
                    onShareTrack = onShareTrack,
                    onTrackDetails = { track -> detailsTrack = track },
                    trackSubtitleOverride = { track ->
                        val plays = playCountByUri[track.uri]
                        if (plays != null) {
                            val playLabel = if (plays == 1) "1 play" else "$plays plays"
                            "${track.artist} • $playLabel • ${formatDuration(track.durationMs)}"
                        } else null
                    }
                )
            }
        }
        StatsDetailType.RECENTLY_PLAYED -> {
            val coverTrack = recentlyPlayedTracks.firstOrNull()
            val coverTrackHash = coverTrack?.let(hashForTrack)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (palette.isLiquidGlass) {
                            androidx.compose.ui.graphics.lerp(Color(0xFF12131A), palette.background.copy(alpha = 1f), 0.20f).copy(alpha = 1f)
                        } else palette.background
                    )
            ) {
                CollectionDetailPage(
                    typeLabel = "History",
                    metaSummary = "${recentlyPlayedTracks.size} ${if (recentlyPlayedTracks.size == 1) "song" else "songs"}",
                    title = "Recently played",
                    subtitle = "Newest first",
                    coverArtUri = coverTrack?.albumArtUri,
                    coverTrackHash = coverTrackHash,
                    coverRevision = coverTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                    tracks = recentlyPlayedTracks,
                    currentTrackUri = currentTrackUri,
                    isPlaying = isPlaying,
                    bottomContentPadding = bottomContentPadding,
                    backTestTag = "recently_played_detail_back",
                    searchTestTag = "recently_played_detail_search",
                    emptyTitle = "No recent listening yet",
                    emptyMessage = "Listen to at least 15% of a song to see it here.",
                    onBack = { statsDetailPage = null },
                    onPlayTrack = { list, idx -> onPlayTracks(list, idx) },
                    onShufflePlay = { list -> if (list.isNotEmpty()) onTrueShuffle(list) },
                    onToggleFavorite = onToggleFavorite,
                    onAddToPlaylist = { track -> addToPlaylistTrack = track },
                    onEnqueueNext = onEnqueueNext,
                    onShareTrack = onShareTrack,
                    onTrackDetails = { track -> detailsTrack = track }
                )
            }
        }
        null -> Unit
    }

    // Expandable Album drawer over the library (60% -> full screen, solid background, Mini Player stays usable)
    selectedAlbum?.let { album ->
        val coverTrackHash = album.tracks.firstOrNull()?.let(hashForTrack)
        CollectionDrawerSheet(
            typeLabel = "Album",
            metaSummary = "${album.trackCount} ${if (album.trackCount == 1) "song" else "songs"}",
            title = album.title,
            subtitle = album.artist,
            coverArtUri = album.albumArtUri,
            coverTrackHash = coverTrackHash,
            coverRevision = coverTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
            tracks = album.tracks,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomContentPadding = bottomContentPadding,
            drawerTestTag = "album_drawer",
            onDismiss = { selectedAlbum = null },
            onPlayTrack = { list, idx -> onPlayTracks(list, idx) },
            onShufflePlay = { list -> if (list.isNotEmpty()) onTrueShuffle(list) },
            actionIcons = {
                IconButton(onClick = { album.tracks.firstOrNull()?.let { addToPlaylistTrack = it } }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_playlist_add),
                        contentDescription = "Add album track to playlist",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { album.tracks.firstOrNull()?.let(onStartRadio) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_radio),
                        contentDescription = "Start album radio",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            },
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = { track -> addToPlaylistTrack = track },
            onEnqueueNext = onEnqueueNext,
            onShareTrack = onShareTrack,
            onTrackDetails = { track -> detailsTrack = track }
        )
    }

    // Expandable Artist drawer over the library (60% -> full screen, solid background, Mini Player stays usable)
    selectedArtist?.let { artist ->
        val coverTrackHash = artist.tracks.firstOrNull()?.let(hashForTrack)
        CollectionDrawerSheet(
            typeLabel = "Artist",
            metaSummary = "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"} • ${artist.trackCount} ${if (artist.trackCount == 1) "song" else "songs"}",
            title = artist.name,
            subtitle = "",
            coverArtUri = artist.albumArtUri,
            coverTrackHash = coverTrackHash,
            coverRevision = coverTrackHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
            tracks = artist.tracks,
            currentTrackUri = currentTrackUri,
            isPlaying = isPlaying,
            bottomContentPadding = bottomContentPadding,
            drawerTestTag = "artist_drawer",
            onDismiss = { selectedArtist = null },
            onPlayTrack = { list, idx -> onPlayTracks(list, idx) },
            onShufflePlay = { list -> if (list.isNotEmpty()) onTrueShuffle(list) },
            actionIcons = {
                IconButton(onClick = { artist.tracks.firstOrNull()?.let { addToPlaylistTrack = it } }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_playlist_add),
                        contentDescription = "Add artist track to playlist",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { artist.tracks.firstOrNull()?.let(onStartRadio) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_radio),
                        contentDescription = "Start artist radio",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            },
            onToggleFavorite = onToggleFavorite,
            onAddToPlaylist = { track -> addToPlaylistTrack = track },
            onEnqueueNext = onEnqueueNext,
            onShareTrack = onShareTrack,
            onTrackDetails = { track -> detailsTrack = track }
        )
    }

    // Add to playlist picker
    addToPlaylistTrack?.let { track ->
        AddToPlaylistSheet(
            track = track,
            playlists = playlists,
            onDismiss = { addToPlaylistTrack = null },
            onPickPlaylist = { playlistId ->
                onAddTrackToPlaylist(playlistId, track)
                addToPlaylistTrack = null
            },
            onCreateNew = { name ->
                onCreatePlaylistWithTrack(name, track)
                addToPlaylistTrack = null
            }
        )
    }

    // Delete track confirmation
    deleteConfirmTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTrack = null },
            containerColor = palette.sheetSurface,
            title = {
                Text("Remove Track?", color = palette.inkPrimary)
            },
            text = {
                Text(
                    text = if (track.isImportedSaf) {
                        "Remove \"${track.title}\" from your Tempo library? The original file on your device stays untouched."
                    } else {
                        "Hide \"${track.title}\" from Tempo? You can rescan your device anytime to bring it back."
                    },
                    color = palette.inkSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTrack(track)
                        deleteConfirmTrack = null
                    }
                ) {
                    Text("Delete", color = palette.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTrack = null }) {
                    Text("Cancel", color = palette.inkSecondary)
                }
            }
        )
    }

    // View & play hidden duplicate/remix versions
    versionsSheetStacked?.let { stacked ->
        val allVersions = buildList {
            add(stacked.primary)
            addAll(stacked.duplicateVersions)
            addAll(stacked.relatedRemixes)
        }
        AlertDialog(
            onDismissRequest = { versionsSheetStacked = null },
            containerColor = palette.sheetSurface,
            title = {
                Text("Versions of \"${stacked.primary.title}\"", color = palette.inkPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allVersions.forEachIndexed { idx, versionTrack ->
                        val isPrimary = idx == 0
                        val isDup = versionTrack in stacked.duplicateVersions
                        val badge = when {
                            isPrimary -> "Primary (${stacked.qualityLabel})"
                            isDup -> "Other Copy"
                            else -> "Related Remix"
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isPrimary) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, palette.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onPlayTracks(allVersions, idx)
                                    versionsSheetStacked = null
                                }
                                .testTag("version_option_${versionTrack.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = versionTrack.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$badge • ${versionTrack.artist} • ${formatDuration(versionTrack.durationMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_play_arrow),
                                    contentDescription = "Play ${versionTrack.title}",
                                    tint = palette.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { versionsSheetStacked = null }) {
                    Text("Close", color = palette.primary)
                }
            }
        )
    }

    // Track details dialog
    detailsTrack?.let { track ->
        var details by remember(track.uri) { mutableStateOf<TrackDetailsInfo?>(null) }
        LaunchedEffect(track.uri) {
            details = onLoadTrackDetails(track)
        }
        AlertDialog(
            onDismissRequest = { detailsTrack = null },
            containerColor = palette.sheetSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val detailHash = hashForTrack(track)
                    TempoArtwork(
                        artUri = track.albumArtUri,
                        trackHash = detailHash,
                        revision = artworkRevisions[detailHash] ?: 0,
                        contentDescription = "${track.title} cover",
                        cornerRadius = 10.dp,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(track.title, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            },
            text = {
                val info = details
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow("Album", track.album)
                    DetailRow("Duration", formatDuration(track.durationMs))
                    DetailRow("Format", info?.mimeType ?: track.mimeType)
                    if (info != null && info.bitrateKbps > 0) {
                        DetailRow("Bitrate", "${info.bitrateKbps} kbps")
                    }
                    if (info != null && info.sampleRateHz > 0) {
                        DetailRow("Sample Rate", "${info.sampleRateHz / 1000.0} kHz")
                    }
                    if (info != null && info.sizeBytes > 0L) {
                        DetailRow("File Size", formatFileSize(info.sizeBytes))
                    }
                    DetailRow("Folder", info?.folderName?.ifBlank { track.folderName } ?: track.folderName)
                    DetailRow("Source", info?.sourceLabel ?: if (track.isImportedSaf) "Imported File" else "Device Storage")
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsTrack = null }) {
                    Text("Close", color = palette.primary)
                }
            }
        )
    }

    // Set as Ringtone / Alarm / Notification dialog
    setAsTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { setAsTrack = null },
            containerColor = palette.sheetSurface,
            title = { Text("Set \"${track.title}\" as...", color = palette.inkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Android lets you pick this song as your ringtone, notification, or alarm sound from system Sound Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    listOf("Ringtone", "Notification sound", "Alarm sound").forEach { kind ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceHigh.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    setAsTrack = null
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_SOUND_SETTINGS).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(painterResource(R.drawable.ic_ui_notifications_active), null, tint = palette.primary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(kind, style = MaterialTheme.typography.titleSmall, color = palette.inkPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { setAsTrack = null }) {
                    Text("Cancel", color = palette.inkSecondary)
                }
            }
        )
    }

    // Filter Bottom Sheet (mood & context categories moved out of horizontal chip row)
    if (showFilterSheet) {
        val moodCounts = remember(stackedTracks) {
            val counts = mutableMapOf<SmartMoodCategory, Int>()
            counts[SmartMoodCategory.ALL] = stackedTracks.size
            for (item in stackedTracks) {
                counts[item.mood] = (counts[item.mood] ?: 0) + 1
            }
            counts
        }
        TempoModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            modifier = Modifier.testTag("music_filter_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Filter Library",
                        style = MaterialTheme.typography.headlineSmall,
                        color = palette.inkPrimary
                    )
                    if (selectedMood != SmartMoodCategory.ALL) {
                        TextButton(
                            onClick = {
                                onSelectMood(SmartMoodCategory.ALL)
                                showFilterSheet = false
                            },
                            modifier = Modifier.testTag("music_filter_reset_button")
                        ) {
                            Text("Reset", color = palette.primary)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                val sheetAccentText = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 4.5)
                val sheetAccentIcon = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 3.0)
                SmartMoodCategory.entries.forEach { mood ->
                    val active = selectedMood == mood
                    val count = moodCounts[mood] ?: 0
                    val rowBg = if (active) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.45f)
                    val rowEffective = com.example.ui.theme.CoverPalette.compositeOver(rowBg, palette.sheetSurface)
                    val rowAccentText = com.example.ui.theme.CoverPalette.ensureContrast(sheetAccentText, rowEffective, 4.5)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = rowBg,
                        border = BorderStroke(
                            if (active) 1.5.dp else 1.dp,
                            if (active) sheetAccentIcon else palette.borderSubtle
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                motion.tick(haptics)
                                onSelectMood(mood)
                                showFilterSheet = false
                            }
                            .testTag("filter_option_${mood.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = mood.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (active) rowAccentText else palette.inkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (count > 0 && mood == SmartMoodCategory.ALL) {
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkMuted
                                )
                                Spacer(Modifier.width(8.dp))
                            } else if (active && count > 0) {
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = rowAccentText
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            if (active) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_check),
                                    contentDescription = "Selected",
                                    tint = sheetAccentIcon,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Sort Bottom Sheet
    if (showSortSheet) {
        TempoModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            modifier = Modifier.testTag("music_sort_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Sort Songs",
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.inkPrimary
                )
                Spacer(Modifier.height(4.dp))
                val sortAccentText = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 4.5)
                val sortAccentIcon = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 3.0)
                AudioSortOrder.entries.forEach { order ->
                    val active = sortOrder == order
                    val rowBg = if (active) palette.primaryContainer else palette.surfaceHigh.copy(alpha = 0.45f)
                    val rowEffective = com.example.ui.theme.CoverPalette.compositeOver(rowBg, palette.sheetSurface)
                    val rowAccentText = com.example.ui.theme.CoverPalette.ensureContrast(sortAccentText, rowEffective, 4.5)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = rowBg,
                        border = BorderStroke(
                            if (active) 1.5.dp else 1.dp,
                            if (active) sortAccentIcon else palette.borderSubtle
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                motion.tick(haptics)
                                onSelectSortOrder(order)
                                showSortSheet = false
                            }
                            .testTag("sort_option_${order.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = order.label,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (active) rowAccentText else palette.inkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (active) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_ui_check),
                                    contentDescription = "Selected",
                                    tint = sortAccentIcon,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val palette = LocalTempoPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = palette.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SongsList(
    tracks: List<Track>,
    stackedByUri: Map<String, StackedTrack>,
    searchQuery: String = "",
    artworkRevisions: Map<String, Int> = emptyMap(),
    hashForTrack: (Track) -> String = { it.id },
    selectedMood: SmartMoodCategory,
    sortOrder: AudioSortOrder,
    mostPlayed: Pair<Track, TrackListenStats>?,
    mostPlayedTracks: List<Pair<Track, TrackListenStats>> = emptyList(),
    recentlyPlayedTracks: List<Track> = emptyList(),
    forgottenGems: List<Track>,
    onOpenMostPlayed: () -> Unit = {},
    onOpenRecentlyPlayed: () -> Unit = {},
    currentTrackUri: String?,
    isPlaying: Boolean,
    bottomContentPadding: Dp,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> },
    onOpenFilter: () -> Unit,
    onOpenSort: () -> Unit,
    onPlayTracks: (List<Track>, Int) -> Unit,
    onTrueShuffle: (List<Track>) -> Unit,
    onDjFlow: (List<Track>) -> Unit,
    onStartRadio: (Track) -> Unit,
    onEnqueueNext: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onRequestAddToPlaylist: (Track) -> Unit,
    onRequestDelete: (Track) -> Unit,
    onShareTrack: (Track) -> Unit,
    onRequestDetails: (Track) -> Unit,
    onOpenAlbum: (Track) -> Unit,
    onOpenArtist: (Track) -> Unit,
    onRequestSetAs: (Track) -> Unit,
    onShowVersions: (StackedTrack) -> Unit
) {
    val palette = LocalTempoPalette.current
    val motion = LocalMotionConfig.current
    val topMostPlayed = mostPlayedTracks.firstOrNull()?.first
    val topRecent = recentlyPlayedTracks.firstOrNull()
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollIndex,
        initialFirstVisibleItemScrollOffset = initialScrollOffset
    )
    var previousSearchQuery by remember { mutableStateOf(searchQuery) }
    LaunchedEffect(searchQuery) {
        if (searchQuery != previousSearchQuery) {
            previousSearchQuery = searchQuery
            listState.scrollToItem(0)
        }
    }
    @OptIn(FlowPreview::class)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .debounce(300L)
            .collect { (idx, off) -> onSaveScroll(idx, off) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 6.dp,
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Slim side-by-side Most played / Recently played shortcut pills (scroll away with list, hide while searching)
        if (searchQuery.isEmpty() && (topMostPlayed != null || topRecent != null)) {
            item(key = "stats_shortcuts") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (topMostPlayed != null) {
                        val mpHash = hashForTrack(topMostPlayed)
                        CompactStatsShortcutButton(
                            label = "Most played",
                            songTitle = topMostPlayed.title,
                            artUri = topMostPlayed.albumArtUri,
                            trackHash = mpHash,
                            artworkRevision = artworkRevisions[mpHash] ?: 0,
                            onClick = onOpenMostPlayed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shortcut_most_played")
                        )
                    }
                    if (topRecent != null) {
                        val recHash = hashForTrack(topRecent)
                        CompactStatsShortcutButton(
                            label = "Recently played",
                            songTitle = topRecent.title,
                            artUri = topRecent.albumArtUri,
                            trackHash = recHash,
                            artworkRevision = artworkRevisions[recHash] ?: 0,
                            onClick = onOpenRecentlyPlayed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shortcut_recently_played")
                        )
                    }
                }
            }
        }

        // Play (dark), Shuffle (light), and DJ buttons in one row (~10% slimmer than 48.dp, preserving >=44.dp touch target)
        if (tracks.isNotEmpty()) {
            val playContainer = if (palette.isLight) palette.darkSurface else palette.primary
            val playContent = if (palette.isLight) palette.onDarkSurface else palette.onPrimary
            val shuffleContainer = if (palette.isLight) palette.surfaceRaised else palette.surfaceHigh.copy(alpha = 0.72f)
            item(key = "quick_actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onPlayTracks(tracks, 0) },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = playContainer,
                            contentColor = playContent
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .tempoPressScale()
                            .testTag("play_all_button")
                    ) {
                        Icon(painterResource(R.drawable.ic_ui_play_circle_outline), null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Play", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = shuffleContainer,
                        border = if (palette.isLiquidGlass) BorderStroke(1.dp, palette.borderSubtle) else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .tempoPressScale()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onTrueShuffle(tracks) }
                            .testTag("shuffle_all_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(painterResource(R.drawable.ic_ui_shuffle), null, tint = palette.inkPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Shuffle", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.inkPrimary, maxLines = 1)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.primaryContainer.copy(alpha = if (palette.isLight) 0.72f else 0.50f),
                        border = BorderStroke(1.dp, palette.primary.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .tempoPressScale()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onDjFlow(tracks) }
                            .testTag("dj_flow_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "DJ",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = com.example.ui.theme.CoverPalette.ensureContrast(
                                    palette.primary,
                                    com.example.ui.theme.CoverPalette.compositeOver(
                                        palette.primaryContainer.copy(alpha = if (palette.isLight) 0.72f else 0.50f),
                                        palette.background
                                    ),
                                    4.5
                                )
                            )
                        }
                    }
                }
            }
        }

        // Sort & Filter row below Play / Shuffle / DJ (~10% slimmer than 48.dp, preserving >=44.dp touch target)
        item(key = "filter_sort_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.cardBorderBrush()),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onOpenSort() }
                        .testTag("music_sort_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_sort),
                            contentDescription = "Sort",
                            tint = palette.inkSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = sortOrder.label,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val filterActive = selectedMood != SmartMoodCategory.ALL
                val filterBg = if (filterActive) palette.primaryContainer else palette.surface
                val filterEffective = com.example.ui.theme.CoverPalette.compositeOver(filterBg, palette.background)
                val filterTextColor = if (filterActive) {
                    com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, filterEffective, 4.5)
                } else palette.inkPrimary
                val filterIconColor = if (filterActive) {
                    com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, filterEffective, 3.0)
                } else palette.inkSecondary
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = filterBg,
                    border = BorderStroke(
                        if (filterActive) 1.5.dp else 1.dp,
                        palette.cardBorderBrush(if (filterActive) filterIconColor else null)
                    ),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onOpenFilter() }
                        .testTag("music_filter_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(if (filterActive) R.drawable.ic_ui_filter_list_filled else R.drawable.ic_ui_filter_list),
                            contentDescription = "Filter",
                            tint = filterIconColor,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = if (filterActive) "Filter: ${selectedMood.label}" else "Filter",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (filterActive) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = filterTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Forgotten Gems shelf (Surface-Area Decay)
        if (forgottenGems.isNotEmpty()) {
            item(key = "forgotten_gems_shelf") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_ui_auto_awesome),
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Forgotten Gems",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.inkPrimary
                        )
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        lazyItems(forgottenGems, key = { "gem_${it.id}" }) { gem ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = palette.surface,
                                border = BorderStroke(1.dp, palette.cardBorderBrush()),
                                modifier = Modifier
                                    .width(136.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        val idx = tracks.indexOfFirst { it.uri == gem.uri }.coerceAtLeast(0)
                                        onPlayTracks(tracks.ifEmpty { listOf(gem) }, idx)
                                    }
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    val gemHash = hashForTrack(gem)
                                    TempoArtwork(
                                        artUri = gem.albumArtUri,
                                        trackHash = gemHash,
                                        revision = artworkRevisions[gemHash] ?: 0,
                                        contentDescription = gem.title,
                                        cornerRadius = 11.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = gem.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.inkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = gem.artist,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
            val stacked = stackedByUri[track.uri]
            val trackHash = remember(track.id) { hashForTrack(track) }
            val onRowClick = remember(track.id, index, tracks) { { onPlayTracks(tracks, index) } }
            val onRowEnqueueNext = remember(track.id) { { onEnqueueNext(track) } }
            val onRowStartRadio = remember(track.id) { { onStartRadio(track) } }
            val onRowToggleFavorite = remember(track.id) { { onToggleFavorite(track) } }
            val onRowAddToPlaylist = remember(track.id) { { onRequestAddToPlaylist(track) } }
            val onRowDelete = remember(track.id) { { onRequestDelete(track) } }
            val onRowShare = remember(track.id) { { onShareTrack(track) } }
            val onRowDetails = remember(track.id) { { onRequestDetails(track) } }
            val onRowOpenAlbum = remember(track.id) { { onOpenAlbum(track) } }
            val onRowOpenArtist = remember(track.id) { { onOpenArtist(track) } }
            val onRowSetAs = remember(track.id) { { onRequestSetAs(track) } }
            val onRowShowVersions = remember(stacked) {
                stacked?.takeIf { it.totalRelatedCount > 0 }?.let { item -> { onShowVersions(item) } }
            }
            val rowAnimModifier = if (motion.enableSpringPhysics) {
                Modifier.animateItem(
                    fadeInSpec = tween(durationMillis = 160),
                    placementSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
                    fadeOutSpec = tween(durationMillis = 120)
                )
            } else {
                Modifier
            }
            TrackRowCard(
                track = track,
                trackHash = trackHash,
                artworkRevision = artworkRevisions[trackHash] ?: 0,
                isCurrent = track.uri == currentTrackUri,
                isPlaying = isPlaying && track.uri == currentTrackUri,
                qualityLabel = stacked?.qualityLabel,
                extraVersionsCount = stacked?.totalRelatedCount ?: 0,
                onClick = onRowClick,
                onEnqueueNext = onRowEnqueueNext,
                onStartRadio = onRowStartRadio,
                onToggleFavorite = onRowToggleFavorite,
                onAddToPlaylist = onRowAddToPlaylist,
                onDelete = onRowDelete,
                onShare = onRowShare,
                onTrackDetails = onRowDetails,
                onOpenAlbum = onRowOpenAlbum,
                onOpenArtist = onRowOpenArtist,
                onSetAs = onRowSetAs,
                onShowVersions = onRowShowVersions,
                modifier = rowAnimModifier
            )
        }

        if (tracks.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (selectedMood != SmartMoodCategory.ALL) "No tracks classified as ${selectedMood.label} yet."
                        else "No tracks match your search.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.inkMuted,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

private enum class StatsDetailType {
    MOST_PLAYED,
    RECENTLY_PLAYED
}

@Composable
private fun CompactStatsShortcutButton(
    label: String,
    songTitle: String,
    artUri: String?,
    trackHash: String? = null,
    artworkRevision: Int = 0,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    val bgColor = palette.surface
    val borderStroke = BorderStroke(1.dp, palette.cardBorderBrush())
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = borderStroke,
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TempoArtwork(
                artUri = artUri,
                trackHash = trackHash,
                revision = artworkRevision,
                contentDescription = "$label cover",
                cornerRadius = 8.dp,
                modifier = Modifier.size(38.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = songTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun TrackRowCard(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    trackHash: String? = null,
    artworkRevision: Int = 0,
    qualityLabel: String? = null,
    extraVersionsCount: Int = 0,
    onClick: () -> Unit,
    onEnqueueNext: () -> Unit,
    onStartRadio: (() -> Unit)? = null,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onTrackDetails: (() -> Unit)? = null,
    onOpenAlbum: (() -> Unit)? = null,
    onOpenArtist: (() -> Unit)? = null,
    onSetAs: (() -> Unit)? = null,
    onShowVersions: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalTempoPalette.current
    var menuOpen by remember { mutableStateOf(false) }

    val rowBg = when {
        !isCurrent -> Color.Transparent
        palette.isLight -> palette.primary.copy(alpha = 0.12f)
        else -> palette.primary.copy(alpha = 0.15f)
    }
    val effectiveBaseBg = if (palette.isLiquidGlass) Color(0xFF20222E) else palette.background
    val effectiveRowBg = if (isCurrent) com.example.ui.theme.CoverPalette.compositeOver(rowBg, effectiveBaseBg) else effectiveBaseBg
    val activeTitleColor = com.example.ui.theme.CoverPalette.ensureContrast(
        palette.inkPrimary,
        effectiveRowBg,
        4.5
    )
    val subColor = com.example.ui.theme.CoverPalette.ensureContrast(palette.inkSecondary, effectiveRowBg, 4.5)
    val markerAccent = com.example.ui.theme.CoverPalette.ensureContrast(
        if (palette.isLight) palette.primary else palette.primaryHighlight,
        effectiveRowBg,
        3.0
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(rowBg)
            .clickable(onClick = onClick)
            .padding(start = if (isCurrent) 4.dp else 8.dp, end = 2.dp, top = 8.dp, bottom = 8.dp)
            .testTag("track_row_${track.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(markerAccent)
            )
            Spacer(Modifier.width(5.dp))
        }
        Box(contentAlignment = Alignment.Center) {
            TempoArtwork(
                artUri = track.albumArtUri,
                trackHash = trackHash,
                revision = artworkRevision,
                contentDescription = "${track.title} artwork",
                cornerRadius = 12.dp,
                modifier = Modifier.size(48.dp)
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.50f)),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedEqualizerBars(
                        isPlaying = isPlaying,
                        color = com.example.ui.theme.CoverPalette.ensureContrast(palette.primaryHighlight, Color(0xFF14151A), 3.0)
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = activeTitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${track.artist} • ${formatDuration(track.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (extraVersionsCount > 0 && qualityLabel != null) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = palette.primaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .then(
                                if (onShowVersions != null) {
                                    Modifier.clickable(onClick = onShowVersions)
                                } else Modifier
                            )
                            .testTag("versions_badge_${track.id}")
                    ) {
                        Text(
                            text = "$qualityLabel +$extraVersionsCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.primary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    painter = painterResource(R.drawable.ic_ui_more_vert),
                    contentDescription = "Track options",
                    tint = palette.inkSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = RoundedCornerShape(18.dp),
                containerColor = if (palette.isLiquidGlass) Color(0xFF141418).copy(alpha = 0.90f) else palette.sheetSurface,
                border = if (palette.isLiquidGlass) BorderStroke(1.dp, palette.cardBorderBrush()) else null
            ) {
                DropdownMenuItem(
                    text = { Text(if (track.isFavorite) "Remove favorite" else "Favorite", color = palette.inkPrimary) },
                    leadingIcon = {
                        Icon(
                            painterResource(if (track.isFavorite) R.drawable.ic_ui_favorite else R.drawable.ic_ui_favorite_border),
                            null,
                            tint = if (track.isFavorite) palette.primary else palette.inkSecondary
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onToggleFavorite()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Add", color = palette.inkPrimary) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_ui_playlist_add), null, tint = palette.primary) },
                    onClick = {
                        menuOpen = false
                        onAddToPlaylist()
                    }
                )
                    DropdownMenuItem(
                        text = { Text("Play next", color = palette.inkPrimary) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_ui_queue_music), null, tint = palette.inkSecondary) },
                        onClick = {
                            menuOpen = false
                            onEnqueueNext()
                        }
                    )
                    if (onStartRadio != null) {
                        DropdownMenuItem(
                            text = { Text("Start Radio", color = palette.inkPrimary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_radio), null, tint = palette.primary) },
                            onClick = {
                                menuOpen = false
                                onStartRadio()
                            }
                        )
                    }
                    if (onDelete != null) {
                        DropdownMenuItem(
                            text = { Text("Delete", color = palette.error) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_delete_outline), null, tint = palette.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            }
                        )
                    }
                    if (onShare != null) {
                        DropdownMenuItem(
                            text = { Text("Share", color = palette.inkPrimary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_share), null, tint = palette.inkSecondary) },
                            onClick = {
                                menuOpen = false
                                onShare()
                            }
                        )
                    }
                    if (onTrackDetails != null || onOpenAlbum != null || onOpenArtist != null || onSetAs != null) {
                        HorizontalDivider(color = palette.borderSubtle, modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
                    }
                    if (onTrackDetails != null) {
                        DropdownMenuItem(
                            text = { Text("Track details", color = palette.inkPrimary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_info), null, tint = palette.inkSecondary) },
                            onClick = {
                                menuOpen = false
                                onTrackDetails()
                            }
                        )
                    }
                    if (onOpenAlbum != null) {
                        DropdownMenuItem(
                            text = { Text("Album", color = palette.inkPrimary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_album), null, tint = palette.inkSecondary) },
                            onClick = {
                                menuOpen = false
                                onOpenAlbum()
                            }
                        )
                    }
                    if (onOpenArtist != null) {
                        DropdownMenuItem(
                            text = { Text("Artist", color = palette.inkPrimary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_person), null, tint = palette.inkSecondary) },
                            onClick = {
                                menuOpen = false
                                onOpenArtist()
                            }
                        )
                    }
                    if (onSetAs != null) {
                        DropdownMenuItem(
                            text = { Text("Set as", color = palette.inkPrimary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_ui_notifications_active), null, tint = palette.inkSecondary) },
                            onClick = {
                                menuOpen = false
                                onSetAs()
                            }
                        )
                    }
            }
        }
    }
}

@Composable
private fun AlbumsGrid(
    albums: List<Album>,
    artworkRevisions: Map<String, Int> = emptyMap(),
    hashForTrack: (Track) -> String = { it.id },
    bottomContentPadding: Dp,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> },
    onSelectAlbum: (Album) -> Unit
) {
    val palette = LocalTempoPalette.current
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = initialScrollIndex,
        initialFirstVisibleItemScrollOffset = initialScrollOffset
    )
    @OptIn(FlowPreview::class)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .debounce(300L)
            .collect { (idx, off) -> onSaveScroll(idx, off) }
    }
    LazyVerticalGrid(
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        columns = GridCells.Adaptive(minSize = 156.dp),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = bottomContentPadding
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        items(albums, key = { it.key }) { album ->
            val albumCoverHash = remember(album.key, hashForTrack) {
                album.tracks.firstOrNull()?.let(hashForTrack)
            }
            val onAlbumClick = remember(album.key, onSelectAlbum) { { onSelectAlbum(album) } }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.cardBorderBrush()),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onAlbumClick)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    TempoArtwork(
                        artUri = album.albumArtUri,
                        trackHash = albumCoverHash,
                        revision = albumCoverHash?.let { artworkRevisions[it] ?: 0 } ?: 0,
                        contentDescription = "${album.title} album cover",
                        cornerRadius = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = album.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${album.artist} • ${album.trackCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistsList(
    artists: List<Artist>,
    artworkRevisions: Map<String, Int> = emptyMap(),
    hashForTrack: (Track) -> String = { it.id },
    bottomContentPadding: Dp,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> },
    onSelectArtist: (Artist) -> Unit
) {
    val palette = LocalTempoPalette.current
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollIndex,
        initialFirstVisibleItemScrollOffset = initialScrollOffset
    )
    @OptIn(FlowPreview::class)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .debounce(300L)
            .collect { (idx, off) -> onSaveScroll(idx, off) }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(artists, key = { _, a -> a.name }) { _, artist ->
            val artistCoverHash = remember(artist.name, hashForTrack) {
                artist.tracks.firstOrNull()?.let(hashForTrack)
            }
            val artistRevision = artistCoverHash?.let { artworkRevisions[it] ?: 0 } ?: 0
            val onArtistClick = remember(artist.name, onSelectArtist) { { onSelectArtist(artist) } }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.cardBorderBrush()),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onArtistClick)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.surfaceHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        if (artist.albumArtUri != null || artistCoverHash != null) {
                            TempoArtwork(
                                artUri = artist.albumArtUri,
                                trackHash = artistCoverHash,
                                revision = artistRevision,
                                contentDescription = artist.name,
                                cornerRadius = 12.dp,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(painterResource(R.drawable.ic_ui_person), null, tint = palette.primary, modifier = Modifier.size(24.dp))
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = artist.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${artist.albumCount} ${if (artist.albumCount == 1) "album" else "albums"} • ${artist.trackCount} songs",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkSecondary
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_ui_play_arrow),
                        contentDescription = "Open artist",
                        tint = palette.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicEmptyState(
    isScanning: Boolean,
    bottomContentPadding: Dp,
    onScanMusic: () -> Unit,
    onImportFiles: () -> Unit,
    onImportFolder: () -> Unit
) {
    val palette = LocalTempoPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 28.dp, end = 28.dp, bottom = bottomContentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        TempoBreathingEmptyEmblem(iconRes = R.drawable.ic_ui_music_note, accentColor = palette.primary)
        Spacer(Modifier.height(22.dp))
        Text(
            text = "Your offline library is ready",
            style = MaterialTheme.typography.headlineSmall,
            color = palette.inkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Scan local music stored on your phone, or import audio files and folders directly without extra permissions.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(26.dp))
        Button(
            onClick = onScanMusic,
            enabled = !isScanning,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = palette.onPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .tempoPressScale()
                .testTag("scan_device_music_button")
        ) {
            if (isScanning) {
                CircularProgressIndicator(
                    color = palette.onPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
            } else {
                Icon(painterResource(R.drawable.ic_ui_graphic_eq), null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Scan Device Music", style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onImportFolder,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (palette.isLiquidGlass) palette.surface else Color.Transparent,
                    contentColor = palette.inkPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .tempoPressScale()
                    .testTag("import_music_folder_button")
            ) {
                Icon(painterResource(R.drawable.ic_ui_folder_open), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Folder", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onImportFiles,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (palette.isLiquidGlass) palette.surface else Color.Transparent,
                    contentColor = palette.inkPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .tempoPressScale()
                    .testTag("import_music_files_button")
            ) {
                Icon(painterResource(R.drawable.ic_ui_album), null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Files", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackCollectionSheet(
    title: String,
    subtitle: String,
    artUri: String?,
    tracks: List<Track>,
    currentTrackUri: String?,
    isPlaying: Boolean,
    trackHash: String? = null,
    artworkRevision: Int = 0,
    onDismiss: () -> Unit,
    onPlayAll: (Int) -> Unit,
    onShufflePlay: () -> Unit
) {
    val palette = LocalTempoPalette.current
    TempoModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TempoArtwork(
                    artUri = artUri,
                    trackHash = trackHash,
                    revision = artworkRevision,
                    contentDescription = title,
                    cornerRadius = 14.dp,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = palette.inkPrimary, maxLines = 2)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onPlayAll(0) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.onPrimary),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_ui_play_arrow), null)
                    Spacer(Modifier.width(6.dp))
                    Text("Play")
                }
                OutlinedButton(
                    onClick = onShufflePlay,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.inkPrimary),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(painterResource(R.drawable.ic_ui_shuffle), null)
                    Spacer(Modifier.width(6.dp))
                    Text("Shuffle")
                }
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.height(320.dp)
            ) {
                val sheetAccentText = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 4.5)
                val sheetAccentIcon = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 3.0)
                itemsIndexed(tracks, key = { _, t -> t.id }) { idx, track ->
                    val current = track.uri == currentTrackUri
                    val rowBg = if (current) palette.primaryContainer else palette.surface
                    val rowEffective = com.example.ui.theme.CoverPalette.compositeOver(rowBg, palette.sheetSurface)
                    val rowText = com.example.ui.theme.CoverPalette.ensureContrast(sheetAccentText, rowEffective, 4.5)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(rowBg)
                            .then(
                                if (current) Modifier.border(1.dp, sheetAccentIcon.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                else Modifier
                            )
                            .clickable { onPlayAll(idx) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (current) {
                            AnimatedEqualizerBars(isPlaying = isPlaying, color = sheetAccentIcon)
                        } else {
                            Text(
                                text = "${idx + 1}",
                                style = MonoTimeStyle,
                                color = palette.inkMuted,
                                modifier = Modifier.width(18.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleMedium, color = if (current) rowText else palette.inkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary, maxLines = 1)
                        }
                        Text(formatDuration(track.durationMs), style = MonoTimeStyle, color = palette.inkMuted)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddToPlaylistSheet(
    track: Track,
    playlists: List<PlaylistSummary>,
    onDismiss: () -> Unit,
    onPickPlaylist: (Long) -> Unit,
    onCreateNew: (String) -> Unit
) {
    val palette = LocalTempoPalette.current
    var newName by remember { mutableStateOf("") }
    TempoModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            val addAccentText = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 4.5)
            val addAccentIcon = com.example.ui.theme.CoverPalette.ensureContrast(palette.primary, palette.sheetSurface, 3.0)
            Text("Add to playlist", style = MaterialTheme.typography.titleLarge, color = palette.inkPrimary)
            Text(track.title, style = MaterialTheme.typography.bodySmall, color = palette.inkSecondary, maxLines = 1)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("New playlist name", color = palette.inkMuted) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        if (newName.isNotBlank()) onCreateNew(newName.trim())
                    },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Create", color = addAccentText, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(12.dp))
            playlists.forEach { pl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPickPlaylist(pl.id) }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(painterResource(R.drawable.ic_ui_queue_music), null, tint = addAccentIcon)
                    Spacer(Modifier.width(12.dp))
                    Text(pl.name, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary, modifier = Modifier.weight(1f))
                    Text("${pl.trackCount} songs", style = MaterialTheme.typography.bodySmall, color = palette.inkMuted)
                }
            }
        }
    }
}
