package io.github.theioihub.ytuber.util

import android.content.Context
import io.github.theioihub.ytuber.constants.PreferenceKeys
import io.github.theioihub.ytuber.helpers.NetworkHelper
import io.github.theioihub.ytuber.helpers.PreferenceHelper

object DataSaverMode {
    fun isEnabled(context: Context): Boolean {
        val pref = PreferenceHelper.getString(PreferenceKeys.DATA_SAVER_MODE, "disabled")
        return when (pref) {
            "enabled" -> true
            "disabled" -> false
            "metered" -> NetworkHelper.isNetworkMetered(context)
            else -> throw IllegalArgumentException()
        }
    }
}
