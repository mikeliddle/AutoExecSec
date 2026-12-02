package local.reminders.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import local.reminders.ReminderApplication
import local.reminders.domain.Recipient
import local.reminders.domain.TextTemplate
import local.reminders.runtime.*
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.SQLiteMode

/** Synthetic UI and isolated in-memory import storage; no permissions, approvals or dispatch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ReminderApplication::class, qualifiers = "w400dp-h850dp")
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class TableUiTest {
    @get:Rule val ui = createComposeRule()
    private var importDb: RuntimeDatabase? = null
    @After fun close() { importDb?.close() }

    @Test fun setupOpensAppSpecificSettingsAndShowsManualRecoveryWhenUnavailable() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        var launched: android.content.Intent? = null
        var unavailable = false
        ui.setContent {
            val host = androidx.compose.ui.platform.LocalContext.current
            val settingsContext = androidx.compose.runtime.remember(host) {
                object : android.content.ContextWrapper(host) {
                    override fun startActivity(intent: android.content.Intent) {
                        if (unavailable) throw android.content.ActivityNotFoundException()
                        launched = intent
                    }
                }
            }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides settingsContext) {
                ReminderTheme { ReminderApp(model, UiState(loading = false), false, {}) }
            }
        }
        ui.onNodeWithContentDescription("Open setup").performClick()
        ui.onNodeWithText("Open Android app settings").performScrollTo().performClick()
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, launched!!.action)
        assertEquals("package:${context.packageName}", launched!!.data.toString())
        ui.runOnIdle { unavailable = true }
        ui.onNodeWithText("Open Android app settings").performScrollTo().performClick()
        ui.onNodeWithText("Open settings manually").performScrollTo().assertIsDisplayed()
    }

    @Test fun reviewEditUsesPickersAndExplicitConfirmationWithoutConsentCheckbox() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        val person = Recipient("alex", "Alex Example", "+12025550101", "Alex", "Example")
        val state = UiState(loading = false, settings = AppSettings(subscriptionId = 17),
            recipients = listOf(person), capabilities = Capabilities(emptyList(), listOf(SimChoice(17, "Test SIM"))),
            review = listOf(ReviewRow(local.reminders.domain.ScheduleRow(2, "alex", "2030-05-03", "14:00", "UTC"), listOf("alex"))))
        ui.setContent { ReminderTheme { ReminderApp(model, state, false, {}) } }
        ui.onNode(hasText("Schedule") and hasClickAction()).performClick()
        ui.onNodeWithText("Change appointment").performScrollTo().performClick()
        ui.onNodeWithText("Time", substring = false).performScrollTo().performClick()
        ui.onNodeWithText("Choose appointment time").assertExists()
        ui.onNodeWithText("Cancel", substring = false).performClick()
        ui.onNodeWithText("Date", substring = false).performScrollTo().performClick()
        ui.onNodeWithText("Set date").assertExists()
        ui.onNodeWithText("Cancel", substring = false).performClick()
        ui.onAllNodes(isToggleable()).assertCountEquals(0)
        ui.onNodeWithText("Shared conversation").assertDoesNotExist()
        ui.onNodeWithText("Check every text").assertDoesNotExist()
        ui.onNodeWithText("These exact values will be frozen", substring = true).assertDoesNotExist()
        ui.onNodeWithText("For this batch.", substring = true).assertDoesNotExist()
        ui.onNodeWithText("SIM:", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Approve 1 reminders").performScrollTo().assertIsEnabled().performClick()
        ui.onNodeWithText("Approve automated sending?").assertExists()
        ui.onNodeWithText("Keep unchanged").performClick()
    }

    @Test fun backgroundInterruptionHasSeparateRecoveryActionsAndDoesNotHideCurrentBlockers() {
        var checks = 0
        var dismissals = 0
        val state = androidx.compose.runtime.mutableStateOf(UiState(loading = false,
            diagnostic = "Allow exact alarms.", backgroundInterruption = "The background task timed out."))
        ui.setContent {
            ReminderTheme { Column {
                BackgroundStatus(state.value, { checks++ }, { dismissals++ })
            } }
        }
        ui.onNodeWithText("Allow exact alarms.").assertExists()
        ui.onNodeWithText("Previous background task interrupted").assertExists()
        ui.onNodeWithText("Dismiss past interruption").assertIsNotEnabled()
        ui.onNodeWithText("Recheck scheduling").performClick()
        assertEquals(1, checks)
        assertEquals(0, dismissals)
        ui.runOnIdle { state.value = state.value.copy(diagnostic = null) }
        ui.onNodeWithText("Dismiss past interruption").assertIsEnabled().performClick()
        assertEquals(1, dismissals)
    }

    @Test fun scheduledTemplateLoadsFromLibraryAndCanBeCleared() {
        ui.setContent {
            val state = androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(UiState(loading = false,
                    recipients = listOf(Recipient("alex", "Alex Example", "+12025550101", "Alex")),
                    review = listOf(ReviewRow(local.reminders.domain.ScheduleRow(2, "alex", "2030-05-03", "14:00", "UTC"), listOf("alex"))),
                    textTemplates = listOf(TextTemplate("visit", "Office visit", "{firstname} {lastname}, come to {room} on {date} at {time}."))))
            }
            ReminderTheme {
                Column {
                    ScheduleTemplatePicker(state.value, { state.value = state.value.copy(scheduledTemplate = it) }, {})
                }
            }
        }
        ui.onNodeWithText("Load template").performClick()
        ui.onNodeWithText("Office visit").performClick()
        ui.onNodeWithText("room").performTextInput("A2")
        ui.onNodeWithText("room").assertTextContains("A2")
        ui.onNodeWithText("lastname").performTextInput("guests")
        ui.onAllNodes(hasSetTextAction()).assertCountEquals(2)
        ui.onNodeWithText("Use defaults").performClick()
        ui.onNodeWithText("room").assertDoesNotExist()
    }

    @Test fun queueOffersNextPreparationStepAndPhoneSetupReturnsToQueue() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        val state = androidx.compose.runtime.mutableStateOf(UiState(loading = false))
        ui.setContent { ReminderTheme { ReminderApp(model, state.value, false, {}) } }
        ui.onNodeWithText("Add people").assertIsDisplayed().performClick()
        ui.onNodeWithText("First name · 1").assertExists()
        ui.onNodeWithContentDescription("Go back").assertDoesNotExist()
        ui.onNode(hasText("Queue") and hasClickAction()).performClick()
        ui.onNodeWithText("Set up sending").assertIsDisplayed().performClick()
        ui.onNodeWithText("Setup needs attention").assertIsDisplayed()
        ui.onNodeWithContentDescription("Go back").performClick()
        ui.runOnIdle {
            state.value = state.value.copy(recipients = listOf(Recipient("alex", "Alex Example", "+12025550101")))
        }
        ui.onNodeWithText("Add or edit appointments").assertIsDisplayed().performClick()
        ui.onNodeWithText("Date · 1").assertExists()
    }

    @Test fun brandedNavigationTableCrudErrorsAndImmediateImportSaving() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),
            RuntimeDatabase::class.java).allowMainThreadQueries().build()
        importDb = db
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext(),
            ReminderRuntime(ApplicationProvider.getApplicationContext(), db))
        ui.setContent {
            val state by model.state.collectAsState()
            ReminderTheme { ReminderApp(model, state.copy(loading = false), false, {}) }
        }
        ui.onNodeWithText("Auto ExecSec").assertIsDisplayed()
        ui.onNode(hasText("People") and hasClickAction()).performClick()
        ui.onNodeWithText("First name · 1").performTextInput("Unsaved")
        ui.onNodeWithText("Add person").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Remove Person 2").performScrollTo().performClick()
        ui.onNodeWithText("Save people").performScrollTo().performClick()
        ui.onNodeWithText("Enter a last name.").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Import").performScrollTo().performClick()
        ui.onNodeWithText("People CSV").performScrollTo().performTextInput("FirstName,LastName,phone\nAlex,Example,2025550101")
        ui.onNodeWithText("Import and save").performScrollTo().performClick()
        ui.waitUntil(10_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            !model.state.value.busy
        }
        assertEquals(model.state.value.feedback, 1, db.dao().recipients().size)
        ui.onNodeWithContentDescription("Dismiss").performClick()
        ui.onNodeWithText("Replace unsaved rows?").assertDoesNotExist()
        ui.onNodeWithText("First name · 1").performScrollTo().assertTextContains("Unsaved")
        ui.onNode(hasText("Schedule") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Go back").assertDoesNotExist()
        ui.runOnIdle {
            model.updateAppointmentInput(model.state.value.appointmentInput.single().copy(names = listOf("Unresolved Example")))
        }
        ui.onNodeWithText("Review messages").performScrollTo().performClick()
        ui.runOnIdle {
            assertTrue("Unexpected review state: ${model.state.value}",
                model.state.value.appointmentProblems.isNotEmpty())
        }

        ui.onNodeWithText("Use yyyy-MM-dd.").performScrollTo().assertIsDisplayed()
        ui.onNode(hasText("Announce") and hasClickAction()).performClick()
        ui.onNodeWithText("Announcements").assertIsDisplayed()
        ui.onNodeWithContentDescription("Go back").assertDoesNotExist()
        ui.onNodeWithText("Announcement message").assertExists()
        ui.onNodeWithText("Send 1 separate SMS").assertDoesNotExist()
        ui.onNode(hasText("People") and hasClickAction()).performClick()
        ui.onNodeWithText("First name · 1").performScrollTo().assertTextContains("Unsaved")
        ui.onNodeWithText("Import").performScrollTo().performClick()
        ui.onNodeWithText("People CSV").performScrollTo().performTextInput("FirstName,LastName,phone\nAlex,Example,2025550101")
        ui.onNodeWithText("Import and save").performScrollTo().performClick()
        ui.waitUntil(10_000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            !model.state.value.busy
        }
        assertEquals(1, db.dao().recipients().size)
        ui.onNodeWithText("First name · 1").performScrollTo().assertTextContains("Unsaved")
        ui.onNodeWithText("Alex Example").performScrollTo().assertIsDisplayed()
    }

    @Test fun appointmentNameOpensSearchWithSavedPeopleAndKeepsExactGroupSelections() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        val alex = Recipient("alex1", "Alex Example", "+12025550101")
        val other = alex.copy(id = "alex2", phone = "+12025550102")
        val same = other.copy(id = "alex3")
        val people = listOf(alex, other, same, Recipient("sam", "Sam Example", "+12025550103"))
        ui.setContent {
            val state by model.state.collectAsState()
            ReminderTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ScheduleTable(model, state.copy(loading = false, recipients = people))
                }
            }
        }
        ui.onNodeWithText("Name 1 · appointment 1").performClick()
        ui.onNodeWithText("Search people", substring = false).performScrollTo().assertIsDisplayed()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        ui.onNodeWithText("Sam Example", substring = true).assertExists()
        ui.onNodeWithText("Search people").performScrollTo().performTextInput("0102")
        ui.onNodeWithText("Sam Example", substring = true).assertDoesNotExist()
        ui.onNodeWithText("ID: alex2", substring = true).performClick()
        assertEquals("alex2", model.state.value.appointmentInput.single().selectedPeople[0])
        ui.onNodeWithText("Add group member").performScrollTo().performClick()
        ui.onNodeWithText("Name 2 · appointment 1").performScrollTo().performClick()
        ui.onNodeWithText("Search people").performScrollTo().performTextInput("Sam")
        ui.onNodeWithText("Sam Example", substring = true).performClick()
        assertEquals(mapOf(0 to "alex2", 1 to "sam"), model.state.value.appointmentInput.single().selectedPeople)
        ui.onNodeWithText("Name 1 · appointment 1").performScrollTo().performClick()
        ui.onNodeWithText("Search people").performTextInput("not-present")
        ui.onNodeWithText("No matching people.").assertIsDisplayed()
        ui.onNodeWithText("Close search").performScrollTo().performClick()
        assertEquals("alex2", model.state.value.appointmentInput.single().selectedPeople[0])
        ui.onNodeWithContentDescription("Remove group member 2 from appointment 1").performScrollTo().performClick()
        assertEquals(mapOf(0 to "alex2"), model.state.value.appointmentInput.single().selectedPeople)
    }

    @Test fun setupHidesSoleSimButKeepsMultipleChoiceAndNoSimDiagnostics() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        val state = androidx.compose.runtime.mutableStateOf(UiState(loading = false,
            settings = AppSettings(subscriptionId = 17),
            capabilities = Capabilities(emptyList(), listOf(SimChoice(17, "Only SIM")))))
        ui.setContent { ReminderTheme { ReminderApp(model, state.value, false, {}) } }
        ui.onNodeWithContentDescription("Open setup").performClick()
        ui.onNodeWithText("Sending SIM").assertDoesNotExist()
        ui.onNodeWithText("Only SIM", substring = true).assertDoesNotExist()
        ui.runOnIdle {
            state.value = state.value.copy(capabilities = Capabilities(emptyList(),
                listOf(SimChoice(17, "First SIM"), SimChoice(21, "Second SIM"))))
        }
        ui.onNodeWithText("Change sending SIM").performScrollTo().performClick()
        ui.onNodeWithText("Use Second SIM · ID 21").assertExists()
        ui.onNodeWithText("Close").performClick()
        ui.runOnIdle { state.value = state.value.copy(capabilities = Capabilities(listOf("SIM unavailable"), emptyList())) }
        ui.onNodeWithText("No active SIM available to select.").performScrollTo().assertIsDisplayed()
    }
    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun largeFontPhoneKeepsTableCellsAndApprovalActionsReachable() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        ui.setContent {
            val state by model.state.collectAsState()
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                ReminderTheme { ReminderApp(model, state.copy(loading = false), false, {}) }
            }
        }
        ui.onNode(hasText("People") and hasClickAction()).performClick()
        ui.onNodeWithText("First name · 1").performScrollTo().performTextInput("Alex")
        ui.onNodeWithText("Last name · 1").performScrollTo().performTextInput("Example")
        ui.onNodeWithText("Phone · 1").performScrollTo().performTextInput("2025550101")
        ui.onNodeWithText("Save people").performScrollTo().performClick()
        ui.onNodeWithText("Save people?").assertIsDisplayed()
        ui.onNodeWithText("Keep unchanged").performClick()
        ui.onNode(hasText("Schedule") and hasClickAction()).performClick()
        ui.onNodeWithText("Date · 1").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Time · 1").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Review messages").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w840dp-h1100dp")
    fun tabletUsesSameEditableRowsAndImportAction() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        ui.setContent {
            val state by model.state.collectAsState()
            ReminderTheme { ReminderApp(model, state.copy(loading = false), false, {}) }
        }
        ui.onNode(hasText("People") and hasClickAction()).performClick()
        ui.onNodeWithText("First name · 1").performTextInput("Alex")
        ui.onNodeWithText("Last name · 1").performTextInput("Example")
        ui.onNodeWithText("Phone · 1").performTextInput("2025550101")
        ui.onNodeWithText("Import").assertIsDisplayed()
        ui.onNodeWithContentDescription("Remove Person 1").assertHeightIsAtLeast(48.dp)
        ui.onNodeWithText("Save people").performScrollTo().performClick()
        ui.onNodeWithText("Save people?").assertIsDisplayed()
        ui.onNodeWithText("Keep unchanged").performClick()
    }

    @Test fun announcementAcknowledgmentsStillRequireFinalConfirmation() {
        val model = ReminderViewModel(ApplicationProvider.getApplicationContext())
        val preview = BroadcastPreview("fake", listOf(
            BroadcastMessage(Recipient("alex", "Alex Example", "+12025550101"), "Hello Alex.", 1)),
            "Hello {FirstName}.", 17, 37, 1_800_000_000_000, 1_800_086_400_000)
        val state = UiState(loading = false, settings = AppSettings(subscriptionId = 17),
            capabilities = Capabilities(emptyList(), listOf(SimChoice(17, "Test SIM"))), broadcastPreview = preview)
        ui.setContent {
            ReminderTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { BroadcastScreen(model, state) }
            }
        }
        ui.onNodeWithText("Send 1 separate SMS").performScrollTo().assertIsNotEnabled()
        ui.onNodeWithText("SIM:", substring = true).assertDoesNotExist()
        ui.onNode(hasText("I verified every number", substring = true) and isToggleable()).assertDoesNotExist()
        ui.onNode(hasText("I checked my actual carrier/plan", substring = true) and isToggleable()).performScrollTo().performClick()
        ui.onNodeWithText("Send 1 separate SMS").performScrollTo().assertIsEnabled().performClick()
        ui.onNodeWithText("Send announcement?", substring = false).assertIsDisplayed()
        ui.onNodeWithText("Keep unchanged").performClick()
        ui.onNodeWithText("Send announcement?", substring = false).assertDoesNotExist()
    }
}
