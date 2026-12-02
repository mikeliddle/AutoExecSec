package local.reminders.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.reminders.ReminderApplication
import local.reminders.domain.*
import local.reminders.runtime.*
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ReviewRow(val source: ScheduleRow, val recipientIds: List<String?>)
data class AnnouncementInput(val message: String, val delay: String, val selected: Set<String>, val search: String)
data class UiState(
    val loading: Boolean = true,
    val busy: Boolean = false,
    val recipients: List<Recipient> = emptyList(),
    val reminders: List<ReminderRecord> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val capabilities: Capabilities? = null,
    val coveredDates: Set<LocalDate> = emptySet(),
    val review: List<ReviewRow> = emptyList(),
    val broadcastPreview: BroadcastPreview? = null,
    val diagnostic: String? = null,
    val backgroundInterruption: String? = null,
    val feedback: String? = null,
    val peopleInput: List<PersonInput> = listOf(PersonInput()),
    val appointmentInput: List<AppointmentInput> = listOf(AppointmentInput()),
    val peopleProblems: List<CellProblem> = emptyList(),
    val appointmentProblems: List<CellProblem> = emptyList(),
    val incomingAppointments: List<AppointmentInput>? = null,
    val importedSchedule: List<ScheduleRow> = emptyList(),
    val announcementDraft: AnnouncementInput? = null,
    val textTemplates: List<TextTemplate> = emptyList(),
    val scheduledTemplate: ScheduledTemplate? = null,
    val leadTimeInput: String? = null
) {
    fun leadMinutes(): Long = (leadTimeInput ?: settings.leadMinutes.toString()).toLongOrNull()
        ?.takeIf { it in 1..1440 } ?: throw IllegalArgumentException("Lead time must be 1-1440 whole minutes.")

    fun showSim(subscriptionId: Int): Boolean = capabilities?.subscriptions?.singleOrNull()?.id != subscriptionId
}

class ReminderViewModel internal constructor(application: Application, private val runtime: ReminderRuntime) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, (application as ReminderApplication).runtime)
    private val mutable = MutableStateFlow(UiState())
    private var scheduleImportCompletion: ((Boolean) -> Unit)? = null
    val state = mutable.asStateFlow()

    fun refresh() = operation {
        runtime.reconcile()
    }
    fun acknowledgeBackgroundInterruption() = operation("Past interruption dismissed. Message outcomes are unchanged.") {
        runtime.acknowledgeBackgroundInterruption()
    }

    private suspend fun snapshot() {
        val store = runtime.store
        val imported = store.importedSchedule()
        mutable.value = mutable.value.copy(
            recipients = store.recipients(), reminders = store.reminders(),
            settings = store.settings(), coveredDates = store.coveredDates(),
            capabilities = runtime.capabilities(), diagnostic = store.diagnostic(), loading = false,
            backgroundInterruption = store.backgroundDiagnostic(),
            textTemplates = runtime.textTemplates(), importedSchedule = imported,
            appointmentInput = if (mutable.value.loading && mutable.value.appointmentInput.all { it.blank } && imported.isNotEmpty())
                imported.map(AppointmentInput::from) else mutable.value.appointmentInput
        )
    }

    private fun operation(success: String? = null, onComplete: ((Boolean) -> Unit)? = null, work: suspend () -> Unit) {
        if (mutable.value.busy) {
            onComplete?.invoke(false)
            return
        }
        mutable.value = mutable.value.copy(busy = true)
        viewModelScope.launch {
            var failure: String? = null
            try {
                withContext(Dispatchers.IO) {
                    work()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.message ?: "Operation failed. No automatic retry was made."
            }
            try {
                // A failed alarm call may follow a successful database commit; still show the queue.
                withContext(Dispatchers.IO) { snapshot() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val loadError = "Local state could not be loaded: ${error.message ?: "storage unavailable"}"
                failure = if (failure == null) loadError else "$failure\n$loadError"
            } finally {
                mutable.value = mutable.value.copy(busy = false, loading = false,
                    feedback = failure ?: success ?: mutable.value.feedback)
            }
            onComplete?.invoke(failure == null)
        }
    }

    fun clearFeedback() { mutable.value = mutable.value.copy(feedback = null) }
    fun saveTextTemplate(template: TextTemplate) = operation("Template saved.") {
        runtime.saveTextTemplate(template)
    }
    fun deleteTextTemplate(id: String) = operation("Template deleted.") {
        runtime.deleteTextTemplate(id)
    }
    fun rememberAnnouncement(draft: AnnouncementInput) {
        if (draft != mutable.value.announcementDraft) mutable.value = mutable.value.copy(announcementDraft = draft)
    }
    fun clearReview() { mutable.value = mutable.value.copy(review = emptyList(), scheduledTemplate = null, leadTimeInput = null) }
    fun setLeadTime(value: String) {
        mutable.value = mutable.value.copy(leadTimeInput = value)
    }
    fun selectScheduledTemplate(template: ScheduledTemplate?) {
        mutable.value = mutable.value.copy(scheduledTemplate = template)
    }
    fun backToTable() {
        mutable.value = mutable.value.copy(
            appointmentInput = mutable.value.review.map { row ->
                AppointmentInput.from(row.source).copy(selectedPeople =
                    row.recipientIds.mapIndexedNotNull { index, id -> id?.let { index to it } }.toMap())
            },
            appointmentProblems = emptyList(), review = emptyList())
    }
    fun updatePerson(row: PersonInput) {
        mutable.value = mutable.value.copy(peopleInput = mutable.value.peopleInput.map { if (it.key == row.key) row else it },
            peopleProblems = mutable.value.peopleProblems.filterNot { it.key == row.key })
    }
    fun addPerson() {
        if (mutable.value.peopleInput.size < Limits.MAX_PEOPLE_BATCH)
            mutable.value = mutable.value.copy(peopleInput = mutable.value.peopleInput + PersonInput())
    }
    fun removePerson(key: String) {
        mutable.value = mutable.value.copy(peopleInput = mutable.value.peopleInput.filterNot { it.key == key }.ifEmpty { listOf(PersonInput()) },
            peopleProblems = mutable.value.peopleProblems.filterNot { it.key == key })
    }
    fun editPerson(person: Recipient) {
        val rows = mutable.value.peopleInput
        val input = PersonInput.from(person)
        val filled = rows.filterNot { it.blank }
        mutable.value = when {
            rows.any { it.original?.id == person.id } -> mutable.value
            filled.size >= Limits.MAX_PEOPLE_BATCH -> mutable.value.copy(feedback = "Save or remove a row before editing another person.")
            else -> mutable.value.copy(peopleInput = filled + input)
        }
    }
    fun updateAppointmentInput(row: AppointmentInput) {
        mutable.value = mutable.value.copy(appointmentInput = mutable.value.appointmentInput.map { if (it.key == row.key) row else it },
            appointmentProblems = mutable.value.appointmentProblems.filterNot { it.key == row.key })
    }
    fun addAppointment() {
        if (mutable.value.appointmentInput.size < Limits.MAX_BATCH)
            mutable.value = mutable.value.copy(appointmentInput = mutable.value.appointmentInput + AppointmentInput())
    }
    fun removeAppointment(key: String) {
        mutable.value = mutable.value.copy(appointmentInput = mutable.value.appointmentInput.filterNot { it.key == key }
            .ifEmpty { listOf(AppointmentInput()) }, appointmentProblems = mutable.value.appointmentProblems.filterNot { it.key == key })
    }
    fun loadPeopleTable(text: String, onImported: (Boolean) -> Unit = {}) =
        operation(onComplete = onImported) {
            val people = runtime.importRecipients(text)
            mutable.value = mutable.value.copy(
                feedback = "${people.size} people imported and saved. Unsaved table edits kept. Changed people need fresh approval.")
        }
    fun loadAppointmentTable(text: String, onImported: (Boolean) -> Unit = {}) {
        if (mutable.value.busy) { onImported(false); return }
        try {
            val rows = TableInputs.importAppointments(text, ZoneId.systemDefault())
            val current = mutable.value.appointmentInput.filterNot { it.blank }.mapIndexed { i, row -> row.source(i).copy(line = 0) }
            val saved = mutable.value.importedSchedule.map { it.copy(line = 0) }
            if (current.isNotEmpty() && (current != saved || mutable.value.appointmentInput.any { it.selectedPeople.isNotEmpty() })) {
                scheduleImportCompletion = onImported
                mutable.value = mutable.value.copy(incomingAppointments = rows)
            } else saveAppointmentImport(rows, onImported)
        } catch (error: IllegalArgumentException) {
            mutable.value = mutable.value.copy(feedback = error.message ?: "Import failed. Your rows are unchanged.")
            onImported(false)
        }
    }
    fun resolveScheduleImport(replace: Boolean) {
        val rows = mutable.value.incomingAppointments ?: return
        val complete = scheduleImportCompletion
        scheduleImportCompletion = null
        mutable.value = mutable.value.copy(incomingAppointments = null)
        if (replace) saveAppointmentImport(rows) { complete?.invoke(it) } else complete?.invoke(false)
    }
    private fun saveAppointmentImport(rows: List<AppointmentInput>, onImported: (Boolean) -> Unit) =
        operation("${rows.size} appointments imported and saved for review. No reminders approved.", onImported) {
            runtime.saveImportedSchedule(rows.mapIndexed { i, row -> row.source(i + 2) })
            mutable.value = mutable.value.copy(appointmentInput = rows, appointmentProblems = emptyList(), review = emptyList())
        }
    fun validatePeopleTable(): Boolean {
        val result = TableInputs.people(mutable.value.peopleInput, mutable.value.settings.country, mutable.value.recipients)
        mutable.value = mutable.value.copy(peopleProblems = result.problems)
        return result.problems.isEmpty()
    }
    fun savePeopleTable() = operation("People saved. Changed recipients need fresh approval.") {
        val s = mutable.value
        val result = TableInputs.people(s.peopleInput, s.settings.country, s.recipients)
        mutable.value = mutable.value.copy(peopleProblems = result.problems)
        require(result.problems.isEmpty()) { "Check the highlighted rows." }
        runtime.savePeople(result.values)
        mutable.value = mutable.value.copy(peopleInput = listOf(PersonInput()), peopleProblems = emptyList(), review = emptyList())
    }
    fun reviewTable() {
        val inputs = mutable.value.appointmentInput
        val result = TableInputs.appointments(inputs)
        mutable.value = mutable.value.copy(appointmentProblems = result.problems)
        if (result.problems.isEmpty()) {
            setReview(result.values)
            mutable.value = mutable.value.copy(review = mutable.value.review.map { row ->
                val selected = inputs[row.source.line - 1].selectedPeople
                row.copy(recipientIds = row.recipientIds.mapIndexed { member, matched ->
                    selected[member] ?: matched
                })
            })
        }
    }
    private fun setReview(rows: List<ScheduleRow>) {
        mutable.value = mutable.value.copy(scheduledTemplate = null, review = rows.map {
            ReviewRow(it, it.hints.indices.map { member ->
                Importer.candidates(it, mutable.value.recipients, member).singleOrNull()?.id
            })
        })
    }
    fun clearBroadcastPreview() { mutable.value = mutable.value.copy(broadcastPreview = null) }

    fun previewBroadcast(ids: Set<String>, template: String, delay: String) = operation {
        val seconds = requireNotNull(delay.toLongOrNull()) { "Enter a whole-number delay in seconds (1-3,600)." }
        mutable.value = mutable.value.copy(broadcastPreview =
            runtime.previewBroadcast(ids, template, mutable.value.settings.subscriptionId, seconds))
    }

    fun saveBroadcastPreferences(template: String, delay: String) = operation("Announcement template and delay saved. Existing approvals unchanged.") {
        val seconds = requireNotNull(delay.toLongOrNull()) { "Enter a whole-number delay in seconds (1-3,600)." }
        runtime.saveSettings(mutable.value.settings.copy(broadcastTemplate = template, broadcastDelaySeconds = seconds))
    }

    fun approveBroadcast(acknowledged: Boolean) = operation("Announcement approved. Watch outcomes; submitted texts cannot be recalled.") {
        val preview = requireNotNull(mutable.value.broadcastPreview) { "Review the announcement first." }
        runtime.approveBroadcast(preview, acknowledged)
        clearBroadcastPreview()
    }

    fun stopBroadcast(id: String) = operation("Remaining queued sends stopped. Already submitted texts cannot be recalled.") {
        runtime.stopBroadcast(id)
    }

    fun parseSchedule(text: String, onParsed: () -> Unit) = operation {
        val importZone = ZoneId.systemDefault()
        val imported = Importer.schedule(text, importZone)
        require(imported.problems.isEmpty()) {
            imported.problems.joinToString("\n") { "Row ${it.line}: ${it.detail}" }
        }
        setReview(imported.rows)
        withContext(Dispatchers.Main) { onParsed() }
    }

    fun selectRecipient(line: Int, id: String, member: Int = 0) {
        mutable.value = mutable.value.copy(review = mutable.value.review.map {
            if (it.source.line == line) it.copy(recipientIds = it.recipientIds.mapIndexed { index, old ->
                if (index == member) id else old
            }) else it
        })
    }

    fun updateAppointment(line: Int, date: String, time: String, zone: String) = operation {
        val current = mutable.value.review.single { it.source.line == line }
        val source = current.source.copy(date = date.trim(), time = time.trim(), zone = zone.trim())
        Importer.appointment(source)
        mutable.value = mutable.value.copy(review = mutable.value.review.map {
            if (it.source.line == line) it.copy(source = source) else it
        })
    }

    fun drafts(state: UiState = mutable.value): List<ReminderDraft> = state.review.map { row ->
        val people = row.recipientIds.map { id ->
            state.recipients.singleOrNull { it.id == id }
                ?: throw IllegalArgumentException("Resolve every recipient for row ${row.source.line}.")
        }
        val template = state.scheduledTemplate
        if (template == null) {
            Scheduling.draft(row.source, people, state.settings.templateFor(people.size),
                state.leadMinutes(), Instant.now())
        } else {
            require(state.textTemplates.any { it.id == template.definition.id && it.body == template.definition.body }) {
                "The saved template changed. Load it again to review the messages."
            }
            Scheduling.draft(row.source, people, state.leadMinutes(), Instant.now()) { template.render(people, it) }
        }
    }.also { rows ->
        val members = rows.flatMap { row -> row.recipients.map { it.id to row.appointmentAt } }
        require(members.distinct().size == members.size) { "The preview contains overlapping appointments for the same recipient." }
    }

    fun approve(drafts: List<ReminderDraft>, subscriptionId: Int, template: ScheduledTemplate?,
        onApproved: () -> Unit) = operation("Reminders approved. Values frozen; watch the queue for outcomes.") {
        require(drafts.isNotEmpty()) { "Import at least one appointment." }
        val current = mutable.value
        require(current.settings.subscriptionId == subscriptionId && current.scheduledTemplate == template && drafts(current) == drafts) {
            "The reminder preview changed. Check the messages and approve again."
        }
        runtime.approve(drafts, subscriptionId, template, current.leadMinutes())
        clearReview()
        mutable.value = mutable.value.copy(appointmentInput = listOf(AppointmentInput()), appointmentProblems = emptyList())
        withContext(Dispatchers.Main) { onApproved() }
    }

    fun saveRecipient(id: String, name: String, phone: String, firstName: String?, lastName: String?, done: () -> Unit) =
        operation("Recipient saved. Affected pending reminders need fresh approval.") {
            runtime.saveRecipient(Importer.recipient(id, name, phone, mutable.value.settings.country, firstName, lastName))
            clearReview()
            withContext(Dispatchers.Main) { done() }
        }

    fun importRecipients(text: String, done: () -> Unit) =
        operation("Recipient import saved. Review affected reminders before reapproving.") {
            runtime.importRecipients(text)
            clearReview()
            withContext(Dispatchers.Main) { done() }
        }

    fun deleteRecipient(id: String) = operation("Recipient deleted; pending reminders cancelled.") {
        runtime.deleteRecipient(id)
        clearReview()
    }

    fun cancel(id: String) = operation("Pending reminder cancelled.") {
        require(runtime.cancel(id)) { "Cancellation refused: dispatch has already started or the reminder is no longer pending. A submitted SMS cannot be recalled." }
    }

    fun acknowledgeUncertain(id: String) = operation("Review recorded. Outcome remains uncertain and cannot be automatically resent.") {
        require(runtime.acknowledgeUncertain(id)) { "This reminder is no longer an uncertain outcome. Refresh the queue." }
    }

    fun edit(record: ReminderRecord, done: () -> Unit) =
        operation("Previous approval cancelled. Import the corrected appointment and approve again.") {
            require(record.broadcastId == null) { "Announcements cannot be edited or resent from history." }
            require(runtime.cancel(record.id)) { "Dispatch has already started. This reminder cannot be edited or recalled." }
            val appointment = Instant.ofEpochMilli(record.appointmentAt).atZone(ZoneId.of(record.zone))
            mutable.value = mutable.value.copy(scheduledTemplate = null,
                leadTimeInput = ((record.appointmentAt - record.sendAt) / 60_000).toString(), review = listOf(ReviewRow(
                ScheduleRow(2, record.recipients.first().name, appointment.toLocalDate().toString(),
                    appointment.format(DateTimeFormatter.ofPattern("HH:mm")), record.zone, true,
                    record.recipients.drop(1).map { it.name }),
                record.recipients.map { it.id }
            )))
            withContext(Dispatchers.Main) { done() }
        }

    fun saveSettings(settings: AppSettings) = operation("Settings saved. Changed pending reminders require fresh approval.") {
        runtime.saveSettings(settings)
        clearReview()
    }

    fun selectSendingSim(id: Int) = operation("Sending SIM saved for new approvals.") {
        runtime.saveSettings(mutable.value.settings.copy(subscriptionId = id, subscriptionAutomatic = false))
    }

    fun markNoReminders(date: String) = operation("Date marked as no reminders; its evening prompt is suppressed.") {
        runtime.markNoReminders(LocalDate.parse(date))
    }

    fun deleteHistory() = operation("Completed history deleted. Duplicate-protection fingerprints remain.") {
        runtime.deleteHistory()
    }

    fun deleteAll() = operation("Local data deleted. Already submitted SMS cannot be recalled; duplicate-protection fingerprints remain.") {
        runtime.deleteAll()
        clearReview()
        mutable.value = mutable.value.copy(appointmentInput = listOf(AppointmentInput()),
            incomingAppointments = null, appointmentProblems = emptyList())
        scheduleImportCompletion = null
    }

    fun readFile(uri: Uri, done: (String) -> Unit) {
        var text: String? = null
        operation(onComplete = { succeeded -> if (succeeded) done(requireNotNull(text)) }) {
            val resolver = getApplication<Application>().contentResolver
            val input = resolver.openInputStream(uri)
                ?: throw IllegalArgumentException("The selected file could not be opened.")
            text = input.use {
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val count = it.read(chunk)
                    if (count < 0) break
                    require(output.size() + count <= Limits.MAX_IMPORT_BYTES) { "Selected file exceeds 128 KiB." }
                    output.write(chunk, 0, count)
                }
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(output.toByteArray())).toString()
            }
        }
    }
}
