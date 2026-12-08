package com.guzhengsvt.livewatcher.eink.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal object IcsCalendar {
    sealed interface ZoneSpec {
        data object Utc : ZoneSpec
        data class Named(val zone: ZoneId) : ZoneSpec
        data object Floating : ZoneSpec
    }

    data class WallTime(
        val date: LocalDate,
        val time: LocalTime,
        val zone: ZoneSpec,
        val dateOnly: Boolean,
    ) {
        fun resolve(fallback: ZoneId): Instant? {
            val naive = LocalDateTime.of(date, time)
            return when (zone) {
                ZoneSpec.Utc -> naive.toInstant(ZoneOffset.UTC)
                is ZoneSpec.Named -> localize(zone.zone, naive)
                ZoneSpec.Floating -> localize(fallback, naive)
            }
        }
    }

    fun localize(zone: ZoneId, naive: LocalDateTime): Instant? {
        val offsets = zone.rules.getValidOffsets(naive)
        return when {
            offsets.isEmpty() -> null
            offsets.size == 1 -> naive.toInstant(offsets[0])
            else -> minOf(naive.toInstant(offsets[0]), naive.toInstant(offsets[1]))
        }
    }

    enum class Frequency { Daily, Weekly, Monthly, Yearly }

    data class ByDay(val ordinal: Int, val dayOfWeek: DayOfWeek)

    data class Recurrence(
        val freq: Frequency,
        val interval: Int,
        val count: Int?,
        val until: WallTime?,
        val byDay: List<ByDay>,
        val byMonthDay: List<Int>,
    )

    data class CalendarEvent(
        val id: String,
        val title: String,
        val start: WallTime,
        val end: WallTime?,
        val duration: Duration?,
        val allDay: Boolean,
        val cancelled: Boolean,
        val recurrence: Recurrence?,
        val exdates: List<WallTime>,
    )

    data class ICalendar(
        val name: String? = null,
        val events: List<CalendarEvent> = emptyList(),
        val warnings: List<String> = emptyList(),
    ) {
        companion object {
            fun parse(text: String): ICalendar {
                val unfolded = unfold(text)
                var calName: String? = null
                val events = mutableListOf<CalendarEvent>()
                val warnings = mutableListOf<String>()

                var current: EventBuilder? = null
                var nested = 0

                for (raw in unfolded.lineSequence()) {
                    val line = raw.trim()
                    if (line.isEmpty()) continue
                    val (header, value) = splitProperty(line) ?: continue
                    val (name, params) = parseHeader(header)
                    val trimmedValue = value.trim()

                    when (name) {
                        "BEGIN" -> {
                            if (trimmedValue.equals("VEVENT", ignoreCase = true) && current == null) {
                                current = EventBuilder()
                                nested = 0
                            } else if (current != null) {
                                nested++
                            }
                            continue
                        }
                        "END" -> {
                            if (trimmedValue.equals("VEVENT", ignoreCase = true) && current != null && nested == 0) {
                                current.finish(events.size, warnings)?.let { events.add(it) }
                                current = null
                            } else if (current != null && nested > 0) {
                                nested--
                            }
                            continue
                        }
                    }

                    if (current == null) {
                        if (name == "X-WR-CALNAME") {
                            val n = unescape(trimmedValue).trim()
                            if (n.isNotEmpty()) calName = n
                        }
                        continue
                    }
                    if (nested > 0) continue

                    when (name) {
                        "UID" -> current.uid = trimmedValue
                        "SUMMARY" -> current.title = unescape(trimmedValue)
                        "DTSTART" -> {
                            val wall = parseWall(trimmedValue, params, warnings)
                            if (wall != null) current.start = wall
                            else warnings.add("无法解析开始时间：$trimmedValue")
                        }
                        "DTEND" -> {
                            val wall = parseWall(trimmedValue, params, warnings)
                            if (wall != null) current.end = wall
                            else warnings.add("无法解析结束时间：$trimmedValue")
                        }
                        "DURATION" -> current.duration = parseDuration(trimmedValue)
                        "RRULE" -> {
                            val rule = parseRrule(trimmedValue, warnings)
                            if (rule != null) current.recurrence = rule
                            else warnings.add("暂不支持此重复规则：$trimmedValue")
                        }
                        "EXDATE" -> {
                            for (part in trimmedValue.split(',')) {
                                parseWall(part.trim(), params, warnings)?.let { current.exdates.add(it) }
                            }
                        }
                        "STATUS" -> if (trimmedValue.equals("CANCELLED", ignoreCase = true)) {
                            current.cancelled = true
                        }
                    }
                }
                return ICalendar(name = calName, events = events, warnings = warnings)
            }
        }
    }

    private class EventBuilder {
        var uid: String? = null
        var title: String? = null
        var start: WallTime? = null
        var end: WallTime? = null
        var duration: Duration? = null
        var cancelled: Boolean = false
        var recurrence: Recurrence? = null
        val exdates = mutableListOf<WallTime>()

        fun finish(existingCount: Int, warnings: MutableList<String>): CalendarEvent? {
            val s = start ?: return null
            val allDay = s.dateOnly
            var e = end
            if (e != null && e.dateOnly != allDay) {
                warnings.add("开始与结束时间类型不一致，已忽略结束时间。")
                e = null
            }
            val id = uid?.trim()?.takeIf { it.isNotEmpty() } ?: "event-$existingCount"
            return CalendarEvent(
                id = id,
                title = title.orEmpty(),
                start = s,
                end = e,
                duration = duration,
                allDay = allDay,
                cancelled = cancelled,
                recurrence = recurrence,
                exdates = exdates.toList(),
            )
        }
    }

    private fun unfold(text: String): String {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val out = StringBuilder(normalized.length)
        for (line in normalized.split('\n')) {
            val isContinuation = line.startsWith(' ') || line.startsWith('\t')
            if (isContinuation && out.isNotEmpty()) {
                out.append(line.substring(1))
            } else {
                if (out.isNotEmpty()) out.append('\n')
                out.append(line)
            }
        }
        return out.toString()
    }

    private fun splitProperty(line: String): Pair<String, String>? {
        var quoted = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ':' -> if (!quoted) return line.substring(0, i) to line.substring(i + 1)
            }
        }
        return null
    }

    private fun parseHeader(header: String): Pair<String, Map<String, String>> {
        val parts = mutableListOf<String>()
        var start = 0
        var quoted = false
        for (i in header.indices) {
            when (header[i]) {
                '"' -> quoted = !quoted
                ';' -> if (!quoted) {
                    parts.add(header.substring(start, i))
                    start = i + 1
                }
            }
        }
        parts.add(header.substring(start))
        val name = parts.firstOrNull()?.uppercase(Locale.ROOT).orEmpty()
        val params = LinkedHashMap<String, String>()
        for (i in 1 until parts.size) {
            val eq = parts[i].indexOf('=')
            if (eq > 0) {
                val key = parts[i].substring(0, eq).trim().uppercase(Locale.ROOT)
                val value = parts[i].substring(eq + 1).trim().trim('"')
                params[key] = value
            }
        }
        return name to params
    }

    private fun parseBasicDate(text: String): LocalDate? {
        if (text.length != 8 || !text.all { it in '0'..'9' }) return null
        return runCatching { LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull()
    }

    private fun parseWall(
        value: String,
        params: Map<String, String>,
        warnings: MutableList<String>,
    ): WallTime? {
        val text = value.trim()
        val dateOnly = params["VALUE"]?.equals("DATE", ignoreCase = true) == true ||
            (!text.contains('T') && text.length == 8)

        if (dateOnly) {
            val date = parseBasicDate(text) ?: return null
            return WallTime(date, LocalTime.MIDNIGHT, ZoneSpec.Floating, true)
        }

        val tIdx = text.indexOf('T')
        if (tIdx < 0) return null
        val datePart = text.substring(0, tIdx)
        val timePart = text.substring(tIdx + 1)
        val date = parseBasicDate(datePart) ?: return null
        val utc = timePart.endsWith('Z') || timePart.endsWith('z')
        val timeDigits = timePart.trimEnd('Z', 'z').substringBefore('.')
        val time = parseTimeDigits(timeDigits) ?: return null
        val zone = when {
            utc -> ZoneSpec.Utc
            params.containsKey("TZID") -> {
                val tzid = params.getValue("TZID").trim().trim('"')
                runCatching { ZoneSpec.Named(ZoneId.of(tzid)) }.getOrElse {
                    warnings.add("未知时区：$tzid")
                    ZoneSpec.Floating
                }
            }
            else -> ZoneSpec.Floating
        }
        return WallTime(date, time, zone, false)
    }

    private fun parseTimeDigits(raw: String): LocalTime? {
        val digits = raw.trim()
        if (!digits.all { it in '0'..'9' }) return null
        return try {
            when (digits.length) {
                4 -> LocalTime.of(
                    digits.substring(0, 2).toInt(),
                    digits.substring(2, 4).toInt(),
                    0,
                )
                6 -> LocalTime.of(
                    digits.substring(0, 2).toInt(),
                    digits.substring(2, 4).toInt(),
                    digits.substring(4, 6).toInt(),
                )
                else -> null
            }
        } catch (_: DateTimeException) {
            null
        }
    }

    internal fun parseDuration(value: String): Duration? {
        var text = value.trim()
        var sign = 1L
        when {
            text.startsWith('-') -> {
                sign = -1L
                text = text.substring(1)
            }
            text.startsWith('+') -> {
                text = text.substring(1)
            }
        }
        if (!text.startsWith('P')) return null
        text = text.substring(1)
        var seconds = 0L
        val number = StringBuilder()
        var inTime = false
        for (ch in text) {
            if (ch == 'T') {
                inTime = true
                continue
            }
            if (ch in '0'..'9') {
                number.append(ch)
                continue
            }
            val amount = number.toString().toLongOrNull() ?: return null
            number.clear()
            val unit = when (ch) {
                'W' -> 7L * 86_400L
                'D' -> 86_400L
                'H' -> if (inTime) 3_600L else return null
                'M' -> if (inTime) 60L else return null
                'S' -> if (inTime) 1L else return null
                else -> return null
            }
            try {
                seconds = Math.addExact(seconds, Math.multiplyExact(amount, unit))
            } catch (_: ArithmeticException) {
                return null
            }
        }
        if (number.isNotEmpty()) return null
        return try {
            Duration.ofSeconds(Math.multiplyExact(seconds, sign))
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun parseRrule(value: String, warnings: MutableList<String>): Recurrence? {
        var freq: Frequency? = null
        var interval = 1
        var count: Int? = null
        var until: WallTime? = null
        val byDay = mutableListOf<ByDay>()
        val byMonthDay = mutableListOf<Int>()

        for (part in value.split(';')) {
            val eq = part.indexOf('=')
            if (eq < 0) continue
            val key = part.substring(0, eq).trim().uppercase(Locale.ROOT)
            val raw = part.substring(eq + 1).trim()
            when (key) {
                "FREQ" -> freq = when (raw.uppercase(Locale.ROOT)) {
                    "DAILY" -> Frequency.Daily
                    "WEEKLY" -> Frequency.Weekly
                    "MONTHLY" -> Frequency.Monthly
                    "YEARLY" -> Frequency.Yearly
                    else -> null
                }
                "INTERVAL" -> interval = (raw.toIntOrNull() ?: 1).coerceAtLeast(1)
                "COUNT" -> count = raw.toIntOrNull()
                "UNTIL" -> until = parseWall(raw, emptyMap(), warnings)
                "BYDAY" -> {
                    for (token in raw.split(',')) {
                        val parsed = parseByDay(token.trim())
                        if (parsed != null) byDay.add(parsed)
                        else warnings.add("无法解析重复星期：$token")
                    }
                }
                "BYMONTHDAY" -> {
                    for (token in raw.split(',')) {
                        val day = token.trim().toIntOrNull()
                        if (day != null && day in -31..31 && day != 0) {
                            byMonthDay.add(day)
                        }
                    }
                }
                "WKST", "BYMONTH", "BYSETPOS", "BYHOUR", "BYMINUTE", "BYSECOND" -> {
                    warnings.add("重复规则的 $key 暂未支持，已忽略。")
                }
            }
        }
        val f = freq ?: return null
        return Recurrence(
            freq = f,
            interval = interval,
            count = count,
            until = until,
            byDay = byDay,
            byMonthDay = byMonthDay,
        )
    }

    private fun parseByDay(token: String): ByDay? {
        val upper = token.uppercase(Locale.ROOT)
        if (upper.length < 2) return null
        val ordinal: Int
        val weekdayStr: String
        if (upper.length > 2) {
            ordinal = upper.substring(0, upper.length - 2).toIntOrNull() ?: return null
            weekdayStr = upper.substring(upper.length - 2)
        } else {
            ordinal = 0
            weekdayStr = upper
        }
        val day = when (weekdayStr) {
            "MO" -> DayOfWeek.MONDAY
            "TU" -> DayOfWeek.TUESDAY
            "WE" -> DayOfWeek.WEDNESDAY
            "TH" -> DayOfWeek.THURSDAY
            "FR" -> DayOfWeek.FRIDAY
            "SA" -> DayOfWeek.SATURDAY
            "SU" -> DayOfWeek.SUNDAY
            else -> return null
        }
        return ByDay(ordinal, day)
    }

    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch != '\\') {
                out.append(ch)
                i++
                continue
            }
            if (i + 1 >= value.length) {
                out.append('\\')
                break
            }
            when (val next = value[i + 1]) {
                'n', 'N' -> out.append('\n')
                ',' -> out.append(',')
                ';' -> out.append(';')
                '\\' -> out.append('\\')
                else -> {
                    out.append('\\')
                    out.append(next)
                }
            }
            i += 2
        }
        return out.toString()
    }

    data class Week(val start: Instant, val end: Instant, val zone: ZoneId) {
        fun localStart() = start.atZone(zone)
        fun localEndInclusive() = end.minusSeconds(1).atZone(zone)
        fun next(): Week = containing(localStart().toLocalDate().plusDays(7), zone)

        fun formatLabel(): String {
            val s = localStart()
            val e = localEndInclusive()
            return if (s.monthValue == e.monthValue) {
                "${s.monthValue}月${s.dayOfMonth}日 – ${e.dayOfMonth}日"
            } else {
                "${s.monthValue}月${s.dayOfMonth}日 – ${e.monthValue}月${e.dayOfMonth}日"
            }
        }

        companion object {
            fun containing(anchor: LocalDate, zone: ZoneId): Week {
                val daysFromMon = (anchor.dayOfWeek.value - 1).toLong()
                val monday = anchor.minusDays(daysFromMon)
                val start = localize(zone, monday.atStartOfDay())
                    ?: monday.atStartOfDay().atZone(zone).toInstant()
                val nextMonday = monday.plusDays(7)
                val end = localize(zone, nextMonday.atStartOfDay())
                    ?: nextMonday.atStartOfDay().atZone(zone).toInstant()
                return Week(start, end, zone)
            }
        }
    }

    data class Occurrence(
        val eventId: String,
        val title: String,
        val start: Instant,
        val end: Instant,
        val allDay: Boolean,
    ) {
        fun hasEnded(now: Instant): Boolean =
            if (start == end) start.isBefore(now) else !end.isAfter(now)

        fun isOngoing(now: Instant): Boolean =
            !start.isAfter(now) && now.isBefore(end)
    }

    private const val MAX_STEPS = 100_000

    fun expand(events: List<CalendarEvent>, week: Week): List<Occurrence> {
        val output = mutableListOf<Occurrence>()
        for (event in events) {
            if (!event.cancelled) expandEvent(event, week, output)
        }
        output.sortWith(
            compareBy<Occurrence> { it.start }
                .thenBy { it.title }
                .thenBy { it.eventId }
        )
        return output
    }

    private fun expandEvent(
        event: CalendarEvent,
        week: Week,
        output: MutableList<Occurrence>,
    ) {
        val fallback = week.zone
        val startWall = event.start
        val allDay = event.allDay

        val allDayDays: Long = if (allDay) {
            val days = event.end?.let { ChronoUnit.DAYS.between(startWall.date, it.date) }
                ?: event.duration?.toDays()
                ?: 1L
            days.coerceAtLeast(1L)
        } else {
            1L
        }

        val timedDuration: Duration? = when {
            allDay -> null
            event.end != null -> {
                val s = startWall.resolve(fallback)
                val e = event.end.resolve(fallback)
                if (s != null && e != null && e.isAfter(s)) Duration.between(s, e)
                else event.duration
            }
            else -> event.duration
        }

        val recurrence = event.recurrence
        if (recurrence == null) {
            pushOccurrence(event, week, startWall, allDay, allDayDays, timedDuration, output)
            return
        }

        val until = recurrence.until?.resolve(fallback)
        val boundEnd = if (until != null && until.isBefore(week.end)) until else week.end
        val lastDate = boundEnd.atZone(ZoneOffset.UTC).toLocalDate().plusDays(1)
        var generated = 0

        val firstStep = if (recurrence.count == null) {
            val dur = if (allDay) {
                Duration.ofDays(allDayDays)
            } else {
                val d = timedDuration ?: Duration.ZERO
                if (d.isNegative) Duration.ZERO else d
            }
            val earliest = week.start.minus(dur).atZone(ZoneOffset.UTC).toLocalDate().minusDays(1)
            stepNear(startWall.date, earliest, recurrence)
        } else {
            0
        }

        for (step in firstStep until firstStep + MAX_STEPS) {
            val period = recurrencePeriod(startWall.date, recurrence, step) ?: break
            if (period.isAfter(lastDate)) break
            for (date in candidateDates(startWall.date, period, recurrence)) {
                if (date.isBefore(startWall.date)) continue
                val wall = startWall.copy(date = date)
                val instant = wall.resolve(fallback) ?: continue
                if (!instant.isBefore(week.end) ||
                    (until != null && instant.isAfter(until)) ||
                    (recurrence.count != null && generated >= recurrence.count)
                ) {
                    return
                }
                generated++
                if (!isExcluded(event, wall, instant, allDay, fallback)) {
                    pushOccurrence(event, week, wall, allDay, allDayDays, timedDuration, output)
                }
            }
        }
    }

    private fun pushOccurrence(
        event: CalendarEvent,
        week: Week,
        wall: WallTime,
        allDay: Boolean,
        allDayDays: Long,
        timedDuration: Duration?,
        output: MutableList<Occurrence>,
    ) {
        val fallback = week.zone
        val start = wall.resolve(fallback) ?: return
        val end = if (allDay) {
            val endDate = wall.date.plusDays(allDayDays)
            localize(fallback, endDate.atStartOfDay()) ?: start
        } else {
            start.plus(timedDuration ?: Duration.ZERO)
        }
        if (!overlaps(start, end, week)) return
        output.add(
            Occurrence(
                eventId = event.id,
                title = event.title,
                start = start,
                end = end,
                allDay = allDay,
            )
        )
    }

    private fun overlaps(start: Instant, end: Instant, week: Week): Boolean =
        if (start == end) !start.isBefore(week.start) && start.isBefore(week.end)
        else start.isBefore(week.end) && end.isAfter(week.start)

    private fun isExcluded(
        event: CalendarEvent,
        wall: WallTime,
        instant: Instant,
        allDay: Boolean,
        fallback: ZoneId,
    ): Boolean = event.exdates.any { excluded ->
        if (allDay) excluded.date == wall.date
        else excluded.resolve(fallback) == instant
    }

    private fun stepNear(base: LocalDate, target: LocalDate, rule: Recurrence): Int {
        val days = ChronoUnit.DAYS.between(base, target)
        val months = (target.year - base.year).toLong() * 12L + (target.monthValue - base.monthValue)
        val periods = when (rule.freq) {
            Frequency.Daily -> days
            Frequency.Weekly -> days / 7L
            Frequency.Monthly -> months
            Frequency.Yearly -> months / 12L
        }
        return ((periods / rule.interval.toLong()) - 1L).coerceAtLeast(0L).toInt()
    }

    private fun recurrencePeriod(base: LocalDate, rule: Recurrence, step: Int): LocalDate? {
        val interval = rule.interval.toLong() * step.toLong()
        return runCatching {
            when (rule.freq) {
                Frequency.Daily -> base.plusDays(interval)
                Frequency.Weekly -> if (rule.byDay.isEmpty()) {
                    base.plusDays(interval * 7L)
                } else {
                    val monday = base.minusDays((base.dayOfWeek.value - 1).toLong())
                    monday.plusDays(interval * 7L)
                }
                Frequency.Monthly, Frequency.Yearly -> {
                    val months = if (rule.freq == Frequency.Yearly) interval * 12L else interval
                    base.withDayOfMonth(1).plusMonths(months)
                }
            }
        }.getOrNull()
    }

    private fun candidateDates(base: LocalDate, period: LocalDate, rule: Recurrence): List<LocalDate> {
        val dates = when (rule.freq) {
            Frequency.Daily -> if (rule.byDay.isNotEmpty() && !matchesByDay(period, rule.byDay)) {
                emptyList()
            } else {
                listOf(period)
            }
            Frequency.Weekly -> if (rule.byDay.isEmpty()) {
                listOf(period)
            } else {
                rule.byDay.mapNotNull { (_, dow) ->
                    runCatching { period.plusDays((dow.value - 1).toLong()) }.getOrNull()
                }
            }
            Frequency.Monthly, Frequency.Yearly -> monthlyDates(base, period, rule)
        }
        return dates.distinct().sorted()
    }

    private fun monthlyDates(base: LocalDate, month: LocalDate, rule: Recurrence): List<LocalDate> {
        if (rule.byMonthDay.isNotEmpty()) {
            return datesInMonth(month.year, month.monthValue, rule.byMonthDay)
                .filter { rule.byDay.isEmpty() || matchesByDay(it, rule.byDay) }
        }
        if (rule.byDay.isNotEmpty()) {
            val out = mutableListOf<LocalDate>()
            for ((ord, dow) in rule.byDay) {
                if (ord == 0) {
                    out.addAll(allWeekdaysInMonth(month.year, month.monthValue, dow))
                } else {
                    nthWeekdayInMonth(month.year, month.monthValue, dow, ord)?.let { out.add(it) }
                }
            }
            return out
        }
        return if (base.dayOfMonth <= month.lengthOfMonth()) {
            listOf(month.withDayOfMonth(base.dayOfMonth))
        } else {
            emptyList()
        }
    }

    private fun matchesByDay(date: LocalDate, byDay: List<ByDay>): Boolean =
        byDay.any { it.dayOfWeek == date.dayOfWeek }

    private fun datesInMonth(year: Int, month: Int, days: List<Int>): List<LocalDate> {
        val first = runCatching { LocalDate.of(year, month, 1) }.getOrNull() ?: return emptyList()
        val last = first.withDayOfMonth(first.lengthOfMonth())
        val out = mutableListOf<LocalDate>()
        for (day in days) {
            val date = when {
                day > 0 && day <= first.lengthOfMonth() -> first.plusDays((day - 1).toLong())
                day < 0 && -day <= first.lengthOfMonth() -> last.minusDays((-day - 1).toLong())
                else -> null
            }
            if (date != null && date.monthValue == month) out.add(date)
        }
        return out
    }

    private fun allWeekdaysInMonth(year: Int, month: Int, dow: DayOfWeek): List<LocalDate> {
        val first = LocalDate.of(year, month, 1)
        val len = first.lengthOfMonth()
        val out = mutableListOf<LocalDate>()
        for (d in 1..len) {
            val date = LocalDate.of(year, month, d)
            if (date.dayOfWeek == dow) out.add(date)
        }
        return out
    }

    private fun nthWeekdayInMonth(year: Int, month: Int, dow: DayOfWeek, ordinal: Int): LocalDate? {
        val all = allWeekdaysInMonth(year, month, dow)
        return when {
            ordinal > 0 -> all.getOrNull(ordinal - 1)
            ordinal < 0 -> all.getOrNull(all.size + ordinal)
            else -> all.firstOrNull()
        }
    }
}
