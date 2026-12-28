package com.coinfolio.portfolio

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.coinfolio.portfolio.data.SettingsRepository
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.portfolio.allSectionsPart
import com.coinfolio.portfolio.ui.sections.SectionBlock
import com.coinfolio.portfolio.ui.sections.Sections
import com.coinfolio.portfolio.ui.wallets.WalletsLook

/** What «Разделы» needs of the app: how its pages look and lead. */
internal interface SectionsHost {
    fun look(): WalletsLook

    /** Opens [section] over the page on display. */
    fun open(section: String)
}

/**
 * «Разделы»: every section that may have a row on the home page ([HomeSection]), what it is and a switch that takes its
 * row off the home page or puts it back; and the link on the home page that opens it. A section taken off is opened
 * from here as before, and what it counts stays counted.
 */
internal class SectionsScreen(private val context: Context, private val host: SectionsHost) {
    private val settings: SettingsRepository get() = AppContainer.of(context).settings
    private var hidden by mutableStateOf(settings.hiddenSections())

    /** Whether the user leaves [section] on the home page. */
    fun shows(section: HomeSection): Boolean = section !in settings.hiddenSections()

    /** The page under its heading. */
    fun part(): PagePart {
        hidden = settings.hiddenSections()
        val look = host.look()
        return object : PagePart {
            @Composable
            override fun Content() = Sections(HomeSection.entries.map(::block), look)
        }
    }

    /** «Все разделы», under the rows of the sections on the home page. */
    fun link(): PagePart = host.look().let { look -> allSectionsPart(look.rows, look.motion) { host.open(PAGE) } }

    private fun block(section: HomeSection) =
        SectionBlock(section, section !in hidden, { turn(section, it) }) { host.open(section.page) }

    private fun turn(section: HomeSection, on: Boolean) {
        settings.showSection(section, on)
        hidden = settings.hiddenSections()
    }

    companion object {
        /** The name of the page in the navigation. */
        const val PAGE = "sections"
    }
}
