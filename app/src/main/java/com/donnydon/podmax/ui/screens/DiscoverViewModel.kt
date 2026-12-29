package com.donnydon.podmax.ui.screens

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.donnydon.podmax.data.search.Category
import com.donnydon.podmax.data.search.Countries
import com.donnydon.podmax.data.search.DirectoryEpisode
import com.donnydon.podmax.data.search.DirectoryPodcast
import com.donnydon.podmax.data.search.PodcastDirectory
import com.donnydon.podmax.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Something that is fetched: on its way, there, or failed. */
sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data object Failed : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
}

enum class SearchKind(val label: String) { PODCASTS("Podcasts"), EPISODES("Episodes") }

class DiscoverViewModel(
    private val directory: PodcastDirectory,
    private val settings: SettingsRepository,
) : ViewModel() {
    var query by mutableStateOf("")
    var kind by mutableStateOf(SearchKind.PODCASTS)
        private set

    /** The words the results are for, or null while the charts are showing. */
    var searched by mutableStateOf<String?>(null)
        private set
    var podcasts by mutableStateOf<Loadable<List<DirectoryPodcast>>>(Loadable.Loading)
        private set
    var episodes by mutableStateOf<Loadable<List<DirectoryEpisode>>>(Loadable.Loading)
        private set

    var country by mutableStateOf(Countries.resolve(null))
        private set
    var category by mutableStateOf<Category?>(null)
        private set
    var chart by mutableStateOf<Loadable<List<DirectoryPodcast>>>(Loadable.Loading)
        private set

    private val charts = HashMap<Pair<String, Category?>, List<DirectoryPodcast>>()
    private var chartJob: Job? = null
    private var searchJob: Job? = null
    private var podcastsFor: String? = null
    private var episodesFor: String? = null

    init {
        viewModelScope.launch {
            settings.settings.filter { it.loaded }.map { Countries.resolve(it.directoryCountry) }.distinctUntilChanged().collect {
                country = it
                loadChart()
                podcastsFor = null
                episodesFor = null
                if (searched != null) loadResults()
            }
        }
    }

    fun choose(category: Category?) {
        this.category = category
        loadChart()
    }

    fun chooseCountry(code: String?) {
        viewModelScope.launch { settings.setDirectoryCountry(code) }
    }

    fun loadChart() {
        chartJob?.cancel()
        val key = country to category
        charts[key]?.let {
            chart = Loadable.Ready(it)
            return
        }
        chart = Loadable.Loading
        chartJob = viewModelScope.launch {
            chart = load("Chart") { directory.top(key.first, key.second).also { if (it.isNotEmpty()) charts[key] = it } }
        }
    }

    fun search() {
        val words = query.trim()
        if (words.isEmpty()) return
        if (words == searched) return retry()
        searched = words
        loadResults()
    }

    /** Searches for the same words again. */
    fun retry() {
        if (kind == SearchKind.PODCASTS) podcastsFor = null else episodesFor = null
        loadResults()
    }

    fun show(kind: SearchKind) {
        this.kind = kind
        loadResults()
    }

    fun clear() {
        searchJob?.cancel()
        query = ""
        searched = null
        podcastsFor = null
        episodesFor = null
    }

    /** Searches for what's on screen now; the other kind only when the listener switches to it. */
    private fun loadResults() {
        val words = searched ?: return
        val place = country
        when (kind) {
            SearchKind.PODCASTS -> {
                if (podcastsFor == words) return
                searchJob?.cancel()
                podcasts = Loadable.Loading
                searchJob = viewModelScope.launch {
                    podcasts = load("Search") { directory.search(words, place) }
                    podcastsFor = words
                }
            }
            SearchKind.EPISODES -> {
                if (episodesFor == words) return
                searchJob?.cancel()
                episodes = Loadable.Loading
                searchJob = viewModelScope.launch {
                    episodes = load("Episode search") { directory.searchEpisodes(words, place) }
                    episodesFor = words
                }
            }
        }
    }

    private suspend fun <T> load(what: String, block: suspend () -> T): Loadable<T> = try {
        Loadable.Ready(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Discover", "$what failed", e)
        Loadable.Failed
    }
}
