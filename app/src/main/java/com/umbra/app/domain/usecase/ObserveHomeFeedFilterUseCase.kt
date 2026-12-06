package com.umbra.app.domain.usecase

import com.umbra.app.domain.feed.FeedFilter
import com.umbra.app.domain.feed.homeFeedFilter
import com.umbra.app.domain.repository.FeedRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The filter Home follows: the active filters merged, scoped by the chosen feed source. The feed
 * query, its relay subscription and the app-level session all read it, so they can't disagree.
 */
class ObserveHomeFeedFilterUseCase @Inject constructor(
    private val feedRepository: FeedRepository
) {
    operator fun invoke(): Flow<FeedFilter> =
        combine(feedRepository.getActiveFilters(), feedRepository.observeFeedSource(), ::homeFeedFilter)
            .distinctUntilChanged()
}
