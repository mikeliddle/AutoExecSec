package local.reminders.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import local.reminders.ReminderApplication
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ReminderApplication::class, qualifiers = "w400dp-h850dp")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppointmentPickersTest {
    @get:Rule val ui = createComposeRule()

    @Test fun wholeDateControlOpensCalendarAndDoesNotSaveUntilConfirmed() {
        var saved = "2030-05-15"
        ui.setContent {
            var date by remember { mutableStateOf(saved) }
            ReminderTheme {
                Column { AppointmentDateTimeInputs(date, "14:30", true, { saved = it; date = it }, {}) }
            }
        }
        ui.onNodeWithText("Date").performClick()
        ui.onNodeWithText("Thursday, May 16, 2030").performClick()
        assertEquals("2030-05-15", saved)
        ui.onNodeWithText("Set date").performClick()
        assertEquals("2030-05-16", saved)
        ui.onNodeWithText("Date").performClick()
        ui.onNodeWithText("Friday, May 17, 2030").performClick()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals("2030-05-16", saved)
    }

    @Test fun clockFaceHonors24HourPreferenceAndKeepsImportedMinutesAtLargeFont() = clock(true, 1.6f)
    @Test fun clockFaceHonors12HourPreferenceAndKeepsImportedAfternoon() = clock(false)

    private fun clock(is24Hour: Boolean, fontScale: Float = 1f) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, if (is24Hour) "24" else "12")
        var saved: String? = null
        ui.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                ReminderTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        AppointmentDateTimeInputs("2030-05-15", "2:30 PM", true, {}, { saved = it })
                    }
                }
            }
        }
        ui.onNodeWithText(if (is24Hour) "14:30" else "2:30 PM").assertExists()
        ui.onNodeWithText("Time").performClick()
        ui.onNodeWithText("Choose appointment time").assertExists()
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        if (is24Hour) ui.onNodeWithText("PM").assertDoesNotExist()
        else ui.onNodeWithText("PM").assertExists()
        ui.onNodeWithText("Set time").performScrollTo().assertIsDisplayed().performClick()
        assertEquals("14:30", saved)
    }
}
