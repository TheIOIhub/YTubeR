package io.github.theioihub.ytuber.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.recyclerview.widget.RecyclerView
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.databinding.AppIconItemBinding
import io.github.theioihub.ytuber.helpers.PreferenceHelper
import io.github.theioihub.ytuber.helpers.ThemeHelper
import io.github.theioihub.ytuber.ui.viewholders.IconsSheetViewHolder

class IconsSheetAdapter : RecyclerView.Adapter<IconsSheetViewHolder>() {
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): IconsSheetViewHolder {
        val binding = AppIconItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return IconsSheetViewHolder(binding)
    }

    override fun getItemCount() = availableIcons.size

    override fun onBindViewHolder(holder: IconsSheetViewHolder, position: Int) {
        val appIcon = availableIcons[position]
        holder.binding.apply {
            iconIV.setImageResource(appIcon.iconResource)
            iconName.text = root.context.getString(appIcon.nameResource)
            root.setOnClickListener {
                PreferenceHelper.putString(PreferenceKeys.APP_ICON, appIcon.activityAlias)
                ThemeHelper.changeIcon(root.context, appIcon.activityAlias)
            }
        }
    }

    companion object {
        sealed class AppIcon(
            @StringRes val nameResource: Int,
            @DrawableRes val iconResource: Int,
            val activityAlias: String
        ) {
            object Default :
                AppIcon(R.string.icon_nova, R.mipmap.ic_launcher, "Default")

            object Bubble :
                AppIcon(R.string.icon_bubble, R.mipmap.ic_bubble, "IconBubble")

            object Mint :
                AppIcon(R.string.icon_mint, R.mipmap.ic_mint, "IconMint")

            object Sunset :
                AppIcon(R.string.icon_sunset, R.mipmap.ic_sunset, "IconSunset")

            object Rose :
                AppIcon(R.string.icon_rose, R.mipmap.ic_rose, "IconRose")

            object Slate :
                AppIcon(R.string.icon_slate, R.mipmap.ic_slate, "IconSlate")

            object Amber :
                AppIcon(R.string.icon_amber, R.mipmap.ic_amber, "IconAmber")

            object Ocean :
                AppIcon(R.string.icon_ocean, R.mipmap.ic_ocean, "IconOcean")

            object Lilac :
                AppIcon(R.string.icon_lilac, R.mipmap.ic_lilac, "IconLilac")
        }

        val availableIcons = listOf(
            AppIcon.Default,
            AppIcon.Bubble,
            AppIcon.Mint,
            AppIcon.Sunset,
            AppIcon.Rose,
            AppIcon.Slate,
            AppIcon.Amber,
            AppIcon.Ocean,
            AppIcon.Lilac
        )
    }
}
