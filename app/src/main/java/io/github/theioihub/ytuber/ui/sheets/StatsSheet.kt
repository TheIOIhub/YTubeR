package io.github.theioihub.ytuber.ui.sheets

import android.os.Bundle
import android.view.View
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.constants.IntentData
import io.github.theioihub.ytuber.databinding.DialogStatsBinding
import io.github.theioihub.ytuber.extensions.parcelable
import io.github.theioihub.ytuber.helpers.ClipboardHelper
import io.github.theioihub.ytuber.obj.VideoStats

class StatsSheet : ExpandedBottomSheet(R.layout.dialog_stats) {
    private lateinit var stats: VideoStats

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        stats = arguments?.parcelable(IntentData.videoStats)!!
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = DialogStatsBinding.bind(view)
        binding.videoId.setText(stats.videoId)
        binding.videoIdCopy.setEndIconOnClickListener {
            ClipboardHelper.save(requireContext(), "text", stats.videoId)
        }
        binding.videoInfo.setText(stats.videoInfo)
        binding.audioInfo.setText(stats.audioInfo)
        binding.videoQuality.setText(stats.videoQuality)
    }
}
