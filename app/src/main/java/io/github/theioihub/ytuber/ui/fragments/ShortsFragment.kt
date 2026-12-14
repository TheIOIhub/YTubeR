package io.github.theioihub.ytuber.ui.fragments

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.databinding.FragmentShortsBinding
import io.github.theioihub.ytuber.ui.adapters.ShortsAdapter
import io.github.theioihub.ytuber.ui.models.ShortsViewModel

class ShortsFragment : Fragment(R.layout.fragment_shorts) {
    private var _binding: FragmentShortsBinding? = null
    private val binding get() = _binding!!

    private val shortsViewModel: ShortsViewModel by viewModels()
    private val shortsAdapter = ShortsAdapter()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        _binding = FragmentShortsBinding.bind(view)
        super.onViewCreated(view, savedInstanceState)

        val spanCount = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 3 else 2
        binding.shortsRV.layoutManager = GridLayoutManager(requireContext(), spanCount)
        binding.shortsRV.adapter = shortsAdapter
        binding.shortsRV.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                if (dy > 0 && !recyclerView.canScrollVertically(1)) {
                    shortsViewModel.loadMore()
                }
            }
        })

        shortsViewModel.shorts.observe(viewLifecycleOwner) { items ->
            shortsAdapter.submitList(items)
            updateEmptyState()
        }
        shortsViewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.progress.isVisible = isLoading
            updateEmptyState()
        }
    }

    override fun onResume() {
        super.onResume()
        shortsViewModel.loadShorts()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun updateEmptyState() {
        val items = shortsViewModel.shorts.value
        val isLoading = shortsViewModel.isLoading.value == true
        binding.emptyText.isVisible = !isLoading && items.isNullOrEmpty()
    }
}
