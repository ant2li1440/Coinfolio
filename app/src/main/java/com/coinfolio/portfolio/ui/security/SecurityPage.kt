package com.coinfolio.portfolio.ui.security

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.data.BuildOrigin
import com.coinfolio.portfolio.data.KeyPlace
import com.coinfolio.portfolio.data.LockDelay
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitButton
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.KitOptions
import com.coinfolio.portfolio.ui.kit.KitOverline
import com.coinfolio.portfolio.ui.kit.KitSpaced
import com.coinfolio.portfolio.ui.kit.KitSwitch
import com.coinfolio.portfolio.ui.kit.OptionColors
import com.coinfolio.portfolio.ui.kit.OptionRow
import java.util.function.BooleanSupplier

/**
 * The lock of the app as the page shows it: whether it is [on], after what [delay], and whether it is [possible];
 * [turned] counts how many times its switch was turned.
 */
data class LockState(val on: Boolean, val delay: LockDelay, val possible: Boolean, val turned: Int)

/**
 * What of the app others may see: whether nobody can take pictures of it ([noPictures]), and whether its widget and
 * notifications keep the amounts to themselves ([hidesOutside]).
 */
data class PrivacyState(val noPictures: Boolean, val hidesOutside: Boolean)

/** How this phone keeps the exchanges' keys ([place]) and whose build the app is ([origin]). */
data class ProtectionState(val place: KeyPlace, val origin: BuildOrigin)

/** The page's colours, [wrong] for what is not as it should be, and whether what is held shrinks ([motion]). */
class SecurityLook(val colors: KitColors, val options: OptionColors, val wrong: Int, val motion: BooleanSupplier)

/** What the page's controls do. */
interface SecurityActions {
    /** The switch of the lock was turned: the phone is asked for its owner before anything changes. */
    fun turnLock(on: Boolean)

    fun setDelay(delay: LockDelay)

    /** Opens the phone's own settings of its screen lock. */
    fun openPhoneLock()

    fun forbidPictures(on: Boolean)

    fun hideOutside(on: Boolean)
}

/** «Вход в приложение»: the switch of the lock, when the app locks itself, and what to do without a screen lock. */
@Composable
fun LockSection(state: LockState, look: SecurityLook, actions: SecurityActions) {
    val c = look.colors
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        KitOverline(appText(R.string.lock_section), c.muted)
        if (state.possible) {
            // Made anew each time it is turned: it goes back to where it was until the phone has recognised its owner.
            key(state.turned) {
                KitSwitch(appText(R.string.lock_switch), state.on, c.ink, actions::turnLock, Modifier.fillMaxWidth())
            }
        }
        KitSpaced(appText(R.string.lock_note), 13.sp, c.muted)
        when {
            !state.possible -> {
                KitSpaced(appText(R.string.lock_impossible), 13.sp, c.ink)
                KitButton(appText(R.string.lock_phone_settings), c, look.motion.asBoolean) { actions.openPhoneLock() }
            }
            state.on -> Delays(state.delay, look, actions)
        }
    }
}

/** When the app locks itself after it is left: at once, or after one, five or fifteen minutes. */
@Composable
private fun Delays(delay: LockDelay, look: SecurityLook, actions: SecurityActions) {
    val said = LockDelay.entries.map {
        if (it == LockDelay.AT_ONCE) appText(R.string.lock_at_once) else appText(R.string.lock_minutes, it.minutes)
    }
    KitSpaced(appText(R.string.lock_after), 13.sp, look.colors.ink)
    KitOptions(OptionRow(said, delay.ordinal, appText(R.string.lock_after_said)), look.options, look.motion) {
        actions.setDelay(LockDelay.entries[it])
    }
}

/** «Что видно другим»: pictures of the app's screens, and the amounts in its widget and notifications. */
@Composable
fun PrivacySection(state: PrivacyState, look: SecurityLook, actions: SecurityActions) {
    val c = look.colors
    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
        KitOverline(appText(R.string.privacy_section), c.muted)
        KitSwitch(appText(R.string.no_pictures_switch), state.noPictures, c.ink, actions::forbidPictures,
            Modifier.fillMaxWidth())
        KitSpaced(appText(R.string.no_pictures_note), 13.sp, c.muted)
        KitSwitch(appText(R.string.hide_outside_switch), state.hidesOutside, c.ink, actions::hideOutside,
            Modifier.fillMaxWidth())
        KitSpaced(appText(R.string.hide_outside_note), 13.sp, c.muted)
    }
}
