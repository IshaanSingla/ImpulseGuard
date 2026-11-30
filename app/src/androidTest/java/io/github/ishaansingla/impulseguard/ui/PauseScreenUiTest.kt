package io.github.ishaansingla.impulseguard.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.ishaansingla.impulseguard.model.AppCategory
import io.github.ishaansingla.impulseguard.model.ColorRole
import io.github.ishaansingla.impulseguard.model.LastPurchase
import io.github.ishaansingla.impulseguard.model.OverlayDecision
import io.github.ishaansingla.impulseguard.model.PurchaseTag
import io.github.ishaansingla.impulseguard.model.WatchedApp
import io.github.ishaansingla.impulseguard.ui.screens.InterceptionOverlayContent
import io.github.ishaansingla.impulseguard.ui.screens.PurchaseLogSheet
import io.github.ishaansingla.impulseguard.ui.screens.overlayHeadline
import io.github.ishaansingla.impulseguard.ui.theme.ImpulseGuardTheme
import io.github.ishaansingla.impulseguard.viewmodel.LogSheetState
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PauseScreenUiTest {
    @get:Rule val compose = createComposeRule()

    private val base = OverlayDecision(
        appId = "z", appName = "Zomato", initial = "Z", colorRole = ColorRole.ACCENT, sessionId = 1,
        opensToday = 3, opensThisMonth = 14, spentThisMonth = 6200, lastImpulse = null, pattern = null, limitWarning = null,
    )

    private fun show(d: OverlayDecision, streak: Int = 8, planned: () -> Unit = {}, browsing: () -> Unit = {}) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ImpulseGuardTheme { InterceptionOverlayContent(d, streak, planned, browsing) }
        }
    }

    @Test fun pausesBeforeOfferingAWayThrough() {
        show(base)
        compose.onNodeWithTag("pause_countdown").assertIsDisplayed()
        compose.onNodeWithText("Just breathe for 3s…").assertIsDisplayed()
        compose.onNodeWithText("Just browsing, let me through").assertDoesNotExist()

        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Just breathe for 2s…").assertIsDisplayed()

        compose.mainClock.advanceTimeBy(2_100)
        compose.onNodeWithTag("pause_countdown").assertDoesNotExist()
        compose.onNodeWithText("Just browsing, let me through").assertIsDisplayed()
        compose.onNodeWithText("I'm here to buy something planned").assertIsDisplayed()
    }

    @Test fun bothButtonsLetTheUserThrough() {
        val planned = AtomicInteger()
        val browsing = AtomicInteger()
        show(base, planned = { planned.incrementAndGet() }, browsing = { browsing.incrementAndGet() })
        compose.mainClock.advanceTimeBy(3_100)
        compose.onNodeWithText("I'm here to buy something planned").performClick()
        compose.onNodeWithText("Just browsing, let me through").performClick()
        assertEquals(1, planned.get())
        assertEquals(1, browsing.get())
    }

    @Test fun showsTheRealNumbers() {
        show(base.copy(pattern = "mostly after 10pm"))
        compose.onNodeWithText("You've opened Zomato 14 times this month, spent ₹6,200 — mostly after 10pm.").assertIsDisplayed()
        compose.onNodeWithText("8 of your last 10 opens ended with no purchase — nice run.").assertIsDisplayed()
    }

    @Test fun showsTheLimitWarningWhenPresent() {
        show(base.copy(limitWarning = "You're past your ₹2,000 weekly food delivery limit — ₹2,100 so far this week."))
        compose.onNodeWithText("You're past your ₹2,000 weekly food delivery limit — ₹2,100 so far this week.").assertIsDisplayed()
    }

    @Test fun lastImpulseCopyReflectsHowItWasTagged() {
        show(base.copy(lastImpulse = LastPurchase(450, 2, PurchaseTag.REGRET)))
        compose.onNodeWithText("Last impulse buy here: ₹450, 2 days ago — you later said you regretted it.").assertIsDisplayed()
    }

    @Test fun zeroStreakIsEncouragingNotZero() {
        show(base, streak = 0)
        compose.onNodeWithText("Leaving without buying starts a new streak.").assertIsDisplayed()
    }

    @Test fun headlineGrammar() {
        assertEquals("You haven't opened Zomato yet this month.", overlayHeadline(base.copy(opensThisMonth = 0)))
        assertEquals("You've opened Zomato once this month, spent ₹0.", overlayHeadline(base.copy(opensThisMonth = 1, spentThisMonth = 0)))
        assertEquals("You've opened Zomato 14 times this month, spent ₹1,00,000.", overlayHeadline(base.copy(spentThisMonth = 100000)))
    }

    // ---- Log sheet ---------------------------------------------------------------------------

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun logSheetEditsStateAndShowsErrors() {
        val apps = listOf(
            WatchedApp("z", "Zomato", AppCategory.FOOD_DELIVERY, "Z", ColorRole.ACCENT, 2000, true),
            WatchedApp("a", "Amazon", AppCategory.SHOPPING, "A", ColorRole.ACCENT2, 3000, true),
        )
        var latest = LogSheetState(appId = "z")
        val submits = AtomicInteger()
        compose.setContent {
            var sheet by remember { mutableStateOf(LogSheetState(appId = "z", error = "Enter an amount.")) }
            ImpulseGuardTheme {
                PurchaseLogSheet(
                    sheet = sheet,
                    apps = apps,
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    onChange = { t -> sheet = t(sheet).copy(error = null); latest = sheet },
                    onSubmit = { submits.incrementAndGet() },
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithTag("log_error").assertIsDisplayed()
        compose.onNodeWithText("Amazon").performClick()
        compose.onNodeWithTag("amount_field").performTextInput("1a2b3")
        compose.onNodeWithText("Planned").performClick()
        compose.waitForIdle()
        assertEquals("a", latest.appId)
        assertEquals("non-digits are filtered as you type", "123", latest.amountText)
        assertEquals(PurchaseTag.PLANNED, latest.tag)
        compose.onNodeWithTag("log_error").assertDoesNotExist()
        compose.onNodeWithTag("log_submit").performClick()
        assertEquals(1, submits.get())
    }
}
