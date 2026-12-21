package com.hisabbondhu.app.domain

import com.hisabbondhu.app.core.Dates
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable

/** How much of a month's budget is gone. [key] null = the budget for all spending together. */
data class BudgetUse(val key: String?, val spent: Long, val limit: Long) {
    enum class Level { OK, NEAR, OVER }

    val percent: Int = if (limit <= 0) 0 else (spent.coerceAtLeast(0) * 100 / limit).coerceAtMost(999).toInt()
    val level: Level = when {
        percent >= 100 -> Level.OVER
        percent >= 80 -> Level.NEAR
        else -> Level.OK
    }
}

/**
 * A bill that comes back every month (rent, electricity, school fee). [next] is the first month not paid yet, so an
 * unpaid bill stays overdue until it is written or skipped, also when a new month begins.
 */
@Serializable
data class BillItem(
    val id: String,
    val name: String,
    /** 0 = a different amount each month. */
    val amountPaisa: Long = 0,
    val category: String = BookConfig.OTHER,
    /** 1–31; a shorter month uses its last day. */
    val day: Int = 1,
    /** yyyy-MM */
    val next: String = "",
    /** Mess: who shares it, [Split.text]; null = as usual for its category. */
    val split: String? = null,
) {
    private val month: YearMonth get() = runCatching { YearMonth.parse(next) }.getOrElse { Dates.month() }

    val dueDate: LocalDate get() = dateIn(month, day)

    /** Negative when the day has passed. */
    fun daysLeft(today: LocalDate): Int = ChronoUnit.DAYS.between(today, dueDate).toInt()

    /** Paid or not needed this time: on to the month after. */
    fun done(): BillItem = copy(next = month.plusMonths(1).toString())

    /** The day before, on the day and three days after; later only the home screen keeps showing it. */
    fun remindOn(today: LocalDate): Boolean = daysLeft(today) in -3..1

    companion object {
        const val MAX = 30

        private fun dateIn(month: YearMonth, day: Int): LocalDate = month.atDay(day.coerceIn(1, month.lengthOfMonth()))

        /** This month, or the next one when the day is already over: what was due before is taken as paid. */
        fun firstMonth(day: Int, today: LocalDate): String {
            val month = YearMonth.from(today)
            return (if (dateIn(month, day) < today) month.plusMonths(1) else month).toString()
        }
    }
}
