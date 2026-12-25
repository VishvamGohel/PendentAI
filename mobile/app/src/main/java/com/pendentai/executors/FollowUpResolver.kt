package com.pendentai.executors

import java.time.LocalDate
import java.time.LocalTime

sealed interface FollowUpOutcome {
    data class ApproveWithEdits(val date: String? = null, val time: String? = null) : FollowUpOutcome
    data object Dismiss : FollowUpOutcome
}

/**
 * Bounded Recall #1 — Resolves short clarifying follow-ups right on the phone
 * when a pending reminder/event just asked "What time should I set that for?".
 *
 * Examples: "4 PM", "make it 10:30 AM", "tomorrow at 6 PM", "yes", "skip it".
 */
object FollowUpResolver {
    private val APPROVE_RE = Regex(
        """^\s*(yes|yep|yeah|sure|ok|okay|confirm|approve|do it|go ahead|save it|looks good)\s*[.!]?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val DISMISS_RE = Regex(
        """^\s*(no|nope|cancel|cancel it|skip|skip it|dismiss|never mind|forget it|drop it)\s*[.!]?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME_COLON_RE = Regex(
        """\b(?:at\s+)?(\d{1,2}):(\d{2})\s*(am|pm|a\.m\.|p\.m\.)?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME_SIMPLE_RE = Regex(
        """\b(\d{1,2})\s*(am|pm|a\.m\.|p\.m\.)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_HOUR_RE = Regex(
        """^\s*(?:at|make it|set it to|set to|for)?\s*(\d{1,2})\s*(?:o'?clock)?\s*[.!]?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun resolve(reply: String, today: LocalDate = LocalDate.now()): FollowUpOutcome? {
        val text = reply.trim()
        // Only treat short utterances (<= 8 words) as direct slot-fill follow-ups
        if (text.isEmpty() || text.split(Regex("\\s+")).size > 8) return null

        if (DISMISS_RE.matches(text)) return FollowUpOutcome.Dismiss
        if (APPROVE_RE.matches(text)) return FollowUpOutcome.ApproveWithEdits()

        val lower = text.lowercase()
        val parsedDate: String? = when {
            "day after tomorrow" in lower -> today.plusDays(2).toString()
            "tomorrow" in lower -> today.plusDays(1).toString()
            "today" in lower || "tonight" in lower -> today.toString()
            else -> null
        }

        val parsedTime: String? = parseTime(lower)
            ?: when {
                "tonight" in lower -> "20:00"
                "evening" in lower -> "18:00"
                "morning" in lower -> "09:00"
                "afternoon" in lower -> "14:00"
                "noon" in lower || "midday" in lower -> "12:00"
                else -> null
            }

        if (parsedDate != null || parsedTime != null) {
            return FollowUpOutcome.ApproveWithEdits(date = parsedDate, time = parsedTime)
        }
        return null
    }

    private fun parseTime(lower: String): String? {
        TIME_COLON_RE.find(lower)?.let { m ->
            var h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            val ampm = m.groupValues[3].replace(".", "").lowercase()
            if (ampm == "pm" && h < 12) h += 12
            if (ampm == "am" && h == 12) h = 0
            if (h in 0..23 && min in 0..59) return "%02d:%02d".format(h, min)
        }
        TIME_SIMPLE_RE.find(lower)?.let { m ->
            var h = m.groupValues[1].toInt()
            val ampm = m.groupValues[2].replace(".", "").lowercase()
            if (ampm == "pm" && h < 12) h += 12
            if (ampm == "am" && h == 12) h = 0
            if (h in 0..23) return "%02d:00".format(h)
        }
        BARE_HOUR_RE.find(lower)?.let { m ->
            val rawH = m.groupValues[1].toInt()
            if (rawH in 1..23) {
                val nowHour = LocalTime.now().hour
                // Heuristic: bare "4" during daytime usually means 16:00 if 04:00 already passed
                val h = if (rawH in 1..11 && rawH < nowHour) rawH + 12 else rawH
                if (h in 0..23) return "%02d:00".format(h)
            }
        }
        return null
    }
}
