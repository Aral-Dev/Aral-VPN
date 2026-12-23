package com.aral.vpn.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One calendar day of tunnel traffic recorded on this device. */
data class DailyUsage(val date: LocalDate, val up: Long, val down: Long) {
    val total: Long get() = up + down

    /** The same day without any traffic, used to fill gaps in a chart. */
    companion object {
        fun empty(date: LocalDate) = DailyUsage(date, 0L, 0L)
    }
}

enum class UsageRange { DAY, WEEK, MONTH }

/** A bar of the usage chart: one day, one week or one month. */
data class UsageBucket(val label: String, val up: Long, val down: Long) {
    val total: Long get() = up + down
}

/**
 * Aggregates the per-day traffic log into the daily / weekly / monthly views
 * of the usage screen. Weeks start on Saturday, which is what a Persian
 * calendar considers the first day of the week.
 */
object UsageStats {

    /** Days kept in storage (about four months of history). */
    const val MAX_DAYS = 120

    const val DAY_KEY_PATTERN = "yyyy-MM-dd"

    fun dayKey(date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern(DAY_KEY_PATTERN, Locale.US))

    fun parseKey(key: String): LocalDate? =
        runCatching { LocalDate.parse(key) }.getOrNull()

    fun weekStart(date: LocalDate): LocalDate =
        date.minusDays(((date.dayOfWeek.value - DayOfWeek.SATURDAY.value + 7) % 7).toLong())

    fun monthStart(date: LocalDate): LocalDate = date.withDayOfMonth(1)

    /** Sum of a range, only counting days that actually exist in [days]. */
    fun totalIn(days: List<DailyUsage>, from: LocalDate, to: LocalDate): Long =
        days.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }.sumOf { it.total }

    fun sumUp(days: List<DailyUsage>, from: LocalDate, to: LocalDate): Long =
        days.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }.sumOf { it.up }

    fun sumDown(days: List<DailyUsage>, from: LocalDate, to: LocalDate): Long =
        days.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }.sumOf { it.down }

    /**
     * Bars for the chart, oldest first and always contiguous (empty periods
     * are zero bars rather than gaps).
     */
    fun buckets(
        days: List<DailyUsage>,
        range: UsageRange,
        today: LocalDate = LocalDate.now()
    ): List<UsageBucket> {
        val byDate = days.associateBy { it.date }
        val fa = Locale.getDefault().language == "fa"
        return when (range) {
            UsageRange.DAY -> {
                val fmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
                (6 downTo 0).map { back ->
                    val date = today.minusDays(back.toLong())
                    val d = byDate[date]
                    UsageBucket(
                        label = if (fa) FA_SHORT_WEEKDAYS[date.dayOfWeek.value - 1]
                        else date.format(fmt),
                        up = d?.up ?: 0L,
                        down = d?.down ?: 0L
                    )
                }
            }

            UsageRange.WEEK -> {
                val fmt = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
                val thisWeek = weekStart(today)
                (5 downTo 0).map { back ->
                    val start = thisWeek.minusWeeks(back.toLong())
                    val end = start.plusDays(6)
                    val (jm, jd) = if (fa) jalaliMonthDay(start) else 0 to 0
                    UsageBucket(
                        label = if (fa) "$jd ${FA_MONTHS[jm - 1]}" else start.format(fmt),
                        up = sumUp(days, start, end),
                        down = sumDown(days, start, end)
                    )
                }
            }

            UsageRange.MONTH -> {
                val fmt = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
                val thisMonth = monthStart(today)
                (5 downTo 0).map { back ->
                    val start = thisMonth.minusMonths(back.toLong())
                    val end = start.plusMonths(1).minusDays(1)
                    val (jm, _) = if (fa) jalaliMonthDay(start) else 0 to 0
                    UsageBucket(
                        label = if (fa) FA_MONTHS[jm - 1] else start.format(fmt),
                        up = sumUp(days, start, end),
                        down = sumDown(days, start, end)
                    )
                }
            }
        }
    }

    private val FA_SHORT_WEEKDAYS = listOf("دوش", "سه‌ش", "چها", "پنج", "جمع", "شنب", "یکش")
    private val FA_MONTHS = listOf(
        "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    )

    /** Gregorian date → Jalali (month, day). */
    private fun jalaliMonthDay(date: LocalDate): Pair<Int, Int> {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy = date.year
        val gm = date.monthValue
        val gd = date.dayOfMonth
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 +
            (gy2 + 399) / 400 + gd + gdm[gm - 1]
        days -= 12053 * (days / 12053)
        if (days > 365) days = (days - 1) % 365 else days = days
        return if (days < 186) {
            (1 + days / 31) to (1 + days % 31)
        } else {
            (7 + (days - 186) / 30) to (1 + (days - 186) % 30)
        }
    }
}
