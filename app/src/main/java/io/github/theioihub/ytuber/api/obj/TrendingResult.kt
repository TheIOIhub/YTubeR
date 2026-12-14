package io.github.theioihub.ytuber.api.obj

data class TrendingResult(
    val streams: List<StreamItem>,
    val nextPage: String? = null
)
