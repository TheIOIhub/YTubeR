package io.github.theioihub.ytuber.ui.viewholders

import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.databinding.AllCaughtUpRowBinding
import io.github.theioihub.ytuber.databinding.TrendingRowBinding

class VideoCardsViewHolder : RecyclerView.ViewHolder {
    var trendingRowBinding: TrendingRowBinding? = null
    var allCaughtUpBinding: AllCaughtUpRowBinding? = null

    constructor(binding: TrendingRowBinding) : super(binding.root) {
        trendingRowBinding = binding
    }

    constructor(binding: AllCaughtUpRowBinding) : super(binding.root) {
        allCaughtUpBinding = binding
    }
}
