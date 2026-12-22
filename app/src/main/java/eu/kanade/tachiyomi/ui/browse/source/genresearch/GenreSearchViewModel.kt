package eu.kanade.tachiyomi.ui.browse.source.genresearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.extension.interactor.GetExtensionsByType
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.util.ExtensionLoader
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.domain.extension.model.ContentWarning
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.model.legacyLang
import kotlin.time.Duration.Companion.seconds

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class GenreSearchViewModel(
    private val preferences: SourcePreferences,
    private val extensionManager: ExtensionManager,
    private val getExtensions: GetExtensionsByType,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
) : ViewModel() {

    val state: StateFlow<State>
        field = MutableStateFlow<State>(State())

    // Everything a search launches, so that a new one can stop it
    private var searchScope: CoroutineScope? = null

    @Volatile
    private var session: Session? = null

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { value = it }
        }
    }

    fun updateQuery(query: String) {
        state.update { it.copy(query = query) }
    }

    fun filterByContentWarning(contentWarning: ContentWarning?) {
        state.update { it.copy(contentWarning = contentWarning) }
        state.value.genre?.let(::search)
    }

    fun search(query: String) {
        val genre = query.trim()
        if (genre.isEmpty()) return

        searchScope?.cancel()
        session = null

        val contentWarning = state.value.contentWarning
        val isBlocked = isBlockedGenre(genre)
        state.value = State(
            query = genre,
            genre = genre,
            contentWarning = contentWarning,
            isBlocked = isBlocked,
            isLoading = !isBlocked,
        )
        if (isBlocked) return

        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob(viewModelScope.coroutineContext.job))
        searchScope = scope
        scope.launch {
            val targets = getTargets(contentWarning)
            val newSession = Session(genre, targets)
            session = newSession
            state.update { it.copy(total = targets.size) }
            if (targets.isEmpty()) state.update { it.copy(isLoading = false) }
            scope.startWorkers(newSession)
        }
    }

    /**
     * Continues with the sources not searched yet, then with further pages of those that were.
     */
    fun loadMore() {
        val current = session ?: return
        if (!current.raiseGoal()) return
        publish(current)
        searchScope?.startWorkers(current)
    }

    private fun CoroutineScope.startWorkers(session: Session) {
        repeat(PARALLEL_SEARCHES) { launch { work(session) } }
    }

    private suspend fun getTargets(contentWarning: ContentWarning?): List<Target> {
        if (extensionManager.availableExtensionsFlow.first().isEmpty()) {
            extensionManager.findAvailableExtensions()
        }
        val extensions = withTimeoutOrNull(3.seconds) {
            getExtensions.subscribe().first { it.available.isNotEmpty() }
        } ?: getExtensions.subscribe().first()

        val enabledLanguages = preferences.enabledLanguages.get()
        val disabledSources = preferences.disabledSources.get()

        val installed = (extensions.loaded + extensions.updates.filterIsInstance<Extension.Loaded>())
            .filter { contentWarning == null || it.contentWarning == contentWarning }
            .flatMap { extension ->
                extension.sources
                    .filter { it.legacyLang in enabledLanguages && "${it.id}" !in disabledSources }
                    .map { source -> Target(extension.contentWarning, getSource = { source }) }
            }
        val available = extensions.available
            .filter { contentWarning == null || it.contentWarning == contentWarning }
            .filter { it.libVersion in ExtensionLoader.SUPPORTED_LIB_VERSIONS }
            .map { extension ->
                Target(
                    contentWarning = extension.contentWarning,
                    getSource = {
                        val sourceId = extensionManager.previewExtension(extension)
                        checkNotNull(extensionManager.getPreviewSource(sourceId))
                    },
                )
            }
        return installed + available
    }

    private suspend fun work(session: Session) {
        while (true) {
            val target = session.next() ?: break
            var nextTarget: Target? = null
            try {
                nextTarget = withTimeoutOrNull(SOURCE_TIMEOUT) { searchTarget(session, target) }
            } catch (e: Throwable) {
                // Only stop if this search was cancelled, and not something within the extension
                currentCoroutineContext().ensureActive()
                // Extensions can fail in any way, which shouldn't keep the others from being searched
                logcat(LogPriority.WARN, e) { "Genre search failed for a source" }
            } finally {
                session.finish(target, nextTarget)
            }
            publish(session)
        }
    }

    /**
     * @return what to search next in the same source, or null if there's nothing left.
     */
    private suspend fun searchTarget(session: Session, target: Target): Target? {
        val source = target.getSource()
        val filters = target.filters ?: getFilters(source, session.genre) ?: return null

        val page = source.getSearchManga(target.page, "", filters)
        val mangas = page.mangas
            .filter { target.contentWarning == ContentWarning.SAFE || !it.isBlocked() }
            .map { it.toDomainManga(source.id) }
            .filter { session.isNewTitle(it.title) }
        if (mangas.isNotEmpty()) {
            session.addResults(networkToLocalManga(mangas))
        }

        return target.copy(page = target.page + 1, filters = filters)
            .takeIf { page.hasNextPage && page.mangas.isNotEmpty() }
    }

    private suspend fun getFilters(source: Source, genre: String): FilterList? {
        repeat(FILTER_ATTEMPTS) {
            val filters = source.getFilterList()
            if (selectGenre(filters, genre)) return filters

            // Some sources fetch their genres in the background, and ask to reset the filters until then
            val isFetchingGenres = filters.any { it is Filter.Header && it.name.contains("reset", ignoreCase = true) }
            if (!isFetchingGenres) return null
            delay(2.seconds)
        }
        return null
    }

    private fun SManga.isBlocked(): Boolean {
        val names = genre.orEmpty().split(",") + title.split(" ")
        return names.any(::isBlockedGenre)
    }

    private fun publish(session: Session) {
        if (this.session !== session) return
        val progress = session.progress()
        state.update {
            // A new search may have replaced this one in the meantime
            if (this.session !== session) return@update it
            it.copy(
                mangas = progress.mangas,
                searched = progress.searched,
                isLoading = progress.isLoading,
                hasMore = progress.hasMore,
            )
        }
    }

    private data class Target(
        val contentWarning: ContentWarning,
        val getSource: suspend () -> Source,
        val page: Int = 1,
        val filters: FilterList? = null,
    )

    /**
     * One search over many sources. Only as many are searched as it takes to reach [goal], which moves on
     * as the user scrolls, since searching all of them at once would mean hundreds of requests.
     */
    private class Session(val genre: String, targets: List<Target>) {
        private val queue = ArrayDeque(targets)
        private val titles = HashSet<String>()
        private var mangas = emptyList<Manga>()
        private var searched = 0
        private var inFlight = 0
        private var goal = RESULTS_PER_LOAD

        @Synchronized
        fun next(): Target? {
            if (mangas.size >= goal) return null
            return queue.removeFirstOrNull()?.also { inFlight++ }
        }

        @Synchronized
        fun finish(target: Target, next: Target?) {
            inFlight--
            if (target.page == 1) searched++
            next?.let(queue::addLast)
        }

        @Synchronized
        fun isNewTitle(title: String) = titles.add(title.trim().lowercase().replace(whitespace, " "))

        @Synchronized
        fun addResults(results: List<Manga>) {
            mangas = (mangas + results).distinctBy { it.id }
        }

        @Synchronized
        fun raiseGoal(): Boolean {
            if (mangas.size < goal) return false
            goal = mangas.size + RESULTS_PER_LOAD
            return true
        }

        @Synchronized
        fun progress(): Progress {
            val hasMore = queue.isNotEmpty() || inFlight > 0
            return Progress(mangas, searched, isLoading = hasMore && mangas.size < goal, hasMore = hasMore)
        }

        private companion object {
            val whitespace = Regex("\\s+")
        }
    }

    private class Progress(
        val mangas: List<Manga>,
        val searched: Int,
        val isLoading: Boolean,
        val hasMore: Boolean,
    )

    @Immutable
    data class State(
        val query: String = "",
        val genre: String? = null,
        val contentWarning: ContentWarning? = null,
        val mangas: List<Manga> = emptyList(),
        val searched: Int = 0,
        val total: Int = 0,
        val isLoading: Boolean = false,
        val hasMore: Boolean = false,
        val isBlocked: Boolean = false,
    )

    private companion object {
        const val PARALLEL_SEARCHES = 8
        const val RESULTS_PER_LOAD = 60
        const val FILTER_ATTEMPTS = 3
        val SOURCE_TIMEOUT = 30.seconds
    }
}
