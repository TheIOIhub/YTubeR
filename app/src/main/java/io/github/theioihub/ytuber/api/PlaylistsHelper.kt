package io.github.theioihub.ytuber.api

import io.github.theioihub.ytuber.api.obj.Playlist
import io.github.theioihub.ytuber.api.obj.Playlists
import io.github.theioihub.ytuber.api.obj.StreamItem
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.enums.PlaylistType
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.obj.PipedImportPlaylist
import io.github.theioihub.ytuber.repo.UserDataRepository
import io.github.theioihub.ytuber.repo.UserDataRepositoryHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

object PlaylistsHelper {
    const val MAX_CONCURRENT_IMPORT_CALLS = 5

    @Suppress("DEPRECATION")
    private val userDataRepository: UserDataRepository get() = UserDataRepositoryHelper.userDataRepository

    suspend fun getPlaylists(): List<Playlists> = withContext(Dispatchers.IO) {
        val playlists = userDataRepository.getPlaylists()
        sortPlaylists(playlists)
    }

    private fun sortPlaylists(playlists: List<Playlists>): List<Playlists> {
        return when (
            PreferenceHelper.getString(PreferenceKeys.PLAYLISTS_ORDER, "creation_date")
        ) {
            "creation_date" -> playlists
            "creation_date_reversed" -> playlists.reversed()
            "alphabetic" -> playlists.sortedBy { it.name?.lowercase() }
            "alphabetic_reversed" -> playlists.sortedBy { it.name?.lowercase() }
                .reversed()

            else -> playlists
        }
    }

    suspend fun getPlaylist(playlistId: String, playlistType: PlaylistType): Playlist {
        // load locally stored playlists with the auth api
        return when (playlistType) {
            PlaylistType.PUBLIC -> MediaServiceRepository.instance.getPlaylist(playlistId)
            else -> userDataRepository.getPlaylist(playlistId)
        }
    }

    suspend fun getAllPlaylistsWithVideos(playlistIds: List<String>? = null): List<Playlist> {
        return withContext(Dispatchers.IO) {
            (playlistIds ?: getPlaylists().map { it.id!! })
                .map { async { getPlaylist(it, getPlaylistType(it)) } }
                .awaitAll()
        }
    }

    suspend fun createPlaylist(playlistName: String) =
        userDataRepository.createPlaylist(playlistName)

    suspend fun addToPlaylist(playlistId: String, vararg videos: StreamItem) =
        withContext(Dispatchers.IO) {
            userDataRepository.addToPlaylist(playlistId, *videos)
        }

    suspend fun renamePlaylist(playlistId: String, newName: String) =
        userDataRepository.renamePlaylist(playlistId, newName)

    suspend fun changePlaylistDescription(playlistId: String, newDescription: String) =
        userDataRepository.changePlaylistDescription(playlistId, newDescription)

    suspend fun removeFromPlaylist(playlistId: String, videoId: String, index: Int) =
        userDataRepository.removeFromPlaylist(playlistId, videoId, index)

    suspend fun importPlaylists(playlists: List<PipedImportPlaylist>) =
        userDataRepository.importPlaylists(playlists)

    suspend fun clonePlaylist(playlistId: String) = userDataRepository.clonePlaylist(playlistId)
    suspend fun deletePlaylist(playlistId: String) = userDataRepository.deletePlaylist(playlistId)

    // TODO: remove this and pass the type information down instead
    private fun isYouTubePlaylist(playlistId: String) = playlistId.startsWith("PL") && playlistId.length == 34
    fun getPlaylistType(playlistId: String) = if (isYouTubePlaylist(playlistId)) PlaylistType.PUBLIC else PlaylistType.PRIVATE
}
