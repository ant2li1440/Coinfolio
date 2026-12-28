package com.coinfolio.portfolio

import androidx.annotation.StringRes

/**
 * The sections of the app that have a row on the home page while they have something to show, in the order of the rows:
 * the name of the [page] each opens, its [title] and what it is about ([note]).
 */
enum class HomeSection(val page: String, @StringRes val title: Int, @StringRes val note: Int) {
    OTHER("other", R.string.other_assets, R.string.other_assets_about),
    STAKING("staking", R.string.staking, R.string.section_staking_note),
    NFT("nfts", R.string.nfts, R.string.section_nfts_note),
    UNLOCKS("unlocks", R.string.unlocks, R.string.section_unlocks_note),
}
