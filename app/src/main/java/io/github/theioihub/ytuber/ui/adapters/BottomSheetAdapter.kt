package io.github.theioihub.ytuber.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.ListAdapter
import io.github.theioihub.ytuber.databinding.BottomSheetItemBinding
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItem
import io.github.theioihub.ytuber.obj.bottomsheetitem.BottomSheetItemTitle
import io.github.theioihub.ytuber.ui.adapters.callbacks.DiffUtilItemCallback
import io.github.theioihub.ytuber.ui.extensions.setDrawables
import io.github.theioihub.ytuber.ui.viewholders.BottomSheetViewHolder

class BottomSheetAdapter(
    private val listener: (index: Int) -> Unit
) : ListAdapter<BottomSheetItem, BottomSheetViewHolder>(
    DiffUtilItemCallback()
) {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): BottomSheetViewHolder {
        val binding = BottomSheetItemBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return BottomSheetViewHolder(binding)
    }

    override fun onBindViewHolder(holder: BottomSheetViewHolder, position: Int) {
        val item = getItem(position)!!
        holder.binding.root.apply {
            val current = item.getCurrent()?.getText(context)
            val title = item.title.getText(context)
            text = if (current != null) "$title ($current)" else title
            isSelected = item.isSelected
            setDrawables(start = item.drawable)

            setOnClickListener {
                item.onClick.invoke()
                listener.invoke(position)
            }
        }
    }
}
