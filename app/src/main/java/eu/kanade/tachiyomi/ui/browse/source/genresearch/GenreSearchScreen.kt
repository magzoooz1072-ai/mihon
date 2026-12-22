package eu.kanade.tachiyomi.ui.browse.source.genresearch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.ContentWarningFilter
import eu.kanade.presentation.browse.components.BaseBrowseItem
import eu.kanade.presentation.browse.components.ExtensionIcon
import eu.kanade.presentation.browse.components.ExtensionPill
import eu.kanade.presentation.browse.components.InLibraryBadge
import eu.kanade.presentation.browse.components.label
import eu.kanade.presentation.components.SearchToolbar
import eu.kanade.presentation.library.components.CommonMangaItemDefaults
import eu.kanade.presentation.library.components.MangaComfortableGridItem
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.MangaRoute
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus

// Not translated, since they're matched against what the sources call them
private val commonGenres = listOf(
    "Action", "Adventure", "Comedy", "Cooking", "Crime", "Drama", "Ecchi", "Fantasy", "Gender Bender", "Harem",
    "Historical", "Horror", "Isekai", "Josei", "Magic", "Manhua", "Manhwa", "Martial Arts", "Mature", "Mecha",
    "Medical", "Military", "Music", "Mystery", "Office Workers", "Psychological", "Reincarnation", "Revenge",
    "Romance", "School Life", "Sci-Fi", "Seinen", "Shoujo", "Shounen", "Slice of Life", "Sports", "Supernatural",
    "Survival", "Thriller", "Time Travel", "Tragedy", "Video", "Webtoons", "Yaoi", "Yuri",
)

@Composable
fun GenreSearchScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val viewModel = metroViewModel<GenreSearchViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    val search = { genre: String ->
        focusManager.clearFocus()
        viewModel.search(genre)
    }

    Scaffold(
        topBar = { scrollBehavior ->
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                Box {
                    SearchToolbar(
                        searchQuery = state.query,
                        onChangeSearchQuery = { viewModel.updateQuery(it.orEmpty()) },
                        placeholderText = stringResource(MR.strings.genre_search_hint),
                        onSearch = search,
                        onClickCloseSearch = navigator::pop,
                        navigateUp = navigator::pop,
                        scrollBehavior = scrollBehavior,
                    )
                    if (state.isLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth(),
                        )
                    }
                }
                ContentWarningFilter(
                    selected = state.contentWarning,
                    onSelect = viewModel::filterByContentWarning,
                )
                if (state.total > 0) {
                    Text(
                        text = stringResource(MR.strings.genre_search_progress, state.searched, state.total),
                        modifier = Modifier.padding(
                            horizontal = MaterialTheme.padding.medium,
                            vertical = MaterialTheme.padding.extraSmall,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    ) { contentPadding ->
        when {
            state.genre == null -> GenreSuggestions(contentPadding = contentPadding, onSelect = search)
            state.isBlocked -> EmptyScreen(
                stringRes = MR.strings.genre_search_blocked,
                modifier = Modifier.padding(contentPadding),
            )
            state.videoSites.isNotEmpty() -> VideoSites(
                sites = state.videoSites,
                contentPadding = contentPadding,
                onClickSite = {
                    context.startActivity(WebViewActivity.newIntent(context, it.url, it.sourceId, it.name))
                },
            )
            state.mangas.isNotEmpty() -> GenreSearchResults(
                state = state,
                contentPadding = contentPadding,
                getManga = { viewModel.getManga(it) },
                onClickManga = { navigator.push(MangaRoute(it.id, true)) },
                onLoadMore = viewModel::loadMore,
            )
            state.isLoading -> LoadingScreen(Modifier.padding(contentPadding))
            else -> EmptyScreen(
                stringRes = MR.strings.no_results_found,
                modifier = Modifier.padding(contentPadding),
            )
        }
    }
}

@Composable
private fun GenreSuggestions(
    contentPadding: PaddingValues,
    onSelect: (String) -> Unit,
) {
    FlowRow(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = MaterialTheme.padding.medium),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        commonGenres.forEach { genre ->
            SuggestionChip(
                onClick = { onSelect(genre) },
                label = { Text(text = genre) },
            )
        }
    }
}

@Composable
private fun VideoSites(
    sites: List<GenreSearchViewModel.VideoSite>,
    contentPadding: PaddingValues,
    onClickSite: (GenreSearchViewModel.VideoSite) -> Unit,
) {
    LazyColumn(contentPadding = contentPadding) {
        items(items = sites, key = { it.sourceId }) { site ->
            BaseBrowseItem(
                onClickItem = { onClickSite(site) },
                icon = {
                    ExtensionIcon(extension = site.extension, modifier = Modifier.size(40.dp))
                },
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = MaterialTheme.padding.medium),
                ) {
                    Text(text = site.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = site.url,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                site.extension.contentWarning.label?.let { label ->
                    ExtensionPill(text = stringResource(label.title), color = label.color)
                }
            }
        }
    }
}

@Composable
private fun GenreSearchResults(
    state: GenreSearchViewModel.State,
    contentPadding: PaddingValues,
    getManga: @Composable (Manga) -> androidx.compose.runtime.State<Manga>,
    onClickManga: (Manga) -> Unit,
    onLoadMore: () -> Unit,
) {
    val gridState = rememberLazyGridState()
    val isNearEnd by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= gridState.layoutInfo.totalItemsCount - 12
        }
    }
    LaunchedEffect(isNearEnd, state.isLoading, state.mangas.size) {
        if (isNearEnd && state.hasMore && !state.isLoading) onLoadMore()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(110.dp),
        state = gridState,
        contentPadding = contentPadding + PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(CommonMangaItemDefaults.GridVerticalSpacer),
        horizontalArrangement = Arrangement.spacedBy(CommonMangaItemDefaults.GridHorizontalSpacer),
    ) {
        items(items = state.mangas, key = { it.id }) { initialManga ->
            val manga by getManga(initialManga)
            MangaComfortableGridItem(
                title = manga.title,
                coverData = MangaCover(
                    mangaId = manga.id,
                    sourceId = manga.source,
                    isMangaFavorite = manga.favorite,
                    url = manga.thumbnailUrl,
                    lastModified = manga.coverLastModified,
                ),
                coverAlpha = if (manga.favorite) CommonMangaItemDefaults.BrowseFavoriteCoverAlpha else 1f,
                coverBadgeStart = { InLibraryBadge(enabled = manga.favorite) },
                onClick = { onClickManga(manga) },
                onLongClick = { onClickManga(manga) },
            )
        }
    }
}
