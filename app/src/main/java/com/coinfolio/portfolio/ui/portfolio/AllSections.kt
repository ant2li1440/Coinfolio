package com.coinfolio.portfolio.ui.portfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.ui.appText
import com.coinfolio.portfolio.ui.kit.KitColors
import com.coinfolio.portfolio.ui.kit.PagePart
import java.util.function.BooleanSupplier

/** «Все разделы» at the end of its line, under the rows of the sections on the home page; a tap [open]s their page. */
internal fun allSectionsPart(colors: KitColors, press: BooleanSupplier, open: () -> Unit): PagePart =
    object : PagePart {
        @Composable
        override fun Content() = Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
            HomeLink(appText(R.string.sections_all), colors, press.asBoolean, open)
        }
    }
