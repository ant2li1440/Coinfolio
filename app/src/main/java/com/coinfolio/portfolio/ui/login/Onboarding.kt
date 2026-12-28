package com.coinfolio.portfolio.ui.login

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.AppContainer
import com.coinfolio.portfolio.AuroraTheme
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.VogueType
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.FIGURE_SPACING
import com.coinfolio.portfolio.ui.kit.KitCheck
import com.coinfolio.portfolio.ui.kit.spaced

/**
 * Whether usage statistics are sent, as the settings keep it ([read], [write]): the last card's check box. Read once,
 * when first shown; a change is written at once.
 */
class UsageChoice(private val read: () -> Boolean, private val write: (Boolean) -> Unit) {
    private val on by lazy { mutableStateOf(read()) }

    /** Read in a composition, it recomposes on a change. */
    val chosen: Boolean get() = on.value

    fun choose(value: Boolean) {
        write(value)
        on.value = value
    }
}

/**
 * The three cards shown in place of the sign-in card until they are seen once: what the app does, how a portfolio
 * gets its records, and what stays private, where the user may agree to send usage statistics ([usage]). Seen once on
 * this phone, or once anyone has signed in on it, they are not shown again; clearing the app's data shows them again.
 */
class Onboarding(private val prefs: SharedPreferences, val usage: UsageChoice = UsageChoice({ false }) {}) {
    private val shown = mutableIntStateOf(if (prefs.getBoolean(SEEN, false)) CARDS else 0)

    /** The card shown, from 0; [CARDS] once they were seen. Read in a composition, it recomposes on a change. */
    val card: Int get() = shown.intValue

    val seen: Boolean get() = card >= CARDS

    /** «Далее»: the next card, or the sign-in card after the last. */
    fun next() {
        if (card + 1 >= CARDS) finish() else shown.intValue = card + 1
    }

    /** «Пропустить», the last card's «Начать», or a sign-in: the cards are not shown again. */
    fun finish() {
        if (seen) return
        shown.intValue = CARDS
        prefs.edit().putBoolean(SEEN, true).apply()
    }

    companion object {
        const val CARDS = 3

        /** Where it is kept that the cards were seen. */
        const val PREFS = "coinfolio_onboarding_v1"
        private const val SEEN = "seen"

        @JvmStatic fun of(context: Context): Onboarding {
            val settings = AppContainer.of(context).settings
            return Onboarding(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                UsageChoice(settings::usageStatsOn, settings::setUsageStats))
        }
    }
}

/** The least height of the row of the check box, in dp. */
private const val CHECK_DP = 48

/** The title and lines of each card, in order. */
private val CARD_TEXTS = listOf(
    R.string.onboarding_what_title to listOf(R.string.onboarding_what_1, R.string.onboarding_what_2,
        R.string.onboarding_what_3),
    R.string.onboarding_add_title to listOf(R.string.onboarding_add_1, R.string.onboarding_add_2,
        R.string.onboarding_add_3),
    R.string.onboarding_private_title to listOf(R.string.onboarding_private_1, R.string.onboarding_private_2,
        R.string.onboarding_private_3),
)

/**
 * The card [onboarding] shows, in the sign-in card's place and look: «1 из 3», its title and lines, then «Далее» and
 * «Пропустить»; the last card has the check box «Отправлять статистику использования» (unchecked until the user
 * checks it) with what it sends, «Политика конфиденциальности» ([privacy]) and «Начать».
 */
@Composable
fun OnboardingCard(onboarding: Onboarding, p: AuroraTheme.Palette, privacy: () -> Unit) {
    val card = onboarding.card.coerceIn(0, Onboarding.CARDS - 1)
    val (title, lines) = CARD_TEXTS[card]
    val last = card == Onboarding.CARDS - 1
    val muted = loginMuted(p)
    LoginCardFrame(p) {
        Text(appText(R.string.onboarding_card_of, card + 1, Onboarding.CARDS), style = VogueType.text(13.sp),
            color = Color(muted), modifier = Modifier.padding(vertical = 2.dp))
        Text(appText(title),
            style = VogueType.figure(29.sp, FontWeight.SemiBold).copy(letterSpacing = spaced(FIGURE_SPACING.em)),
            color = Color(p.text), modifier = Modifier.padding(vertical = 5.dp))
        Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (line in lines) Text(appText(line), style = VogueType.text(14.sp), color = Color(muted))
        }
        if (last) {
            KitCheck(appText(R.string.send_usage_stats), onboarding.usage.chosen, p.text, CHECK_DP) {
                onboarding.usage.choose(it)
            }
            Text(appText(R.string.onboarding_usage_note), style = VogueType.text(13.sp), color = Color(muted),
                modifier = Modifier.padding(bottom = 6.dp))
            OutlinedLoginButton(appText(R.string.privacy_policy_full), true, p, "onboarding.privacy", privacy)
        }
        PrimaryLoginButton(appText(if (last) R.string.onboarding_start else R.string.onboarding_next), true, p,
            "onboarding.next") { onboarding.next() }
        if (!last) OutlinedLoginButton(appText(R.string.onboarding_skip), true, p, "onboarding.skip") {
            onboarding.finish()
        }
    }
}
