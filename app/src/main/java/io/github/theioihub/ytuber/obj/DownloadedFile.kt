package io.github.theioihub.ytuber.obj

import android.graphics.Bitmap
import io.github.theioihub.ytuber.api.obj.Streams

data class DownloadedFile(
    val name: String,
    val size: Long,
    var metadata: Streams? = null,
    var thumbnail: Bitmap? = null
)
