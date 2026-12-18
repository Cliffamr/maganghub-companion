package dev.kalane.maganghub

import dev.kalane.maganghub.PermissionOnboarding.BACKGROUND
import dev.kalane.maganghub.PermissionOnboarding.EXACT_ALARM
import dev.kalane.maganghub.PermissionOnboarding.LOCATION
import dev.kalane.maganghub.PermissionOnboarding.NOTIFICATIONS
import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionOnboardingTest {
    private val none: (String) -> Boolean = { false }
    private val all: (String) -> Boolean = { true }

    @Test fun asksOnlyForWhatEachAndroidVersionHas() {
        assertEquals(listOf(NOTIFICATIONS, LOCATION, BACKGROUND, EXACT_ALARM), PermissionOnboarding.missing(35, none, false))
        assertEquals(listOf(LOCATION, BACKGROUND, EXACT_ALARM), PermissionOnboarding.missing(31, none, false))
        assertEquals(listOf(LOCATION, BACKGROUND), PermissionOnboarding.missing(29, none, true))
        assertEquals(listOf(LOCATION), PermissionOnboarding.missing(26, none, false))
    }

    @Test fun nothingMissingWhenEverythingGranted() {
        assertEquals(emptyList<String>(), PermissionOnboarding.missing(35, all, true))
    }

    @Test fun backgroundStillAskedAfterForegroundGranted() {
        val fineOnly: (String) -> Boolean = { it != "android.permission.ACCESS_BACKGROUND_LOCATION" }
        assertEquals(listOf(BACKGROUND), PermissionOnboarding.missing(35, fineOnly, true))
    }
}
