package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.feed.Recommendations
import com.donnydon.podmax.data.net.PrivateFeeds
import com.donnydon.podmax.data.search.DirectoryPodcast
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.ScreenScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Feeds list their recommendations by address, mostly without a name, so names and artwork are
 * read from the top of each recommended feed once the listener opens this list.
 */
class RecommendedViewModel(private val container: AppContainer, private val podcastId: Long) : ViewModel() {
    var by by mutableStateOf("")
        private set
    var podcasts by mutableStateOf<List<DirectoryPodcast>>(emptyList())
        private set

    init {
        viewModelScope.launch {
            val podcast = container.db.podcastDao().get(podcastId) ?: return@launch
            by = podcast.title
            val feeds = Recommendations.decode(podcast.recommendations)
            podcasts = feeds.map {
                // Until its feed has been read (or if it can't be), a show goes by its host.
                val name = it.title ?: PrivateFeeds.display(it.feedUrl).toHttpUrlOrNull()?.host ?: "Podcast"
                DirectoryPodcast(name, "", it.feedUrl, artworkUrl = null, genre = null)
            }
            val gate = Semaphore(4)
            feeds.forEach { feed ->
                launch {
                    val read = gate.withPermit {
                        try {
                            container.repository.peek(feed.feedUrl, maxItems = 3)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    podcasts = podcasts.map {
                        if (it.feedUrl != feed.feedUrl) it else read ?: it.copy(author = "This feed couldn't be loaded")
                    }
                }
            }
        }
    }
}

@Composable
fun RecommendedScreen(podcastId: Long) {
    val c = LocalContainer.current
    val vm: RecommendedViewModel = viewModel { RecommendedViewModel(c, podcastId) }
    val follow = rememberFollowState()
    ScreenScaffold(title = "Recommended", showBack = true) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "about") {
                Text(
                    "Chosen by the makers of ${vm.by.ifBlank { "this podcast" }}, not by PodMax.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(vm.podcasts, key = { it.feedUrl }) { DirectoryRow(it, follow) }
        }
    }
}
