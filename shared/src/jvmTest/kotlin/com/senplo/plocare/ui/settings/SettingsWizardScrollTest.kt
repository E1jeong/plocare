package com.senplo.plocare.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.senplo.plocare.navigation.Route
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/** The scan steps on a screen that is too low for all of their rows. */
@OptIn(ExperimentalTestApi::class)
class SettingsWizardScrollTest {
    private fun ComposeUiTest.showConnectedSensor() {
        setContent {
            PloCareTheme {
                Box(Modifier.requiredSize(360.dp, 480.dp)) {
                    SettingsWizard(
                        context = Route.DeviceSettings.consumer("p1", "Kitchen"),
                        onBack = {},
                        onFinished = {},
                        initialDraft = SettingsDraft(step = SettingsStep.SENSOR, sensorCode = "SENPLO_E0EFF4"),
                    )
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun theFindRowOfAConnectedSensorIsInView() = runComposeUiTest {
        showConnectedSensor()
        val row = onNodeWithText("센서 찾기", substring = true).getUnclippedBoundsInRoot()
        val button = onNodeWithText("다음").getUnclippedBoundsInRoot()
        assertTrue(row.bottom <= button.top, "row $row, button $button")
    }

    @Test
    fun theNextStepStartsAtItsTop() = runComposeUiTest {
        showConnectedSensor()
        onNodeWithText("다음").performClick()
        waitForIdle()
        // The header shows the same title above the card.
        val header = onNodeWithText("3/4").getUnclippedBoundsInRoot()
        val title = onAllNodesWithText("정수기 연결").onLast().getUnclippedBoundsInRoot()
        assertTrue(title.top >= header.bottom, "title $title, header $header")
    }
}
