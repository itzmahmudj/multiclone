package com.multiclone.app

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.os.LocaleListCompat
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29,35], qualifiers = "en-w392dp-h832dp-mdpi")
class LaunchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun welcomeSettingsNoCredentialThenLanguage() {
        ui.mainClock.advanceTimeBy(1300)
        ui.onNodeWithText("Show apps").performClick()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Require authentication to create clones").performScrollTo().performClick()
        ui.onNodeWithText("Set up a screen lock").assertIsDisplayed()
        ui.onNodeWithTag("sheet").performTouchInput {
            swipe(start = androidx.compose.ui.geometry.Offset(center.x, 12f),
                end = androidx.compose.ui.geometry.Offset(center.x, bottom - 2f), durationMillis = 210)
        }
        ui.onNodeWithTag("sheet").assertDoesNotExist()
        ui.onNodeWithTag("settings_list").performScrollToIndex(0)
        ui.onNodeWithText("Русский").performClick()
        ui.runOnIdle {
            assertEquals("ru", AppCompatDelegate.getApplicationLocales().toLanguageTags())
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        }
    }
}
