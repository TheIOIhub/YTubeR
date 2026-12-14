package io.github.theioihub.ytuber.ui.fragments

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import io.github.theioihub.ytuber.api.ShortsSourceKind
import io.github.theioihub.ytuber.api.obj.Streams
import io.github.theioihub.ytuber.api.selectShortsSourceKind
import io.github.theioihub.ytuber.helpers.PlayerHelper
import io.github.theioihub.ytuber.player.SabrMediaSource
import io.github.theioihub.ytuber.player.manifest.SabrManifest
import io.github.theioihub.ytuber.util.YoutubeHlsPlaylistParser

/**
 * Builds the playback source for one short, mirroring the source order of
 * `OnlinePlayerService.setStreamSource` (SABR → generated DASH → HLS)
 * without the service's subtitle merging. Returns null when the streams
 * offer no playable source.
 */
fun buildShortsMediaSource(context: Context, videoId: String, streams: Streams): MediaSource? =
    when (selectShortsSourceKind(streams)) {
        ShortsSourceKind.SABR -> SabrMediaSource.Factory(SabrManifest(videoId, streams))
            .createMediaSource(MediaItem.fromUri(streams.serverAbrStreamingUrl!!.toUri()))

        ShortsSourceKind.DASH -> {
            val dashUri = PlayerHelper.createDashSource(
                streams.copy(
                    videoStreams = streams.videoStreams.filter {
                        it.url?.startsWith("sabr://") != true
                    }
                ),
                context
            )
            val mediaItem = MediaItem.Builder()
                .setUri(dashUri)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .build()
            DashMediaSource.Factory(DefaultHttpDataSource.Factory())
                .createMediaSource(mediaItem)
        }

        ShortsSourceKind.HLS -> {
            val factory = HlsMediaSource.Factory(DefaultDataSource.Factory(context))
                .setPlaylistParserFactory(YoutubeHlsPlaylistParser.Factory())
            val mediaItem = MediaItem.Builder()
                .setUri(streams.hls!!.toUri())
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .build()
            factory.createMediaSource(mediaItem)
        }

        ShortsSourceKind.NONE -> null
    }
