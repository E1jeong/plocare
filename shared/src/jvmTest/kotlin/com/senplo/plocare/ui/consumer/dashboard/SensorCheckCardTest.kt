package com.senplo.plocare.ui.consumer.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.domain.filter.buildDashboardSnapshot
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** The card that asks to check the sensor after days without a draw. */
@OptIn(ExperimentalTestApi::class)
class SensorCheckCardTest {
    private val now = Instant.parse("2026-09-10T03:00:00Z")
    private val sample = DashboardFixtures.kitchenPurifier(LocalDate(2026, 9, 10), now)
    private val quiet = sample.copy(sensors = listOf(PurifierSensor("d1", "A1B2C3E0EFF4")), noDrawDays = 5)
    private val message = "5일 동안 물 사용이 감지되지 않았어요. 센서가 떨어지지 않았는지 확인해 주세요."

    private var device by mutableStateOf(quiet)
    private var settingsOpened = 0

    private fun ComposeUiTest.showDashboard(shown: PurifierDevice, width: Dp = 393.dp, fontScale: Float = 1f) {
        device = shown
        setContent {
            PloCareTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    Box(Modifier.requiredSize(width, 852.dp).background(PloCareColor.Background)) {
                        HomeDashboardScreen(
                            devices = listOf(device),
                            snapshot = buildDashboardSnapshot(device, now, TimeZone.of("Asia/Seoul")),
                            now = now,
                            onSelectDevice = {},
                            onRefreshTelemetry = {},
                            onRequestReplacement = {},
                            onOpenDeviceSettings = { settingsOpened++ },
                            onRemoveDevice = { null },
                            onRenameDevice = { _, _ -> null },
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun theCardIsOneButtonThatOpensTheSettings() = runComposeUiTest {
        showDashboard(quiet)
        onNodeWithText(SENSOR_CHECK_TITLE)
            .assertTextEquals(SENSOR_CHECK_TITLE, message)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun theCardIsBelowTheReplacementBanner() = runComposeUiTest {
        showDashboard(quiet)
        val banner = onNodeWithText("교체 예정 알림", substring = true).getUnclippedBoundsInRoot()
        val card = onNodeWithText(SENSOR_CHECK_TITLE).getUnclippedBoundsInRoot()
        assertTrue(card.top >= banner.bottom, "card $card, banner $banner")
    }

    @Test
    fun theCardGoesAwayWhenTheServerNoLongerReportsIt() = runComposeUiTest {
        showDashboard(quiet)
        onNodeWithText(SENSOR_CHECK_TITLE).assertExists()
        device = quiet.copy(noDrawDays = null)
        waitForIdle()
        onNodeWithText(SENSOR_CHECK_TITLE).assertDoesNotExist()
    }

    @Test
    fun sampleDataAndAPurifierWithoutASensorShowNoCard() = runComposeUiTest {
        showDashboard(sample)
        onNodeWithText(SENSOR_CHECK_TITLE).assertDoesNotExist()
        device = quiet.copy(sensors = emptyList())
        waitForIdle()
        onNodeWithText(SENSOR_CHECK_TITLE).assertDoesNotExist()
    }

    @Test
    fun theCardFitsANarrowScreenWithLargeText() = runComposeUiTest {
        showDashboard(quiet, width = 320.dp, fontScale = 2f)
        val card = onNodeWithText(SENSOR_CHECK_TITLE).performScrollTo()
        val bounds = card.getUnclippedBoundsInRoot()
        assertEquals(296.dp, bounds.right - bounds.left)
        card.performClick()
        assertEquals(1, settingsOpened)
    }
}
