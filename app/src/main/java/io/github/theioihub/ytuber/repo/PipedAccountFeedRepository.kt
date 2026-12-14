package io.github.theioihub.ytuber.repo

import io.github.theioihub.ytuber.api.RetrofitInstance
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.helpers.PreferenceHelper

class PipedAccountFeedRepository : FeedRepository {
    override suspend fun getFeed(
        refresh: FeedRefresh,
        onProgressUpdate: (FeedProgress) -> Unit
    ): List<StreamItem> {
        val token = PreferenceHelper.getToken()

        return RetrofitInstance.pipedAuthApi.getFeed(token)
    }
}