package local.reminders.domain

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TextTemplate(val id: String, val name: String, val body: String)

object AppointmentVariables {
    val recommended = listOf("firstname", "lastname", "date", "time", "dayPeriod", "name")
    fun supported(name: String): Boolean = recommended.any { it.equals(name, ignoreCase = true) }

    fun value(name: String, people: List<Recipient>, appointment: ZonedDateTime?): String? =
        when (name.lowercase(Locale.ROOT)) {
            "firstname" -> people.takeIf { it.isNotEmpty() }?.joinToString(", ") {
                it.firstName?.takeIf(String::isNotBlank) ?: it.name.trim().split(Regex("\\s+")).first()
            }?.takeIf(String::isNotBlank)
            "lastname" -> people.takeIf { it.isNotEmpty() && it.all { p -> !p.lastName.isNullOrBlank() } }
                ?.map { requireNotNull(it.lastName) }?.distinct()?.singleOrNull()
            "name" -> people.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name }
            "date" -> appointment?.toLocalDate()?.toString()
            "time" -> appointment?.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
            "dayperiod" -> appointment?.let { if (it.hour >= 18) "tonight" else "today" }
            else -> null
        }
}

data class ScheduledTemplate(val definition: TextTemplate, val values: Map<String, String> = emptyMap()) {
    val fields: List<String> get() = TextTemplates.variables(definition.body).filterNot(AppointmentVariables::supported)

    fun manualFields(people: List<Recipient>, appointment: ZonedDateTime?): List<String> =
        TextTemplates.variables(definition.body).filter { AppointmentVariables.value(it, people, appointment).isNullOrBlank() }

    fun render(people: List<Recipient>, appointment: ZonedDateTime): String {
        val names = TextTemplates.variables(definition.body)
        require(manualFields(people, appointment).all { !values[it].isNullOrBlank() }) {
            "Fill in every unresolved template field before approving."
        }
        return TextTemplates.render(definition.body, names.associateWith { name ->
            AppointmentVariables.value(name, people, appointment) ?: values.getValue(name)
        }).also { require(it.isNotBlank()) { "The rendered reminder is blank." } }
    }
}

object TextTemplates {
    const val MAX_TEMPLATES = 50
    private val label = Regex("[A-Za-z][A-Za-z0-9 _-]{0,63}")

    fun variables(body: String): List<String> {
        require(body.isNotBlank()) { "Enter some template text." }
        require(body.length <= 16_000) { "Keep template text under 16,000 characters." }
        val names = linkedSetOf<String>()
        var cursor = 0
        while (cursor < body.length) {
            when (body[cursor]) {
                '}' -> throw IllegalArgumentException("Closing brace has no opening brace.")
                '{' -> {
                    val end = body.indexOf('}', cursor + 1)
                    require(end >= 0) { "Close each variable with }." }
                    val name = body.substring(cursor + 1, end)
                    require(label.matches(name) && name == name.trim()) {
                        "Use a variable like {name}: start with a letter, then letters, numbers, spaces, _ or -."
                    }
                    names += name
                    require(names.size <= 32) { "Use at most 32 different variables." }
                    cursor = end
                }
            }
            cursor++
        }
        return names.toList()
    }

    fun validate(template: TextTemplate) {
        require(template.id.isNotBlank()) { "Template identity is missing." }
        require(template.name.isNotBlank() && template.name.length <= 80 &&
            template.name.none { it.isISOControl() }) { "Enter a template name of 1-80 printable characters." }
        variables(template.body)
    }

    fun render(body: String, values: Map<String, String>): String {
        val names = variables(body)
        require(names.all { !values[it].isNullOrBlank() }) { "Fill in every field before copying." }
        val output = StringBuilder()
        var cursor = 0
        while (cursor < body.length) {
            if (body[cursor] == '{') {
                val end = body.indexOf('}', cursor + 1)
                output.append(values.getValue(body.substring(cursor + 1, end)))
                cursor = end + 1
            } else output.append(body[cursor++])
            require(output.length <= 64_000) { "Keep generated text under 64,000 characters." }
        }
        return output.toString()
    }
}
