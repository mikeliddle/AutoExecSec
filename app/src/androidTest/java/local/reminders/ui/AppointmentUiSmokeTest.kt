package local.reminders.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import local.reminders.domain.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Synthetic, in-memory surfaces only; never opens app storage, changes permissions or approves sends. */
@RunWith(AndroidJUnit4::class)
class AppointmentUiSmokeTest {
    @get:Rule val ui = createComposeRule()

    private fun capture(node: SemanticsNodeInteraction, name: String) {
        val image = node.captureToImage().asAndroidBitmap()
        val context = ApplicationProvider.getApplicationContext<Context>()
        File(context.cacheDir, name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun calendarAndClockPreserveValuesAndConfirmExplicitly() {
        var savedDate: String? = null
        var savedTime: String? = null
        ui.setContent { ReminderTheme {
            Column { AppointmentDateTimeInputs("2030-05-15", "14:30", true,
                { savedDate = it }, { savedTime = it }) }
        } }
        ui.onNodeWithText("Date").performClick()
        ui.onNodeWithText("Thursday, May 16, 2030").performClick()
        assertNull(savedDate)
        capture(ui.onNode(isDialog()), "appointment-calendar-smoke.png")
        ui.onNodeWithText("Set date").performClick()
        assertEquals("2030-05-16", savedDate)
        ui.onNodeWithText("Time").performClick()
        ui.onNodeWithText("Choose appointment time").assertIsDisplayed()
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        capture(ui.onNode(isDialog()), "appointment-clock-smoke.png")
        ui.onNodeWithText("Set time").performScrollTo().performClick()
        assertEquals("14:30", savedTime)
    }

    @Test fun batchTemplateMapsSupportedFieldsAndOnlyAsksForMissingValues() {
        val template = TextTemplate("smoke", "Synthetic visit", "{firstname} {lastname}: {date} {time}, {room}")
        val person = Recipient("alex", "Alex Example", "+12025550101", "Alex")
        var state by mutableStateOf(UiState(loading = false, textTemplates = listOf(template),
            recipients = listOf(person),
            review = listOf(ReviewRow(ScheduleRow(2, "alex", "2030-05-15", "14:30", "UTC"), listOf("alex")))))
        ui.setContent { ReminderTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ScheduleLeadTime(state) { state = state.copy(leadTimeInput = it) }
                ScheduleTemplatePicker(state, { state = state.copy(scheduledTemplate = it) }, {})
            }
        } }
        ui.onNodeWithText("Lead time (minutes)").assertTextContains("60")
        ui.onNodeWithText("Lead time (minutes)").performTextReplacement("45")
        assertEquals(45L, state.leadMinutes())
        ui.onNodeWithText("Load template").performScrollTo().performClick()
        ui.onNodeWithText("Synthetic visit").performClick()
        ui.onNodeWithText("lastname").performScrollTo().performTextInput("guests")
        ui.onNodeWithText("room").performScrollTo().performTextInput("A2")
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(3)
        assertEquals("Alex guests: 2030-05-15 2:30 PM, A2",
            state.scheduledTemplate!!.render(listOf(person), java.time.ZonedDateTime.parse("2030-05-15T14:30:00Z")))
    }
}
