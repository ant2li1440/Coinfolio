package com.coinfolio.portfolio.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the screens tell about the app's use reaches the statistics only while the user agrees, a screen once. */
class UsageLogTest {
    private val stats = SaidUsageStats()
    private var on = false
    private val log = UsageLog({ stats }) { on }

    @Test fun nothingIsToldWhileTheUserHasNotAgreed() {
        log.screen("portfolio")
        log.event("purchase_form", mapOf("step" to "price"))
        assertEquals(emptyList<String>(), stats.said)
    }

    @Test fun screensAndEventsAreToldOnceTheUserAgrees() {
        on = true
        log.screen("portfolio")
        log.event("purchase_form", mapOf("step" to "price"))
        log.event("refresh")
        assertEquals(listOf("screen portfolio", "purchase_form step=price", "refresh"), stats.said)
    }

    @Test fun aScreenDrawnAgainIsToldOnce() {
        on = true
        log.screen("portfolio")
        log.screen("portfolio")
        log.screen("settings")
        log.screen("portfolio")
        assertEquals(listOf("screen portfolio", "screen settings", "screen portfolio"), stats.said)
    }

    /** The screen on display when the user agrees is told at its next drawing, though it was drawn before. */
    @Test fun theScreenOnDisplayIsToldOnceTheUserAgrees() {
        log.screen("settings")
        on = true
        log.screen("settings")
        on = false
        log.screen("portfolio")
        assertEquals(listOf("screen settings"), stats.said)
    }
}
