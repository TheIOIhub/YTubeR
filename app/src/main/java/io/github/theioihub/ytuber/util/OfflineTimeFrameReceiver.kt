package io.github.theioihub.ytuber.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import io.github.theioihub.ytuber.extensions.toAndroidUri
import io.github.theioihub.ytuber.ui.interfaces.TimeFrameReceiver
import java.nio.file.Path

class OfflineTimeFrameReceiver(
    private val context: Context,
    private val videoSource: Path
) : TimeFrameReceiver() {
    private val metadataRetriever = MediaMetadataRetriever().apply {
        setDataSource(context, videoSource.toAndroidUri())
    }
    override suspend fun getFrameAtTime(position: Long): Bitmap? {
        return metadataRetriever.getFrameAtTime(position * 1000)
    }
}
