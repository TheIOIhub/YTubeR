package io.github.theioihub.ytuber.repo

import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.enums.SyncServerType
import io.github.theioihub.ytuber.helpers.PreferenceHelper

object UserDataRepositoryHelper {
    private val loggedIn get() = PreferenceHelper.getToken().isNotBlank()
    val syncServerType: SyncServerType
        get() = when (PreferenceHelper.getString(PreferenceKeys.SYNC_SERVER_TYPE, "none")) {
            "piped" -> SyncServerType.PIPED
            "libretube" -> SyncServerType.LIBRETUBE
            else -> SyncServerType.NONE
        }

    @Deprecated("DO NOT use this directly, use the wrappers from PlaylistHelper and SubscriptionHelper instead!")
    val userDataRepository: UserDataRepository
        get() = when (syncServerType) {
            SyncServerType.PIPED -> PipedUserDataRepository()
            SyncServerType.LIBRETUBE -> LibreTubeSyncServerUserDataRepository()
            else -> LocalUserDataRepository()
        }

    @Deprecated("DO NOT use this directly, use the wrappers from SubscriptionHelper instead!")
    val feedRepository: FeedRepository
        get() = when (syncServerType to loggedIn) {
            SyncServerType.PIPED to true -> PipedAccountFeedRepository()
            else -> LocalFeedRepository()
        }
}