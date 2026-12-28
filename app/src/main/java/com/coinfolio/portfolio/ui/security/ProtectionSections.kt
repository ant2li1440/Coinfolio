package com.coinfolio.portfolio.ui.security

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.BuildOrigin
import com.coinfolio.portfolio.data.KeyPlace
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitButton
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced

/** «Как это защищено»: what the app keeps encrypted and where its key is, and whose build this is. */
@Composable
fun ProtectionSection(state: ProtectionState, look: SecurityLook) {
    val c = look.colors
    Column(Modifier.fillMaxWidth().padding(top = SECTION_GAP.dp)) {
        KitOverline(appText(R.string.protection_section), c.muted)
        val place = when (state.place) {
            KeyPlace.HARDWARE -> R.string.key_in_hardware
            KeyPlace.ANDROID -> R.string.key_in_android
            KeyPlace.UNKNOWN -> null
        }
        val kept = appText(R.string.keys_encrypted)
        KitSpaced(if (place == null) kept else kept + " " + appText(place), NOTE_SP.sp, c.muted)
        val foreign = state.origin == BuildOrigin.UNKNOWN
        KitSpaced(appText(origin(state.origin)), NOTE_SP.sp, if (foreign) look.wrong else c.muted)
        // The words that people who steal coins count on not being known.
        KitSpaced(appText(R.string.never_asked), NOTE_SP.sp, c.ink)
    }
}

@StringRes private fun origin(origin: BuildOrigin): Int = when (origin) {
    BuildOrigin.DEVELOPER -> R.string.build_developer
    BuildOrigin.STORE -> R.string.build_store
    BuildOrigin.TEST -> R.string.build_test
    BuildOrigin.UNKNOWN -> R.string.build_unknown
}

/** «Куда уходят данные»: who gets what from the app, in short, and the privacy policy with the names of all. */
@Composable
fun DataSection(look: SecurityLook, openPolicy: () -> Unit) {
    val c = look.colors
    Column(Modifier.fillMaxWidth().padding(top = SECTION_GAP.dp)) {
        KitOverline(appText(R.string.data_section), c.muted)
        for ((title, note) in GOES) {
            KitSpaced(appText(title), TITLE_SP.sp, c.ink, bold = true)
            KitSpaced(appText(note), NOTE_SP.sp, c.muted)
        }
        KitButton(appText(R.string.privacy_policy), c, look.motion.asBoolean) { openPolicy() }
    }
}

private const val SECTION_GAP = 24
private const val TITLE_SP = 14
private const val NOTE_SP = 13

/** Who gets something, and what. */
private val GOES = listOf(
    R.string.data_cloud to R.string.data_cloud_note,
    R.string.data_exchanges to R.string.data_exchanges_note,
    R.string.data_wallets to R.string.data_wallets_note,
    R.string.data_nfts to R.string.data_nfts_note,
    R.string.data_unlocks to R.string.data_unlocks_note,
    R.string.data_prices to R.string.data_prices_note,
    R.string.data_reports to R.string.data_reports_note,
)
