package local.reminders.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppointmentDateTimeInputs(
    date: String, time: String, enabled: Boolean,
    changeDate: (String) -> Unit, changeTime: (String) -> Unit,
    dateLabel: String = "Date", timeLabel: String = "Time",
    dateError: String? = null, timeError: String? = null
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    var choosingDate by remember { mutableStateOf(false) }
    var choosingTime by remember { mutableStateOf(false) }
    val parsedDate = try { LocalDate.parse(date) } catch (_: DateTimeException) { null }
    val parsedTime = try {
        LocalTime.parse(time)
    } catch (_: DateTimeException) {
        try { LocalTime.parse(time.uppercase(Locale.US), DateTimeFormatter.ofPattern("h:mm a", Locale.US)) }
        catch (_: DateTimeException) { null }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { choosingDate = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(dateLabel, style = MaterialTheme.typography.labelMedium)
                Text(parsedDate?.toString() ?: date.ifBlank { "Choose date" }, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(Icons.Default.DateRange, null)
        }
        dateError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OutlinedButton(onClick = { choosingTime = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(timeLabel, style = MaterialTheme.typography.labelMedium)
                Text(parsedTime?.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", Locale.getDefault()))
                    ?: time.ifBlank { "Choose time" }, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(Icons.Default.Schedule, null)
        }
        timeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (choosingDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis =
            (parsedDate ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { choosingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        changeDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    choosingDate = false
                }, enabled = enabled && picker.selectedDateMillis != null) { Text("Set date") }
            }, dismissButton = { TextButton(onClick = { choosingDate = false }) { Text("Cancel") } }) {
            DatePicker(picker, showModeToggle = false)
        }
    }
    if (choosingTime) {
        val picker = rememberTimePickerState(initialHour = parsedTime?.hour ?: 14,
            initialMinute = parsedTime?.minute ?: 0, is24Hour = is24Hour)
        BasicAlertDialog(onDismissRequest = { choosingTime = false }) {
            Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
                Column(Modifier.widthIn(min = 304.dp, max = 560.dp)
                    .verticalScroll(rememberScrollState()).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Choose appointment time", style = MaterialTheme.typography.titleLarge)
                    TimePicker(picker, layoutType = TimePickerLayoutType.Vertical)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { choosingTime = false }) { Text("Cancel") }
                        TextButton(onClick = {
                            changeTime(LocalTime.of(picker.hour, picker.minute).format(DateTimeFormatter.ofPattern("HH:mm")))
                            choosingTime = false
                        }, enabled = enabled) { Text("Set time") }
                    }
                }
            }
        }
    }
}
