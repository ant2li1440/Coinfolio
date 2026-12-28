package com.coinfolio.portfolio.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What of the app others may see: the choices of its owner, and what holds until they are made. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ScreenPrivacyTest {
    private var locked = false
    private val privacy = ScreenPrivacy(RuntimeEnvironment.getApplication().getSharedPreferences("p", 0)) { locked }

    @Test fun picturesAreForbiddenOnlyWhenChosen() {
        assertFalse(privacy.noPictures)
        locked = true
        assertFalse("The lock forbids no pictures by itself", privacy.noPictures)
        privacy.noPictures = true
        assertTrue(privacy.noPictures)
    }

    @Test fun amountsOutsideFollowTheLockUntilChosen() {
        assertFalse(privacy.hidesOutside)
        locked = true
        assertTrue(privacy.hidesOutside)
        privacy.hidesOutside = false
        assertFalse("Its owner's choice, whatever the lock is", privacy.hidesOutside)
        privacy.hidesOutside = true
        locked = false
        assertTrue(privacy.hidesOutside)
    }
}
