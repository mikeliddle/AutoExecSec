package local.reminders.ui

import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import android.os.Looper
import android.net.Uri
import local.reminders.ReminderApplication
import local.reminders.domain.Limits
import local.reminders.domain.Recipient
import local.reminders.domain.ScheduleRow
import local.reminders.runtime.*
import java.io.File
import org.junit.Before
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.SQLiteMode
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ReminderApplication::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class TableViewModelTest {
    private lateinit var db: RuntimeDatabase
    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),
            RuntimeDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun close() = db.close()
    private fun model() = ReminderViewModel(ApplicationProvider.getApplicationContext(),
        ReminderRuntime(ApplicationProvider.getApplicationContext(), db))

    private fun await(model: ReminderViewModel) {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (model.state.value.busy && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertFalse("Import did not finish: ${model.state.value.feedback}", model.state.value.busy)
    }

    @Test fun batchLeadTimeOverridesOnlyNewDraftsAndSurvivesBackToTable() {
        val model = model()
        val person = Recipient("alex", "Alex Example", "+12025550101", "Alex", "Example")
        val base = UiState(settings = AppSettings(leadMinutes = 120), recipients = listOf(person),
            review = listOf(ReviewRow(ScheduleRow(2, "alex", "2030-05-03", "14:00", "UTC"), listOf("alex"))))
        val original = model.drafts(base).single()
        val changed = model.drafts(base.copy(leadTimeInput = "45")).single()
        assertEquals(120 * 60_000L, original.appointmentAt - original.sendAt)
        assertEquals(45 * 60_000L, changed.appointmentAt - changed.sendAt)
        assertEquals(original.message, changed.message)
        listOf("", "0", "1441", "1.5").forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { model.drafts(base.copy(leadTimeInput = invalid)) }
        }
        model.setLeadTime("45")
        model.backToTable()
        assertEquals(45L, model.state.value.leadMinutes())
        assertEquals(60L, model.state.value.settings.leadMinutes)
    }

    @Test fun selectedDuplicateNameKeepsExactIdentityThroughReviewAndBack() {
        val first = RecipientEntity("one", "Alex Example", "+12025550101")
        val second = first.copy(id = "two", phone = "+12025550102")
        db.dao().putRecipient(first)
        db.dao().putRecipient(second)
        val model = model()
        model.refresh()
        await(model)
        model.updateAppointmentInput(model.state.value.appointmentInput.single().copy(
            date = "2030-05-03", time = "14:00", zone = "UTC", names = listOf("Alex Example"),
            selectedPeople = mapOf(0 to "two")))
        model.reviewTable()
        assertEquals(listOf("two"), model.state.value.review.single().recipientIds)
        assertEquals(second.phone, model.drafts().single().recipients.single().phone)
        model.backToTable()
        model.reviewTable()
        assertEquals(listOf("two"), model.state.value.review.single().recipientIds)
        assertEquals(60 * 60_000L, model.drafts().single().let { it.appointmentAt - it.sendAt })
    }

    @Test fun simVisibilityHidesOnlyTheSingleMatchingSubscription() {
        val state = UiState(capabilities = Capabilities(emptyList(), listOf(SimChoice(17, "SIM"))))
        assertFalse(state.showSim(17))
        assertTrue(state.showSim(21))
        assertTrue(state.copy(capabilities = null).showSim(17))
        assertTrue(state.copy(capabilities = Capabilities(emptyList(), emptyList())).showSim(17))
        assertTrue(state.copy(capabilities = Capabilities(emptyList(), listOf(SimChoice(17, "A"), SimChoice(21, "B")))).showSim(17))
    }

    @Test fun upgradedSavedLeadIsVisibleAndMatchesNewDraftScheduling() {
        val legacy = org.json.JSONObject(SettingsCodec.encode(AppSettings(leadMinutes = 120)))
            .apply { remove("leadDefaultVersion") }.toString()
        db.dao().putValue(StoredValue("settings", legacy))
        db.dao().putRecipient(RecipientEntity("alex", "Alex Example", "+12025550101"))
        val model = model()
        model.refresh()
        await(model)
        assertEquals(60L, model.state.value.leadMinutes())
        assertEquals(60L, model.state.value.settings.leadMinutes)
        assertEquals(1, org.json.JSONObject(db.dao().value("settings")!!).getInt("leadDefaultVersion"))
        model.updateAppointmentInput(model.state.value.appointmentInput.single().copy(
            date = "2030-05-03", time = "14:00", zone = "UTC", names = listOf("Alex Example")))
        model.reviewTable()
        val draft = model.drafts().single()
        assertEquals(60 * 60_000L, draft.appointmentAt - draft.sendAt)
        assertTrue(db.dao().reminders().isEmpty())
    }
    @Test fun editingSavedPeopleRespectsRowLimitWithoutDroppingDrafts() {
        val model = model()
        repeat(Limits.MAX_PEOPLE_BATCH) { index ->
            if (index > 0) model.addPerson()
            model.updatePerson(model.state.value.peopleInput.last().copy(firstName = "Draft $index"))
        }
        val before = model.state.value.peopleInput
        model.editPerson(Recipient("saved", "Alex Example", "+12025550101", "Alex", "Example"))
        assertEquals(before, model.state.value.peopleInput)
        assertNotNull(model.state.value.feedback)
    }

    @Test fun peopleImportSavesImmediatelyWithoutSaveAndKeepsUnrelatedDrafts() {
        val model = model()
        val row = model.state.value.peopleInput.single().copy(firstName = "Unsaved")
        model.updatePerson(row)
        model.addPerson()
        model.removePerson(model.state.value.peopleInput.last().key)
        var saved: Boolean? = null
        model.loadPeopleTable("FirstName,LastName,phone\nAlex,Example,2025550101") { saved = it }
        await(model)
        assertEquals(listOf(row), model.state.value.peopleInput)
        assertEquals(true, saved)
        val person = db.dao().recipients().single()
        assertEquals("Alex", person.firstName)
        assertEquals(listOf(person.model()), model.state.value.recipients)
        model.loadPeopleTable("FirstName,LastName,phone\nAlex,Example,2025550101")
        await(model)
        assertEquals(listOf(person), db.dao().recipients())
        model.loadPeopleTable("FirstName,LastName,phone\nSam,Example,2025550102\nBad,Example,invalid") { saved = it }
        await(model)
        assertEquals(false, saved)
        assertEquals(listOf(person), db.dao().recipients())
        assertEquals(listOf(row), model.state.value.peopleInput)
        assertTrue(db.dao().reminders().isEmpty())
        assertNotNull(model.state.value.feedback)
        model.removePerson(model.state.value.peopleInput.single().key)
        assertTrue(model.state.value.peopleInput.single().blank)
    }

    @Test fun selectedFileImportChainsPersistenceAfterReadingFinishes() {
        val model = model()
        val file = File.createTempFile("synthetic-import-", ".csv",
            ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir)
        try {
            file.writeText("FirstName,LastName,phone\nFile,Example,2025550101")
            var imported: Boolean? = null
            model.readFile(Uri.fromFile(file)) { model.loadPeopleTable(it) { saved -> imported = saved } }
            await(model)
            assertEquals(true, imported)
            assertEquals("File", db.dao().recipients().single().firstName)
            file.writeText("Date,Time,Name\n2030-05-03,14:00,File Example")
            model.readFile(Uri.fromFile(file)) { model.loadAppointmentTable(it) { saved -> imported = saved } }
            await(model)
            assertEquals(true, imported)
            assertEquals("File Example", ScheduleDraftCodec.decode(db.dao().value(ScheduleDraftCodec.KEY)).single().hint)
            assertTrue(db.dao().reminders().isEmpty())
        } finally { file.delete() }
    }

    @Test fun scheduleImportPersistsOnlyAcceptedFieldsWithoutApprovalAndRestoresOnReopen() {
        val model = model()
        var saved: Boolean? = null
        model.loadAppointmentTable("Date,Time,Name,Discard\n2030-05-03,14:00,Alex Example,not-retained") { saved = it }
        await(model)
        assertEquals(true, saved)
        val stored = db.dao().value(ScheduleDraftCodec.KEY)!!
        assertFalse(stored.contains("not-retained"))
        assertTrue(db.dao().reminders().isEmpty())
        assertTrue(db.dao().coverage().isEmpty())
        val reopened = model()
        reopened.refresh()
        await(reopened)
        assertEquals("2030-05-03", reopened.state.value.appointmentInput.single().date)
        assertEquals(model.state.value.appointmentInput.single().zone, reopened.state.value.appointmentInput.single().zone)
        reopened.loadAppointmentTable("Date,Time,Name\n2030-05-04,15:00,Sam Example")
        await(reopened)
        assertNull(reopened.state.value.incomingAppointments)
        assertEquals("2030-05-04", reopened.state.value.appointmentInput.single().date)
        val before = db.dao().value(ScheduleDraftCodec.KEY)
        val input = reopened.state.value.appointmentInput
        reopened.loadAppointmentTable("Date,Time,Name\n2030-05-05,14:00,Sam Example\nbad,14:00,Alex Example") { saved = it }
        assertEquals(false, saved)
        assertEquals(before, db.dao().value(ScheduleDraftCodec.KEY))
        assertEquals(input, reopened.state.value.appointmentInput)
        val edited = input.single().copy(names = listOf("Unsaved Example"))
        reopened.updateAppointmentInput(edited)
        reopened.loadAppointmentTable("Date,Time,Name\n2030-05-06,14:00,New Example")
        assertNotNull(reopened.state.value.incomingAppointments)
        assertEquals(before, db.dao().value(ScheduleDraftCodec.KEY))
        reopened.resolveScheduleImport(false)
        assertEquals(listOf(edited), reopened.state.value.appointmentInput)
        assertEquals(before, db.dao().value(ScheduleDraftCodec.KEY))
        assertTrue(db.dao().reminders().isEmpty())
    }

    @Test fun appointmentCrudFailedImportAndReviewBackPreserveZoneAndEdits() {
        val model = model()
        val row = model.state.value.appointmentInput.single().copy(date = "2027-01-12", time = "14:00",
            names = listOf("Unresolved Example"), zone = "-04:00")
        model.updateAppointmentInput(row)
        model.addAppointment()
        model.removeAppointment(model.state.value.appointmentInput.last().key)
        model.loadAppointmentTable("Date,Time,Name\ninvalid,14:00,Alex Example")
        assertEquals(listOf(row), model.state.value.appointmentInput)
        model.loadAppointmentTable("Date,Time,Name\n2027-01-13,15:00,Alex Example")
        assertNotNull(model.state.value.incomingAppointments)
        model.resolveScheduleImport(false)
        assertEquals(listOf(row), model.state.value.appointmentInput)
        model.reviewTable()
        assertEquals("-04:00", model.state.value.review.single().source.zone)
        assertNull(model.state.value.review.single().recipientIds.single())
        assertThrows(IllegalArgumentException::class.java) { model.drafts() }
        model.backToTable()
        assertEquals("2027-01-12", model.state.value.appointmentInput.single().date)
        model.loadAppointmentTable("Date,Time,Name\n2027-01-13,15:00,Alex Example")
        assertNull(db.dao().value(ScheduleDraftCodec.KEY))
        model.resolveScheduleImport(true)
        await(model)
        assertEquals("2027-01-13", model.state.value.appointmentInput.single().date)
        assertNotNull(db.dao().value(ScheduleDraftCodec.KEY))
        model.removeAppointment(model.state.value.appointmentInput.single().key)
        assertTrue(model.state.value.appointmentInput.single().blank)
        model.reviewTable()
        assertTrue(model.state.value.review.isEmpty())
        assertTrue(model.state.value.appointmentProblems.isNotEmpty())
    }
}
