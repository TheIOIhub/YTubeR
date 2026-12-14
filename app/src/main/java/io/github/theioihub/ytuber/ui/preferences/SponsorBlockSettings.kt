package io.github.theioihub.ytuber.ui.preferences

import android.os.Bundle
import io.github.theioihub.ytuber.R
import io.github.theioihub.ytuber.ui.base.BasePreferenceFragment

class SponsorBlockSettings : BasePreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.sponsorblock_settings, rootKey)
    }
}
