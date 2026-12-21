package com.music.comet.ui.screens

import com.music.comet.sharedui.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import org.jetbrains.compose.resources.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import com.music.comet.ui.components.PillSegmentedControl
import com.music.comet.ui.components.ShelfRow
import com.music.comet.ui.components.TopBarContentGap
import com.music.comet.ui.components.TopBarContentHeight
import com.music.comet.ui.components.floatingBarInsets
import com.music.comet.ui.components.scaleClickable
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.comet.data.YtMusicRepository
import com.music.comet.data.model.HomeShelf
import com.music.comet.data.model.LibraryPage
import com.music.comet.data.model.ShelfItem
import com.music.comet.data.model.UiState
import com.music.comet.data.model.ROW_ART_PX
import com.music.comet.data.model.artworkAt
import com.music.comet.data.settings.AppSettings
import com.music.comet.data.settings.LibrarySort
import com.music.comet.data.settings.LibraryViewType
import com.music.comet.data.spotify.SpotifyLibrary
import com.music.comet.data.spotify.SpotifyPlaylist
import com.music.comet.ui.AppUi
import com.music.comet.ui.icons.CometIcons
import com.music.comet.ui.components.EmptyActionState
import com.music.comet.ui.components.LIBRARY_GRID_SPACING
import com.music.comet.ui.components.MessageState
import com.music.comet.ui.components.PAGE_GUTTER
import com.music.comet.ui.components.PullToRefresh
import com.music.comet.ui.components.ROW_DIVIDER_INSET
import com.music.comet.ui.components.SHELF_CARD_WIDTH
import com.music.comet.ui.components.contextClick
import com.music.comet.ui.components.libraryGrid
import com.music.comet.ui.components.librarySkeleton
import com.music.comet.ui.components.longPressMenuClickable
import com.music.comet.ui.components.thumbnailBorder

/**
 * The signed-in library: the saved collections, as shelves of cards.
 *
 * Deliberately only the collections. This page used to end with two runs of
 * track rows — "Liked Music" and "Songs" — which are two overlapping answers
 * to the same question and read as one list that couldn't make up its mind: a
 * track that stopped being liked didn't leave the page, it moved down it, into
 * a section most people had taken for more of the same. Liked Music is a
 * playlist, and it is reached the way every other playlist here is, by opening
 * its card.
 *
 * The liked list is still fetched — it is what the rest of the app reads a
 * track's rating off (see MainViewModel's `likeStatuses`); it just isn't a
 * second place to browse it.
 */
/** Quick-access rounded card button in the 2-column Library grid. */
data class LibraryQuickAction(
    val label: String,
    val icon: ImageVector? = null,
    val drawableRes: Int? = null,
    val onClick: () -> Unit,
)

private enum class LibraryFilterTab {
    ALL,
    PLAYLISTS,
    ALBUMS,
    ARTISTS,
    SUBSCRIPTIONS,
}

private val LIBRARY_TITLE_LIFT = TopBarContentHeight + TopBarContentGap

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    signedIn: Boolean,
    state: UiState<LibraryPage>,
    listState: LazyListState,
    onShelfItemClick: (ShelfItem) -> Unit,
    onShelfItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: (() -> Unit)? = null,
    onShowAll: (HomeShelf) -> Unit,
    replay: @Composable () -> Unit,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    links: List<LibraryLink>,
    deviceItems: List<ShelfItem>,
    showTitle: Boolean = true,
    quickActions: List<LibraryQuickAction> = emptyList(),
    hasMiniPlayer: Boolean = false,
    onOpenSpotifyPlaylist: ((SpotifyPlaylist) -> Unit)? = null,
    onOpenSpotifyLogin: (() -> Unit)? = null,
    onOpenSpotifyTokenSetup: (() -> Unit)? = null,
    /** Shown exclusively under the Playlists filter tab (e.g. Collaborative playlists). */
    playlistsSectionContent: (@Composable () -> Unit)? = null,
) {
    val pinnedPlaylists by AppUi.host.pinnedPlaylists.collectAsStateWithLifecycle()
    val librarySort by AppUi.host.librarySort.collectAsStateWithLifecycle()
    val onDevice = stringResource(Res.string.on_device)

    var selectedFilter by rememberSaveable { mutableStateOf(LibraryFilterTab.ALL) }
    var sourceIndex by rememberSaveable { mutableIntStateOf(0) }
    var sortAscending by rememberSaveable { mutableStateOf(true) }
    var viewType by rememberSaveable { mutableStateOf(LibraryViewType.GRID) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var fabVisible by remember { mutableStateOf(true) }

    LaunchedEffect(sourceIndex, selectedFilter) {
        fabVisible = true
    }

    LaunchedEffect(listState) {
        var prevIndex = listState.firstVisibleItemIndex
        var prevOffset = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (idx, off) ->
                if (idx == 0 && off < 24) {
                    fabVisible = true
                } else if (idx > prevIndex || (idx == prevIndex && off > prevOffset + 12)) {
                    fabVisible = false
                } else if (idx < prevIndex || (idx == prevIndex && off < prevOffset - 12)) {
                    fabVisible = true
                }
                prevIndex = idx
                prevOffset = off
            }
    }

    val spotifyCookie by AppSettings.spotifySpdcToken.collectAsStateWithLifecycle()
    var spotifyPlaylists by remember { mutableStateOf<List<SpotifyPlaylist>>(emptyList()) }
    var spotifyLoading by remember { mutableStateOf(false) }
    var spotifyError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sourceIndex, spotifyCookie) {
        if (sourceIndex != 1) return@LaunchedEffect
        if (spotifyCookie.isBlank()) {
            spotifyPlaylists = emptyList()
            spotifyError = null
            return@LaunchedEffect
        }
        spotifyLoading = true
        spotifyError = null
        runCatching { SpotifyLibrary.playlists() }
            .onSuccess { spotifyPlaylists = it }
            .onFailure { spotifyError = it.message }
        spotifyLoading = false
    }

    val sortLabel = when (librarySort) {
        LibrarySort.DEFAULT -> org.jetbrains.compose.resources.stringResource(Res.string.sort_date_added_toggle)
        LibrarySort.TITLE_ASC -> org.jetbrains.compose.resources.stringResource(Res.string.sort_title_ascending)
        LibrarySort.TITLE_DESC -> org.jetbrains.compose.resources.stringResource(Res.string.sort_title_descending)
    }

    val localPlaylistItems = remember(deviceItems) {
        deviceItems.filter { it.browseId?.startsWith("local:playlist:") == true }
    }

    Box(modifier = modifier.fillMaxSize()) {
        PullToRefresh(
            refreshing = refreshing,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier.fillMaxSize(),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val gridSpec = libraryGrid(maxWidth - PAGE_GUTTER * 2)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = if (showTitle) {
                        PaddingValues(
                            top = (contentPadding.calculateTopPadding() - LIBRARY_TITLE_LIFT).coerceAtLeast(0.dp),
                            bottom = contentPadding.calculateBottomPadding(),
                        )
                    } else {
                        contentPadding
                    },
                ) {
                    if (showTitle) {
                        item(key = "header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = PAGE_GUTTER, end = 72.dp)
                                    .height(TopBarContentHeight),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(Res.string.library),
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (onOpenSpotifyPlaylist != null) {
                        item(key = "source-switcher") {
                            PillSegmentedControl(
                                options = listOf(
                                    stringResource(Res.string.library),
                                    stringResource(Res.string.spotify),
                                ),
                                selectedIndex = sourceIndex,
                                onSelect = { sourceIndex = it },
                                modifier = Modifier.padding(
                                    start = PAGE_GUTTER,
                                    end = PAGE_GUTTER,
                                    top = 8.dp,
                                    bottom = 12.dp,
                                ),
                            )
                        }
                    }

                    item(key = "filter-chips") {
                        AnimatedVisibility(
                            visible = sourceIndex == 0,
                            enter = fadeIn(tween(160)) + expandVertically(tween(200, easing = FastOutSlowInEasing)),
                            exit = fadeOut(tween(130)) + shrinkVertically(tween(180, easing = FastOutSlowInEasing)),
                        ) {
                            LibraryFilterChipsRow(
                                selected = selectedFilter,
                                onSelect = { selectedFilter = it },
                            )
                        }
                    }

                    if (sourceIndex == 1 && onOpenSpotifyPlaylist != null) {
                        if (spotifyCookie.isBlank()) {
                            spotifyConnectItems(
                                onOpenLogin = onOpenSpotifyLogin ?: {},
                                onOpenTokenSetup = onOpenSpotifyTokenSetup ?: {},
                                onImportPlaylist = onImportSpotifyPlaylist,
                            )
                        } else {
                            spotifyLoadedPlaylistItems(
                                loading = spotifyLoading,
                                error = spotifyError,
                                playlists = spotifyPlaylists,
                                onOpenPlaylist = onOpenSpotifyPlaylist,
                                onImportPlaylist = onImportSpotifyPlaylist,
                            )
                        }
                        return@LazyColumn
                    }

                    if (quickActions.isNotEmpty()) {
                        item(key = "quick-actions") {
                            LibraryQuickActionsGrid(actions = quickActions)
                        }
                    } else if (links.isNotEmpty()) {
                        item(key = "links") { LibraryLinkList(links = links, onClick = onShelfItemClick) }
                    }

                    val activeSort = if (sortAscending) librarySort else when (librarySort) {
                        LibrarySort.DEFAULT -> LibrarySort.DEFAULT
                        LibrarySort.TITLE_ASC -> LibrarySort.TITLE_DESC
                        LibrarySort.TITLE_DESC -> LibrarySort.TITLE_ASC
                    }

                    val sectionTitle = when (selectedFilter) {
                        LibraryFilterTab.ALL -> PLAYLISTS
                        LibraryFilterTab.PLAYLISTS -> PLAYLISTS
                        LibraryFilterTab.ALBUMS -> "Albums"
                        LibraryFilterTab.ARTISTS -> "Artists"
                        LibraryFilterTab.SUBSCRIPTIONS -> "Subscriptions"
                    }

                    val rawShelvesForCount = (state as? UiState.Success)?.data?.shelves.orEmpty()
                    val activeCount = when {
                        !signedIn -> if (selectedFilter == LibraryFilterTab.PLAYLISTS) localPlaylistItems.size else null
                        selectedFilter == LibraryFilterTab.ALL ->
                            rawShelvesForCount.firstOrNull { it.title == PLAYLISTS }?.items?.size
                        selectedFilter == LibraryFilterTab.PLAYLISTS -> {
                            val remote = rawShelvesForCount.firstOrNull { it.title == PLAYLISTS }?.items.orEmpty()
                            (localPlaylistItems + remote).distinctBy { it.browseId ?: it.title }.size
                        }
                        selectedFilter == LibraryFilterTab.ALBUMS ->
                            rawShelvesForCount.firstOrNull { it.title.equals("Albums", ignoreCase = true) }?.items?.size
                        selectedFilter == LibraryFilterTab.ARTISTS ->
                            rawShelvesForCount.firstOrNull { it.title.equals("Artists", ignoreCase = true) }?.items?.size
                        selectedFilter == LibraryFilterTab.SUBSCRIPTIONS ->
                            rawShelvesForCount.firstOrNull { it.title.equals("Subscriptions", ignoreCase = true) }?.items?.size
                        else -> null
                    }

                    item(key = "section-controls") {
                        Column(Modifier.padding(bottom = 14.dp)) {
                            if (quickActions.isNotEmpty() || links.isNotEmpty()) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                                    modifier = Modifier
                                        .padding(horizontal = PAGE_GUTTER)
                                        .padding(bottom = 10.dp),
                                )
                            }
                            SectionHeader(title = sectionTitle)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = PAGE_GUTTER),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .height(34.dp)
                                            .scaleClickable(scaleDown = 0.96f) { sortMenuOpen = true }
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                            .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.48f), CircleShape)
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = sortLabel,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = sortMenuOpen,
                                        onDismissRequest = { sortMenuOpen = false },
                                    ) {
                                        LibrarySort.entries.forEach { option ->
                                            val label = when (option) {
                                                LibrarySort.DEFAULT -> stringResource(Res.string.sort_date_added_toggle)
                                                LibrarySort.TITLE_ASC -> stringResource(Res.string.sort_title_ascending)
                                                LibrarySort.TITLE_DESC -> stringResource(Res.string.sort_title_descending)
                                            }
                                            DropdownMenuItem(
                                                text = { Text(label) },
                                                trailingIcon = if (option == librarySort) {
                                                    { Icon(Icons.Rounded.Check, contentDescription = null) }
                                                } else null,
                                                onClick = {
                                                    AppSettings.setLibrarySort(option)
                                                    sortMenuOpen = false
                                                },
                                            )
                                        }
                                    }
                                }
                                val arrowRotation by animateFloatAsState(
                                    targetValue = if (sortAscending) 0f else 180f,
                                    animationSpec = tween(180),
                                    label = "sortArrowRotation",
                                )
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .scaleClickable(scaleDown = 0.92f) {
                                            if (librarySort == LibrarySort.DEFAULT) {
                                                AppSettings.setLibrarySort(LibrarySort.TITLE_ASC)
                                            } else {
                                                sortAscending = !sortAscending
                                            }
                                        }
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f))
                                        .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = stringResource(Res.string.sort_library),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .graphicsLayer { rotationZ = arrowRotation },
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                if (activeCount != null && activeCount > 0) {
                                    Text(
                                        text = activeCount.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .scaleClickable(scaleDown = 0.92f) {
                                            viewType = if (viewType == LibraryViewType.GRID) {
                                                LibraryViewType.LIST
                                            } else {
                                                LibraryViewType.GRID
                                            }
                                        }
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f))
                                        .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (viewType == LibraryViewType.GRID) {
                                            CometIcons.ListView
                                        } else {
                                            CometIcons.GridView
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (selectedFilter == LibraryFilterTab.PLAYLISTS && playlistsSectionContent != null) {
                        item(key = "collab-playlists-section") {
                            playlistsSectionContent()
                        }
                    }

                    if (!signedIn) {
                        if (selectedFilter == LibraryFilterTab.PLAYLISTS && localPlaylistItems.isNotEmpty()) {
                            val localPlaylistsShelf = HomeShelf(title = PLAYLISTS, items = localPlaylistItems)
                                .pinnedFirst(pinnedPlaylists)
                                .sortedForLibrary(activeSort)
                                .let { if (!sortAscending && activeSort == LibrarySort.DEFAULT) it.copy(items = it.items.reversed()) else it }
                            if (viewType == LibraryViewType.GRID) {
                                libraryGridRows(
                                    shelf = localPlaylistsShelf,
                                    columns = gridSpec.columns,
                                    pinnedPlaylists = pinnedPlaylists,
                                    onItemClick = onShelfItemClick,
                                    onItemLongPress = onShelfItemLongPress,
                                )
                            } else {
                                libraryListRows(
                                    shelf = localPlaylistsShelf,
                                    pinnedPlaylists = pinnedPlaylists,
                                    onItemClick = onShelfItemClick,
                                    onItemLongPress = onShelfItemLongPress,
                                )
                            }
                        } else if (deviceItems.isNotEmpty() && selectedFilter == LibraryFilterTab.ALL) {
                            item(key = "shelf:$onDevice") {
                                val onDeviceShelf = HomeShelf(title = onDevice, items = deviceItems)
                                LibraryGridShelf(
                                    shelf = onDeviceShelf,
                                    onItemClick = onShelfItemClick,
                                    onItemLongPress = onShelfItemLongPress,
                                    onShowAll = { onShowAll(onDeviceShelf) },
                                )
                            }
                        }
                        item(key = "signed-out-empty") {
                            EmptyActionState(
                                icon = Icons.Rounded.Person,
                                title = stringResource(Res.string.library),
                                subtitle = stringResource(Res.string.library_sign_in_description),
                                actionLabel = stringResource(Res.string.sign_in),
                                onAction = onSignIn,
                            )
                        }
                    } else {
                        when (state) {
                            is UiState.Loading -> librarySkeleton()
                            is UiState.Error -> item {
                                MessageState(state.message, actionLabel = stringResource(Res.string.retry), onAction = onRetry)
                            }
                            is UiState.Success -> {
                                val rawShelves = state.data.shelves
                                val playlistsShelf = rawShelves.firstOrNull { it.title == PLAYLISTS }
                                    ?.pinnedFirst(pinnedPlaylists)
                                    ?.sortedForLibrary(activeSort)
                                    ?.let { if (!sortAscending && activeSort == LibrarySort.DEFAULT) it.copy(items = it.items.reversed()) else it }

                                if (selectedFilter == LibraryFilterTab.ALL) {
                                    if (playlistsShelf != null && playlistsShelf.items.isNotEmpty()) {
                                        if (viewType == LibraryViewType.GRID) {
                                            libraryGridRows(
                                                shelf = playlistsShelf,
                                                columns = gridSpec.columns,
                                                pinnedPlaylists = pinnedPlaylists,
                                                onItemClick = onShelfItemClick,
                                                onItemLongPress = onShelfItemLongPress,
                                            )
                                        } else {
                                            libraryListRows(
                                                shelf = playlistsShelf,
                                                pinnedPlaylists = pinnedPlaylists,
                                                onItemClick = onShelfItemClick,
                                                onItemLongPress = onShelfItemLongPress,
                                            )
                                        }
                                    } else {
                                        item(key = "playlists-empty") {
                                            EmptyActionState(
                                                icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                                title = stringResource(Res.string.library_empty),
                                                actionLabel = stringResource(Res.string.new_playlist),
                                                onAction = onNewPlaylist,
                                            )
                                        }
                                    }
                                    if (deviceItems.isNotEmpty()) {
                                        item(key = "shelf:$onDevice") {
                                            val onDeviceShelf = HomeShelf(title = onDevice, items = deviceItems)
                                            LibraryGridShelf(
                                                shelf = onDeviceShelf,
                                                onItemClick = onShelfItemClick,
                                                onItemLongPress = onShelfItemLongPress,
                                                onShowAll = { onShowAll(onDeviceShelf) },
                                            )
                                        }
                                    }
                                    rawShelves.filterNot { it.title == PLAYLISTS }.forEach { shelf ->
                                        val sorted = shelf.sortedForLibrary(activeSort)
                                        item(key = "shelf:${shelf.title}") {
                                            LibraryGridShelf(
                                                shelf = sorted,
                                                onItemClick = onShelfItemClick,
                                                onItemLongPress = onShelfItemLongPress,
                                                onShowAll = { onShowAll(sorted) },
                                            )
                                        }
                                    }
                                } else {
                                    val combinedPlaylistsShelf = if (selectedFilter == LibraryFilterTab.PLAYLISTS) {
                                        val remote = rawShelves.firstOrNull { it.title == PLAYLISTS }?.items.orEmpty()
                                        val merged = (localPlaylistItems + remote).distinctBy { it.browseId ?: it.title }
                                        if (merged.isEmpty()) null else HomeShelf(title = PLAYLISTS, items = merged)
                                            .pinnedFirst(pinnedPlaylists)
                                            .sortedForLibrary(activeSort)
                                            .let { if (!sortAscending && activeSort == LibrarySort.DEFAULT) it.copy(items = it.items.reversed()) else it }
                                    } else {
                                        null
                                    }
                                    val matchingShelf = when (selectedFilter) {
                                        LibraryFilterTab.PLAYLISTS -> combinedPlaylistsShelf
                                        LibraryFilterTab.ALBUMS -> rawShelves.firstOrNull { it.title.equals("Albums", ignoreCase = true) }
                                        LibraryFilterTab.ARTISTS -> rawShelves.firstOrNull { it.title.equals("Artists", ignoreCase = true) }
                                        LibraryFilterTab.SUBSCRIPTIONS -> rawShelves.firstOrNull { it.title.equals("Subscriptions", ignoreCase = true) }
                                        LibraryFilterTab.ALL -> null
                                    }?.let { shelf ->
                                        if (selectedFilter == LibraryFilterTab.PLAYLISTS) {
                                            shelf
                                        } else {
                                            shelf.sortedForLibrary(activeSort).let {
                                                if (!sortAscending && activeSort == LibrarySort.DEFAULT) it.copy(items = it.items.reversed()) else it
                                            }
                                        }
                                    }
                                    if (matchingShelf == null || matchingShelf.items.isEmpty()) {
                                        val emptyIcon = when (selectedFilter) {
                                            LibraryFilterTab.ALBUMS -> Icons.Rounded.Album
                                            LibraryFilterTab.ARTISTS -> Icons.Rounded.Person
                                            LibraryFilterTab.SUBSCRIPTIONS -> Icons.Rounded.Star
                                            LibraryFilterTab.PLAYLISTS, LibraryFilterTab.ALL -> Icons.AutoMirrored.Rounded.PlaylistPlay
                                        }
                                        item(key = "filtered-empty") {
                                            EmptyActionState(
                                                icon = emptyIcon,
                                                title = stringResource(Res.string.library_empty),
                                                actionLabel = if (selectedFilter == LibraryFilterTab.PLAYLISTS) {
                                                    stringResource(Res.string.new_playlist)
                                                } else null,
                                                onAction = if (selectedFilter == LibraryFilterTab.PLAYLISTS) onNewPlaylist else null,
                                            )
                                        }
                                    } else {
                                        if (viewType == LibraryViewType.GRID) {
                                            libraryGridRows(
                                                shelf = matchingShelf,
                                                columns = gridSpec.columns,
                                                pinnedPlaylists = pinnedPlaylists,
                                                onItemClick = onShelfItemClick,
                                                onItemLongPress = onShelfItemLongPress,
                                            )
                                        } else {
                                            libraryListRows(
                                                shelf = matchingShelf,
                                                pinnedPlaylists = pinnedPlaylists,
                                                onItemClick = onShelfItemClick,
                                                onItemLongPress = onShelfItemLongPress,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (selectedFilter == LibraryFilterTab.ALL) {
                        item(key = "replay") { replay() }
                    }
                    item(key = "library-bottom-spacer") { Spacer(Modifier.height(12.dp)) }
                }
            }
        }

        AnimatedVisibility(
            visible = sourceIndex == 0 && fabVisible,
            enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.85f),
            exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(floatingBarInsets)
                .padding(end = PAGE_GUTTER, bottom = if (hasMiniPlayer) 152.dp else 92.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(54.dp)
                    .scaleClickable(scaleDown = 0.92f, onClick = onNewPlaylist),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(Res.string.new_playlist),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryFilterChipsRow(
    selected: LibraryFilterTab,
    onSelect: (LibraryFilterTab) -> Unit,
) {
    val chips = listOf(
        LibraryFilterTab.ALL to stringResource(Res.string.all_time).substringBefore(' ').let { "All" },
        LibraryFilterTab.PLAYLISTS to stringResource(Res.string.playlists),
        LibraryFilterTab.ALBUMS to stringResource(Res.string.albums),
        LibraryFilterTab.ARTISTS to stringResource(Res.string.artists),
        LibraryFilterTab.SUBSCRIPTIONS to stringResource(Res.string.subscriptions),
    )
    ShelfRow(
        contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
    ) {
        items(chips, key = { it.first.name }) { (tab, label) ->
            val isSelected = tab == selected
            val bgColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.68f)
                },
                animationSpec = tween(160),
                label = "libraryChipBg",
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(160),
                label = "libraryChipText",
            )
            Box(
                modifier = Modifier
                    .scaleClickable(scaleDown = 0.95f) { onSelect(tab) }
                    .clip(CircleShape)
                    .background(bgColor)
                    .then(
                        if (isSelected) Modifier
                        else Modifier.border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                    )
                    .padding(horizontal = 15.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.1.sp,
                    ),
                    color = textColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LibraryQuickActionsGrid(actions: List<LibraryQuickAction>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PAGE_GUTTER)
            .padding(top = 4.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        actions.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { action ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .scaleClickable(scaleDown = 0.96f, onClick = action.onClick)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f))
                            .border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val drawableId = action.drawableRes
                        val icon = action.icon
                        when {
                            drawableId != null -> Icon(
                                painter = androidx.compose.ui.res.painterResource(drawableId),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp),
                            )
                            icon != null -> Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = action.label,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun LazyListScope.libraryGridRows(
    shelf: HomeShelf,
    columns: Int,
    pinnedPlaylists: List<String>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
) {
    val rows = shelf.items.chunked(columns)
    items(rows.size, key = { rowIndex -> "grid:${shelf.title}:$rowIndex:${rows[rowIndex].first().title}" }) { rowIndex ->
        val row = rows[rowIndex]
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PAGE_GUTTER)
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
        ) {
            row.forEach { item ->
                ShelfCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = { onItemLongPress(item) },
                    modifier = Modifier.weight(1f),
                    isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                )
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private fun LazyListScope.libraryListRows(
    shelf: HomeShelf,
    pinnedPlaylists: List<String>,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
) {
    items(shelf.items.size, key = { index -> "list:${shelf.title}:$index:${shelf.items[index].title}" }) { index ->
        val item = shelf.items[index]
        val isArtist = item.browseId?.startsWith("UC") == true && item.videoId == null
        val shape = if (isArtist) CircleShape else RoundedCornerShape(10.dp)
        val isPinned = item.browseId != null && item.browseId in pinnedPlaylists
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .longPressMenuClickable(
                    onClick = { onItemClick(item) },
                    onLongClick = { onItemLongPress(item) },
                )
                .contextClick { onItemLongPress(item) }
                .padding(horizontal = PAGE_GUTTER, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AsyncImage(
                model = item.thumbnailUrl?.artworkAt(ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(shape)
                    .thumbnailBorder(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isPinned) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Icon(
                imageVector = CometIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(18.dp),
            )
        }
        if (index < shelf.items.lastIndex) {
            HorizontalDivider(
                modifier = Modifier.padding(start = ROW_DIVIDER_INSET),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
        }
    }
}

/** One of the Library's folder rows: the page [item] opens, behind [icon]. */
/** [logo], when set, is drawn in place of [icon] — a service's own mark. */
data class LibraryLink(val item: ShelfItem, val icon: ImageVector, val logo: DrawableResource? = null)

/**
 * The folders as a plain list — icon, name, chevron, hairlines between — the
 * way a music app's library has always opened, rather than as cards that all
 * look alike because none of them has artwork.
 */
@Composable
private fun LibraryLinkList(links: List<LibraryLink>, onClick: (ShelfItem) -> Unit) {
    Column(Modifier.padding(top = 4.dp, bottom = 26.dp)) {
        links.forEachIndexed { index, link ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable { onClick(link.item) }
                    .padding(horizontal = PAGE_GUTTER),
            ) {
                if (link.logo != null) {
                    // A mark, not a glyph: white on dark, black on light, with
                    // its cut-outs left clear.
                    Icon(
                        painter = painterResource(link.logo),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(LINK_ICON_SIZE),
                    )
                } else {
                    Icon(
                        imageVector = link.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(LINK_ICON_SIZE),
                    )
                }
                Spacer(Modifier.width(LINK_ICON_GAP))
                Text(
                    text = link.item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = CometIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f),
                    modifier = Modifier.size(20.dp),
                )
            }
            if (index < links.lastIndex) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = PAGE_GUTTER + LINK_ICON_SIZE + LINK_ICON_GAP),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                )
            }
        }
    }
}

private val LINK_ICON_SIZE = 24.dp
private val LINK_ICON_GAP = 16.dp

/**
 * The one shelf on this page that can be written to: it leads with the tile
 * that creates a playlist, and holding a card gets rename and delete on top of
 * the queue actions every other shelf's menu offers.
 */
@Composable
private fun PlaylistShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onNewPlaylist: () -> Unit,
    onImportSpotifyPlaylist: (() -> Unit)? = null,
    onShowAll: () -> Unit,
    pinnedPlaylists: List<String> = emptyList(),
) {
    val creationCards: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING)) {
            NewShelfCard(
                icon = CometIcons.Plus,
                label = stringResource(Res.string.new_playlist),
                subtitle = stringResource(Res.string.saved_to_youtube_music),
                onClick = onNewPlaylist,
            )
            if (onImportSpotifyPlaylist != null) {
                NewShelfCard(
                    icon = CometIcons.Download,
                    label = stringResource(Res.string.import_spotify),
                    subtitle = stringResource(Res.string.import_spotify_subtitle),
                    onClick = onImportSpotifyPlaylist,
                    logo = Res.drawable.spotify_logo,
                )
            }
        }
    }

    val hasPlaylists = shelf.items.isNotEmpty()

    LibraryGridShelf(
        shelf = shelf,
        onItemClick = onItemClick,
        onItemLongPress = onItemLongPress,
        onShowAll = onShowAll,
        pinnedPlaylists = pinnedPlaylists,
        leadingCard = if (!hasPlaylists) creationCards else null,
        trailingCard = if (hasPlaylists) creationCards else null,
    )
}

/** A Library shelf's preview row never swipes past this many cards. */
private const val LIBRARY_ROW_MAX_ITEMS = 5

/**
 * A Library shelf: a sideways-scrolling row of [SHELF_CARD_WIDTH] cards, the
 * same as every other shelf, but stopped at [LIBRARY_ROW_MAX_ITEMS] rather
 * than left to run the shelf's whole length — with a "Show all" beside the
 * title whenever there's more than that, opening the rest as a
 * vertically-scrolling grid instead. See [LibraryGridPage].
 *
 * [leadingCard], if given, occupies the first slot and counts against that
 * cap — see [PlaylistShelf].
 */
@Composable
internal fun LibraryGridShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    onShowAll: () -> Unit,
    leadingCard: (@Composable () -> Unit)? = null,
    trailingCard: (@Composable () -> Unit)? = null,
    pinnedPlaylists: List<String> = emptyList(),
) {
    val extraCount = (if (leadingCard != null) 1 else 0) + (if (trailingCard != null) 1 else 0)
    val visibleItems = shelf.items.take((LIBRARY_ROW_MAX_ITEMS - extraCount).coerceAtLeast(0))
    val cardKeys = remember(visibleItems) { shelfCardKeys(visibleItems) }
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(
            title = shelf.title,
            subtitle = shelf.subtitle,
            onShowAll = onShowAll.takeIf { shelf.items.size + extraCount > LIBRARY_ROW_MAX_ITEMS },
        )
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            flingBehavior = ScrollableDefaults.flingBehavior(),
        ) {
            leadingCard?.let { card -> item(key = "leading") { card() } }
            items(visibleItems.size, key = { cardKeys[it] }) { index ->
                val item = visibleItems[index]
                ShelfCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = { onItemLongPress(item) },
                    isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                )
            }
            trailingCard?.let { card -> item(key = "trailing") { card() } }
        }
    }
}

/**
 * One key per card in a shelf row, unique however the cards repeat. A lazy row
 * throws on a key it has seen twice, and two cards can share a browse id (a
 * shelf that lists one twice) or, with none, a title. Prefixed so no card's
 * key can be the row's "leading" or "trailing" card's.
 */
internal fun shelfCardKeys(items: List<ShelfItem>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val base = "card:" + (item.browseId ?: item.videoId ?: item.title)
        val count = (seen[base] ?: 0) + 1
        seen[base] = count
        if (count == 1) base else "$base#$count"
    }
}

/**
 * Everything a Library shelf's "Show all" opens onto — the same cards, at the
 * same [libraryGrid] width, run down the screen instead of stopping at one row.
 */
@Composable
fun LibraryGridPage(
    shelf: HomeShelf,
    gridState: LazyGridState,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: (ShelfItem) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onNewPlaylist: (() -> Unit)? = null,
) {
    // Re-read live rather than trusting [shelf] to already be sorted: this page
    // is opened from a snapshot (see `AppRoute.LibraryShowAll`), and a
    // pin toggled from this page's own long-press menu must move the card
    // immediately rather than waiting for the row underneath to be revisited.
    val pinnedPlaylists by AppUi.host.pinnedPlaylists.collectAsStateWithLifecycle()
    val librarySort by AppUi.host.librarySort.collectAsStateWithLifecycle()
    // Pinning wins over the default order, but an explicit sort is a stronger,
    // more deliberate signal than a pin and is left to reorder the whole grid,
    // pinned cards included.
    val sortedShelf = shelf.pinnedFirst(pinnedPlaylists).sortedForLibrary(librarySort)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val grid = libraryGrid(maxWidth - PAGE_GUTTER * 2)
        LazyVerticalGrid(
            columns = GridCells.Fixed(grid.columns),
            state = gridState,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(LIBRARY_GRID_SPACING),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(horizontal = PAGE_GUTTER),
        ) {
            if (onNewPlaylist != null) {
                item(key = "leading") {
                    NewShelfCard(
                        icon = CometIcons.Plus,
                        label = stringResource(Res.string.new_playlist),
                        subtitle = stringResource(Res.string.saved_to_youtube_music),
                        onClick = onNewPlaylist,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            items(sortedShelf.items, key = { it.browseId ?: it.title }) { item ->
                ShelfCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = { onItemLongPress(item) },
                    modifier = Modifier.fillMaxWidth(),
                    isPinned = item.browseId != null && item.browseId in pinnedPlaylists,
                )
            }
        }
    }
}

/**
 * Moves whichever of this shelf's cards are in [pinned] to the front, in the
 * order they were pinned, leaving everything else in its existing order behind
 * them.
 *
 * A no-op on any shelf that isn't Playlists: [pinned] only ever holds playlist
 * browse ids, so an album or artist shelf never has a card that matches.
 */
private fun HomeShelf.pinnedFirst(pinned: List<String>): HomeShelf {
    if (pinned.isEmpty()) return this
    val byId = items.filter { it.browseId != null }.associateBy { it.browseId }
    val pinnedItems = pinned.mapNotNull { byId[it] }
    if (pinnedItems.isEmpty()) return this
    val pinnedSet = pinnedItems.toSet()
    return copy(items = pinnedItems + items.filter { it !in pinnedSet })
}

/**
 * A card's title is all a Library shelf carries, so [LibrarySort.DEFAULT] is
 * the only option that isn't alphabetical — everything else sorts on it.
 */
private fun HomeShelf.sortedForLibrary(sort: LibrarySort): HomeShelf = when (sort) {
    LibrarySort.DEFAULT -> this
    LibrarySort.TITLE_ASC -> copy(items = items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }))
    LibrarySort.TITLE_DESC -> copy(
        items = items.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title }),
    )
}

/** The library feed whose cards are the account's own — see [PlaylistShelf]. */
private const val PLAYLISTS = YtMusicRepository.PLAYLISTS_SHELF
