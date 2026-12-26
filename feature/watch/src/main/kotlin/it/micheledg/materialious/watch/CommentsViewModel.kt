package it.micheledg.materialious.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.Pager
import androidx.paging.PagingData
import androidx.paging.cachedIn
import it.micheledg.materialious.data.Comment
import it.micheledg.materialious.data.CommentSort
import it.micheledg.materialious.data.CommentsPage
import it.micheledg.materialious.network.BackendException
import it.micheledg.materialious.data.DataServices
import it.micheledg.materialious.data.DefaultPaging
import it.micheledg.materialious.data.KeyedPagingSource
import it.micheledg.materialious.data.donePagingData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** The comments of one video without its watch page: what the Shorts sheet reads. */
@OptIn(ExperimentalCoroutinesApi::class)
class CommentsViewModel(private val services: DataServices, private val videoId: String) : ViewModel() {
    private val _sort = MutableStateFlow(CommentSort.Top)
    val sort: StateFlow<CommentSort> = _sort.asStateFlow()

    private val _info = MutableStateFlow(CommentsInfo())
    val info: StateFlow<CommentsInfo> = _info.asStateFlow()

    val comments: Flow<PagingData<Comment>> = _sort
        .flatMapLatest { sort ->
            Pager(DefaultPaging) {
                KeyedPagingSource<String, Comment>("") { token ->
                    val page = services.commentsOf(videoId, sort, token)
                    // Only the first page carries the count.
                    if (token.isEmpty()) _info.value = CommentsInfo(page.commentCount)
                    page.comments to page.continuation
                }
            }.flow
        }
        .cachedIn(viewModelScope)

    /** The replies under [parent], paged by the continuation the comment came with. */
    fun repliesOf(parent: Comment): Flow<PagingData<Comment>> {
        val first = parent.replies?.continuation.orEmpty()
        if (first.isEmpty()) return flowOf(donePagingData())
        return Pager(DefaultPaging) {
            KeyedPagingSource<String, Comment>(first) { token ->
                val page = services.invidious.comments(videoId, _sort.value, token)
                page.comments to page.continuation
            }
        }.flow.cachedIn(viewModelScope)
    }

    fun setSort(sort: CommentSort) { _sort.value = sort }

    companion object {
        fun factory(services: DataServices, videoId: String): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = CommentsViewModel(services, videoId) as T
        }
    }
}

/** A page of comments, the first for an empty [token]. "Comments not found." (404) is a video that has them switched off. */
internal suspend fun DataServices.commentsOf(videoId: String, sort: CommentSort, token: String): CommentsPage = try {
    invidious.comments(videoId, sort, token.ifEmpty { null })
} catch (e: BackendException) {
    if (e.code == 404 && token.isEmpty()) CommentsPage(0, emptyList(), null) else throw e
}

/** The comments of [videoId] in a bottom sheet, read when it opens. */
@androidx.compose.runtime.Composable
fun VideoCommentsSheet(
    services: DataServices,
    videoId: String,
    onDismiss: () -> Unit,
    viewModel: CommentsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "comments:$videoId", factory = CommentsViewModel.factory(services, videoId)),
) {
    val sort = viewModel.sort.collectAsStateWithLifecycle().value
    val info = viewModel.info.collectAsStateWithLifecycle().value
    CommentsSheet(
        comments = viewModel.comments.collectAsLazyPagingItems(), sort = sort, count = info.count, onSort = viewModel::setSort,
        repliesOf = viewModel::repliesOf, onSeek = null, onDismiss = onDismiss,
    )
}
