package io.github.theioihub.ytuber.ui.sheets

import android.os.Bundle
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import androidx.annotation.LayoutRes
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.databinding.BottomSheetBinding
import io.github.theioihub.ytuber.extensions.dpToPx
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItem
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItemTitle
import io.github.theioihub.ytuber.ui.adapters.BottomSheetAdapter
import io.github.theioihub.ytuber.ui.extensions.onSystemInsets
import kotlinx.coroutines.launch


open class BaseBottomSheet(@LayoutRes layoutResId: Int = R.layout.bottom_sheet) : ExpandedBottomSheet(layoutResId) {

    private var title: String? = null
    private lateinit var items: List<BottomSheetItem>
    private lateinit var listener: (index: Int) -> Unit

    private lateinit var adapter: BottomSheetAdapter

    protected var autoDismiss: Boolean = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = BottomSheetBinding.bind(view)

        if (title != null) {
            binding.bottomSheetTitleLayout.isVisible = true

            binding.bottomSheetTitle.text = title
            binding.bottomSheetTitle.textSize = titleTextSize
            binding.bottomSheetTitle.updateLayoutParams<MarginLayoutParams> {
                marginStart = titleMargin
                marginEnd = titleMargin
            }
        }

        binding.optionsRecycler.layoutManager = LinearLayoutManager(requireContext())

        adapter = BottomSheetAdapter(listener)
        adapter.submitList(items)
        binding.optionsRecycler.adapter = adapter

        // add bottom padding to the list, to ensure that the last item is not overlapped by the system bars
        binding.optionsRecycler.onSystemInsets { v, systemInsets ->
            v.setPadding(
                v.paddingLeft,
                v.paddingTop,
                v.paddingRight,
                systemInsets.bottom
            )
        }

    }

    fun setItems(
        items: List<BottomSheetItem>,
        listener: (suspend (index: Int) -> Unit)?
    ) = apply {
        this.items = items.toList()

        val wrappedListener: (Int) -> Unit = wrapped@{ index ->
            val displayedItems = if (::adapter.isInitialized) adapter.currentList else this.items
            val selectedItem = displayedItems.getOrNull(index) ?: return@wrapped
            val resolvedIndex = this.items.indexOf(selectedItem).takeIf { it >= 0 } ?: index
            if (resolvedIndex !in this.items.indices) return@wrapped

            lifecycleScope.launch {
                dialog?.hide()
                listener?.invoke(resolvedIndex)
                runCatching {
                    if (autoDismiss) dismiss()
                }
            }
        }

        this.listener = wrappedListener
        if (::adapter.isInitialized) {
            adapter.listener = wrappedListener
            adapter.submitList(this.items)
        }
    }

    fun setTitle(title: String?) {
        this.title = title
    }

    fun setSimpleItems(
        titles: List<String>,
        preselectedItem: String? = null,
        listener: (suspend (index: Int) -> Unit)?
    ) = apply {
        setItems(titles.map {
            BottomSheetItem(
                BottomSheetItemTitle.Text(it),
                isSelected = it == preselectedItem
            )
        }, listener = listener)
    }

    companion object {
        private val titleTextSize = 7f.dpToPx().toFloat()
        private val titleMargin = 24f.dpToPx()
    }
}
