package com.pendentai.executors

import android.content.Context
import com.pendentai.data.local.PendentDatabase
import com.pendentai.data.remote.SearchFilterDto
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.min

data class LocalMemoryHit(
    val kind: String,
    val title: String,
    val subtitle: String,
    val score: Int,
)

/**
 * Step 4 v3 — Executes the deep SearchFilterDto from Groq (or offline fallback)
 * 100% locally against:
 *   1. Encrypted SQLCipher DB (Reminders, Tasks, Notes, Calendar links)
 *   2. Real Android CalendarContract.Instances (Samsung / Google Calendar events!)
 *
 * Strictly enforces status_filter ("open" default), priority_filter, time_scope,
 * date ranges, time_of_day, exclude_keywords, sort_by, and honest empty replies.
 */
class MemorySearchEngine(
    private val context: Context,
    private val db: PendentDatabase,
) {
    private data class Candidate(
        val score: Int,
        val sortDate: String,
        val createdAtMs: Long,
        val priorityRank: Int,
        val hit: LocalMemoryHit,
    )

    suspend fun search(query: String, filter: SearchFilterDto? = null): List<LocalMemoryHit> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayIso = today.toString()

        val targetTypes = filter?.targetTypes?.map { it.lowercase() }?.toSet().orEmpty()
        val statusFilter = (filter?.statusFilter ?: "open").lowercase()
        val priorityFilter = (filter?.priorityFilter ?: "any").lowercase()
        val timeScope = (filter?.timeScope ?: "all").lowercase()
        val targetDate = filter?.date?.takeIf { it.isNotBlank() }
        val dateStart = filter?.dateStart?.takeIf { it.isNotBlank() }
        val dateEnd = filter?.dateEnd?.takeIf { it.isNotBlank() }
        val timeOfDay = (filter?.timeOfDay ?: "any").lowercase()
        val targetPerson = filter?.person?.lowercase()?.takeIf { it.isNotBlank() }
        val genericTypeNouns = if (targetTypes.isNotEmpty()) {
            setOf(
                "meeting", "event", "calendar", "appointment", "schedule", "scheduled",
                "task", "todo", "to-do", "reminder", "note", "idea", "item", "list",
            )
        } else {
            emptySet()
        }
        val keywords = filter?.keywords
            ?.map { lightStem(it) }
            ?.filter { it.length >= 2 && it !in genericTypeNouns }
            .orEmpty()
        val excludeKw = filter?.excludeKeywords?.map { lightStem(it) }?.filter { it.length >= 2 }.orEmpty()
        val sortBy = (filter?.sortBy ?: "relevance").lowercase()
        val preferLatest = filter?.preferLatest == true
        val effectiveLimit = (filter?.limit ?: 8).coerceIn(1, 20)

        val hasScopeConstraint = timeScope in setOf(
            "today", "tomorrow", "yesterday", "this_week", "upcoming", "overdue",
            "specific_date", "date_range",
        )

        if (
            targetTypes.isEmpty() &&
            !hasScopeConstraint &&
            targetDate == null &&
            dateStart == null &&
            dateEnd == null &&
            targetPerson == null &&
            keywords.isEmpty() &&
            priorityFilter == "any" &&
            !preferLatest
        ) {
            return emptyList()
        }

        val candidates = mutableListOf<Candidate>()
        val prioRankMap = mapOf("high" to 3, "normal" to 2, "low" to 1)

        fun createdDateIso(ms: Long): String =
            Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()

        fun matchesTimeOfDay(timeStr: String?): Boolean {
            if (timeOfDay == "any" || timeStr.isNullOrBlank()) return true
            val h = runCatching { LocalTime.parse(timeStr).hour }.getOrNull() ?: return true
            return when (timeOfDay) {
                "morning" -> h in 4..11
                "afternoon" -> h in 12..16
                "evening" -> h in 17..20
                "night" -> h >= 21 || h <= 3
                else -> true
            }
        }

        fun evaluate(
            kindKey: String,
            kindLabel: String,
            title: String,
            body: String,
            person: String?,
            itemStatus: String,
            itemPriority: String,
            itemDate: String?,
            itemTime: String?,
            createdAtMs: Long,
            subtitle: String,
        ) {
            if (targetTypes.isNotEmpty() && kindKey !in targetTypes) return

            // Strict status filtering ("open" excludes done/completed!)
            val normStatus = itemStatus.lowercase()
            if (statusFilter == "open" && normStatus in setOf("done", "completed", "cancelled")) return
            if (statusFilter == "done" && normStatus !in setOf("done", "completed")) return

            val normPrio = itemPriority.lowercase()
            if (priorityFilter != "any" && normPrio != priorityFilter) return

            if (!matchesTimeOfDay(itemTime)) return

            if (excludeKw.isNotEmpty()) {
                val allStems = tokenize("$title $body").map { lightStem(it) }
                if (excludeKw.any { it in allStems }) return
            }

            var score = 0
            val createdIso = createdDateIso(createdAtMs)
            val effectiveDate = itemDate?.takeIf { it.isNotBlank() } ?: createdIso

            when (timeScope) {
                "overdue" -> {
                    if (itemDate.isNullOrBlank() || itemDate >= todayIso) return
                    score += 5
                }
                "upcoming" -> {
                    val low = dateStart ?: todayIso
                    if (!itemDate.isNullOrBlank() && itemDate < low) return
                    if (!dateEnd.isNullOrBlank() && !itemDate.isNullOrBlank() && itemDate > dateEnd) return
                    score += 4
                }
                "this_week", "date_range" -> {
                    if (dateStart != null && effectiveDate < dateStart) return
                    if (dateEnd != null && effectiveDate > dateEnd) return
                    score += 5
                }
                "today", "tomorrow", "yesterday", "specific_date" -> {
                    val want = targetDate ?: when (timeScope) {
                        "today" -> todayIso
                        "tomorrow" -> today.plusDays(1).toString()
                        "yesterday" -> today.minusDays(1).toString()
                        else -> null
                    }
                    if (want != null) {
                        val dateOk = (itemDate == want) || (itemDate.isNullOrBlank() && createdIso == want)
                        if (!dateOk) return
                        score += 5
                    }
                }
                else -> {
                    if (targetDate != null) {
                        val dateOk = (itemDate == targetDate) || (itemDate.isNullOrBlank() && createdIso == targetDate)
                        if (!dateOk) return
                        score += 5
                    }
                }
            }

            // Fuzzy person check ("Darm" matches "Dharm")
            if (targetPerson != null) {
                val pTokens = tokenize("${person.orEmpty()} $title $body")
                if (pTokens.any { editDistanceLe1(targetPerson, it) }) {
                    score += if (person?.lowercase()?.contains(targetPerson) == true) 6 else 4
                } else {
                    return
                }
            }

            // Weighted keyword match (title > body) with stemming + 1-edit typo tolerance
            if (keywords.isNotEmpty()) {
                val titleStems = tokenize(title).map { lightStem(it) }
                val bodyStems = tokenize(body).map { lightStem(it) }
                var matched = 0
                for (kw in keywords) {
                    when {
                        titleStems.any { it == kw || editDistanceLe1(kw, it) } -> {
                            score += 4
                            matched++
                        }
                        bodyStems.any { it == kw || editDistanceLe1(kw, it) } -> {
                            score += 2
                            matched++
                        }
                    }
                }
                if (matched == 0) return
            } else {
                score += 2
            }

            if (score > 0) {
                candidates += Candidate(
                    score = score,
                    sortDate = itemDate?.takeIf { it.isNotBlank() } ?: createdIso,
                    createdAtMs = createdAtMs,
                    priorityRank = prioRankMap[normPrio] ?: 2,
                    hit = LocalMemoryHit(
                        kind = kindLabel,
                        title = title,
                        subtitle = subtitle,
                        score = score,
                    ),
                )
            }
        }

        if (targetTypes.isEmpty() || "reminder" in targetTypes) {
            db.reminders().observeAll().first().forEach { r ->
                evaluate(
                    kindKey = "reminder",
                    kindLabel = "Reminder",
                    title = r.title,
                    body = r.notes.orEmpty(),
                    person = r.person,
                    itemStatus = r.status,
                    itemPriority = "normal",
                    itemDate = r.dueDate,
                    itemTime = r.dueTime,
                    createdAtMs = r.createdAtMs,
                    subtitle = listOfNotNull(r.dueDate, r.dueTime, r.person).joinToString(" · ").ifEmpty { r.status },
                )
            }
        }
        if (targetTypes.isEmpty() || "task" in targetTypes) {
            db.tasks().observeAll().first().forEach { t ->
                evaluate(
                    kindKey = "task",
                    kindLabel = "Task",
                    title = t.title,
                    body = t.priority,
                    person = t.person,
                    itemStatus = t.status,
                    itemPriority = t.priority,
                    itemDate = t.dueDate,
                    itemTime = null,
                    createdAtMs = t.createdAtMs,
                    subtitle = listOfNotNull(t.dueDate, t.priority, t.status).joinToString(" · "),
                )
            }
        }
        if (targetTypes.isEmpty() || "note" in targetTypes) {
            db.notes().observeAll().first().forEach { n ->
                evaluate(
                    kindKey = "note",
                    kindLabel = "Note",
                    title = n.title,
                    body = n.body,
                    person = null,
                    itemStatus = "open",
                    itemPriority = "normal",
                    itemDate = null,
                    itemTime = null,
                    createdAtMs = n.createdAtMs,
                    subtitle = if (n.body != n.title) n.body.take(90) else createdDateIso(n.createdAtMs),
                )
            }
        }
        if (targetTypes.isEmpty() || "calendar" in targetTypes) {
            val seenEventIds = mutableSetOf<Long>()

            // 1. Real phone Calendar events (Samsung / Google Calendar via CalendarContract.Instances)
            val calStart = when (timeScope) {
                "yesterday" -> today.minusDays(1)
                "tomorrow" -> today.plusDays(1)
                "overdue" -> today.minusDays(30)
                "specific_date" -> targetDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
                "date_range", "this_week" -> dateStart?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
                else -> today
            }
            val calEnd = when (timeScope) {
                "today" -> today
                "tomorrow" -> today.plusDays(1)
                "yesterday" -> today.minusDays(1)
                "this_week" -> today.plusDays(6)
                "specific_date" -> calStart
                "date_range" -> dateEnd?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: calStart.plusDays(14)
                else -> today.plusDays(30)
            }

            if (statusFilter != "done") {
                CalendarExecutor.listEvents(context, calStart, calEnd).forEach { ev ->
                    seenEventIds += ev.eventId
                    evaluate(
                        kindKey = "calendar",
                        kindLabel = "Event",
                        title = ev.title,
                        body = ev.description,
                        person = null,
                        itemStatus = "open",
                        itemPriority = "normal",
                        itemDate = ev.dateIso,
                        itemTime = ev.timeIso,
                        createdAtMs = ev.startMs,
                        subtitle = listOfNotNull(ev.dateIso, ev.timeIso ?: "All day").joinToString(" · "),
                    )
                }
            }

            // 2. Local calendar_links fallback (deduplicated by androidEventId)
            db.calendar().observeAll().first().forEach { c ->
                if (c.androidEventId != null && c.androidEventId in seenEventIds) return@forEach
                evaluate(
                    kindKey = "calendar",
                    kindLabel = "Event",
                    title = c.title,
                    body = "",
                    person = c.person,
                    itemStatus = c.status,
                    itemPriority = "normal",
                    itemDate = c.eventDate,
                    itemTime = c.eventTime,
                    createdAtMs = c.createdAtMs,
                    subtitle = listOfNotNull(c.eventDate, c.eventTime, c.person).joinToString(" · "),
                )
            }
        }

        val sorted = when {
            preferLatest || sortBy == "created_desc" ->
                candidates.sortedWith(compareByDescending<Candidate> { it.createdAtMs }.thenByDescending { it.score })
            sortBy == "date_asc" ->
                candidates.sortedWith(compareBy<Candidate> { it.sortDate }.thenByDescending { it.score })
            sortBy == "date_desc" ->
                candidates.sortedWith(compareByDescending<Candidate> { it.sortDate }.thenByDescending { it.score })
            sortBy == "priority_desc" ->
                candidates.sortedWith(compareByDescending<Candidate> { it.priorityRank }.thenByDescending { it.score })
            else ->
                candidates.sortedWith(compareByDescending<Candidate> { it.score }.thenByDescending { it.createdAtMs })
        }
        return sorted.take(effectiveLimit).map { it.hit }
    }

    /** Natural grounded reply using type-specific honest empty states & query_type awareness. */
    fun summarizeHits(hits: List<LocalMemoryHit>, filter: SearchFilterDto?): String {
        if (hits.isEmpty()) {
            filter?.emptyReplyHint?.takeIf { it.isNotBlank() }?.let { return it }
            val types = filter?.targetTypes.orEmpty()
            val noun = when {
                types.size == 1 && types[0] == "task" -> "tasks"
                types.size == 1 && types[0] == "reminder" -> "reminders"
                types.size == 1 && types[0] == "note" -> "notes"
                types.size == 1 && types[0] == "calendar" -> "events"
                else -> "items"
            }
            val adj = when (filter?.statusFilter) {
                "done" -> "completed "
                "open" -> if (noun in setOf("tasks", "reminders")) "open " else ""
                else -> ""
            }
            return if (filter?.statusFilter == "done") {
                "No $adj$noun found."
            } else {
                "You have no $adj$noun right now."
            }
        }

        if (filter?.isBriefing == true) {
            val dayLabel = if (filter.date == LocalDate.now().toString()) "today" else (filter.date ?: "today")
            val remCount = hits.count { it.kind == "Reminder" }
            val calCount = hits.count { it.kind == "Event" || it.kind == "Calendar" }
            val taskCount = hits.count { it.kind == "Task" }
            val parts = buildList {
                if (remCount > 0) add("$remCount reminder${if (remCount > 1) "s" else ""}")
                if (calCount > 0) add("$calCount event${if (calCount > 1) "s" else ""}")
                if (taskCount > 0) add("$taskCount task${if (taskCount > 1) "s" else ""}")
            }
            val top = hits.take(2).joinToString(", ") { it.title }
            return "For $dayLabel, you have ${parts.joinToString(", ")} — starting with $top."
        }

        if (filter?.queryType == "count") {
            val types = filter.targetTypes
            val noun = if (types.size == 1) "${types[0]}${if (hits.size == 1) "" else "s"}" else "item${if (hits.size == 1) "" else "s"}"
            val st = if (filter.statusFilter == "done") "completed " else "open "
            return "You have ${hits.size} $st$noun."
        }

        val first = hits.first()
        return if (hits.size == 1) {
            if (first.kind == "Note" && first.subtitle.isNotBlank()) {
                "Your note “${first.title}”: ${first.subtitle}."
            } else {
                "Your ${first.kind.lowercase()}: ${first.title}" +
                    if (first.subtitle.isNotBlank()) " (${first.subtitle})." else "."
            }
        } else {
            "Found ${hits.size} ${first.kind.lowercase()}s, starting with “${first.title}”."
        }
    }

    /** 1-tap offline daily briefing straight from SQLCipher + real Android Calendar. */
    suspend fun buildTodayBriefing(): Pair<String, List<LocalMemoryHit>> {
        val todayIso = LocalDate.now().toString()
        val flt = SearchFilterDto(
            rawQuery = "today briefing",
            queryType = "briefing",
            targetTypes = listOf("reminder", "calendar", "task"),
            statusFilter = "open",
            timeScope = "today",
            date = todayIso,
            dateStart = todayIso,
            dateEnd = todayIso,
            sortBy = "date_asc",
            isBriefing = true,
            limit = 10,
            emptyReplyHint = "You have a clear schedule for today.",
        )
        val hits = search("today", flt)
        return summarizeHits(hits, flt) to hits
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }

    private fun lightStem(word: String): String {
        val w = word.lowercase().trim()
        if (w.length <= 3) return w
        return when {
            w.endsWith("ies") && w.length > 4 -> w.dropLast(3) + "y"
            w.endsWith("ing") && w.length > 5 -> w.dropLast(3)
            w.endsWith("ed") && w.length > 4 -> w.dropLast(2)
            w.endsWith("es") && w.length > 4 && w[w.length - 3] in "sxzho" -> w.dropLast(2)
            w.endsWith("s") && !w.endsWith("ss") && w.length > 3 -> w.dropLast(1)
            else -> w
        }
    }

    private fun editDistanceLe1(a: String, b: String): Boolean {
        if (a == b) return true
        val la = a.length
        val lb = b.length
        if (abs(la - lb) > 1 || min(la, lb) < 4) return false
        if (la == lb) {
            var diffs = 0
            for (i in 0 until la) {
                if (a[i] != b[i] && ++diffs > 1) return false
            }
            return true
        }
        val short = if (la < lb) a else b
        val long = if (la < lb) b else a
        var i = 0
        var j = 0
        var diffs = 0
        while (i < short.length && j < long.length) {
            if (short[i] == long[j]) {
                i++
                j++
            } else {
                if (++diffs > 1) return false
                j++
            }
        }
        return true
    }
}
