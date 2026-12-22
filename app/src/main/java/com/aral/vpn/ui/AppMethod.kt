package com.aral.vpn.ui

import androidx.annotation.StringRes
import com.aral.vpn.R

/**
 * The connection methods (apps) inside ARAL, listed in the top switcher.
 * Add a new entry here and the dropdown menu picks it up automatically.
 */
enum class AppMethod(
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int
) {
    ARAL(R.string.app_name, R.string.method_aral_sub),
    FOX(R.string.fox_title, R.string.fox_subtitle)
}
