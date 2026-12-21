package com.hisabbondhu.app.domain

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.remote.AppJson
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** What an account may do in a book. In a mess: manager, assistant (writes money only) or member (reads, own meals). */
enum class BookRole(val key: String) {
    OWNER("owner"), ASSISTANT("cashier"), MEMBER("viewer");

    companion object {
        fun of(key: String?): BookRole = entries.firstOrNull { it.key == key } ?: MEMBER
    }
}

/** Details of a member, kept as JSON in the party row. Days are counted since 1970. */
@Serializable
data class MemberInfo(
    val room: String = "",
    /** Rent of the seat per month; also the share of a cost that is split by seat. */
    val rent: Long = 0,
    /** First and last day in the mess, both counted. */
    val joined: Long? = null,
    val left: Long? = null,
    val phonePrivate: Boolean = false,
) {
    /** Keeps fields of a newer app version. */
    fun toJson(raw: String?): String =
        JsonObject(parseObject(raw) - "left" - "joined" + AppJson.encodeToJsonElement(serializer(), this).jsonObject).toString()

    companion object {
        private fun parseObject(raw: String?): Map<String, kotlinx.serialization.json.JsonElement> =
            raw?.let { runCatching { AppJson.parseToJsonElement(it).jsonObject }.getOrNull() } ?: emptyMap()

        fun parse(raw: String?): MemberInfo =
            raw?.let { runCatching { AppJson.decodeFromString(serializer(), it) }.getOrNull() } ?: MemberInfo()
    }
}

/** What each meal of a day counts, in thousandths: breakfast ½, lunch 1, dinner 1. 0 = the mess does not cook it. */
@Serializable
data class MealPlan(val from: Long = 0, val weights: List<Int> = listOf(500, 1000, 1000))

/** The rules of a mess, in [BookConfig.mess]. */
@Serializable
data class MessRules(
    /** 1–28: the day a new month of accounts begins. */
    val monthStart: Int = 1,
    /** A change counts from its day on, so days that are over keep the rule they were eaten under. */
    val plans: List<MealPlan> = listOf(MealPlan()),
    /** Members change tomorrow's meals until this hour of the evening before. The server checks it too. */
    val cutoff: Int = 22,
    /** yyyy-MM: this month and all before it are closed. */
    val closed: String = "",
) {
    fun weightsOn(day: Long): List<Int> = (plans.lastOrNull { it.from <= day } ?: MealPlan()).weights.padded(0)

    fun withWeights(weights: List<Int>, today: Long): MessRules {
        if (weights == weightsOn(today)) return this
        val before = plans.filter { it.from < today }
        return copy(plans = (before.ifEmpty { listOf(MealPlan()) } + MealPlan(today, weights)).takeLast(MAX_PLANS))
    }

    private val startDay: Int get() = monthStart.coerceIn(1, 28)

    fun monthOf(day: Long): YearMonth {
        val date = LocalDate.ofEpochDay(day)
        return YearMonth.from(if (date.dayOfMonth < startDay) date.minusMonths(1) else date)
    }

    /** First day of the month, and the first day of the next. */
    fun days(month: YearMonth): LongRange = month.atDay(startDay).toEpochDay() until month.plusMonths(1).atDay(startDay).toEpochDay()

    private val closedMonth: YearMonth? get() = runCatching { YearMonth.parse(closed) }.getOrNull()

    fun isClosed(month: YearMonth): Boolean = closedMonth?.let { month <= it } ?: false

    /** Nothing can be written before this time any more. 0 = nothing is closed. */
    fun openFrom(): Long = closedMonth?.let { Dates.startOfDay(it.plusMonths(1).atDay(startDay)) } ?: 0

    /** The first day a member can still change; same rule as `firstOpenDay` on the server. */
    fun firstOpenDay(now: Long): Long {
        val today = Dates.localDate(now)
        val hour = (now - Dates.startOfDay(today)) / 3_600_000
        return today.toEpochDay() + if (hour < cutoff) 1 else 2
    }

    companion object {
        const val MAX_PLANS = 24
    }
}

/** One day of one member. No row = all meals, no guests. */
data class DayMeals(val slots: List<Int> = ALL, val guests: List<Int> = NONE) {
    /** In thousandths of a meal. */
    fun count(weights: List<Int>): Long =
        weights.indices.sumOf { i -> weights[i].toLong() * slots.padded(FULL)[i] / 1000 + weights[i].toLong() * guests.padded(0)[i] }

    fun slotsText(): String = slots.joinToString(",")
    fun guestsText(): String = guests.joinToString(",")

    companion object {
        const val FULL = 1000
        const val HALF = 500
        const val MAX_GUESTS = 50
        val ALL = listOf(FULL, FULL, FULL)
        val NONE = listOf(0, 0, 0)
        val OFF = DayMeals(slots = NONE)

        fun of(slots: String, guests: String) = DayMeals(numbers(slots).padded(FULL), numbers(guests).padded(0))
        private fun numbers(s: String): List<Int> = s.split(',').mapNotNull { it.toIntOrNull() }
    }
}

private fun List<Int>.padded(with: Int): List<Int> = List(3) { getOrElse(it) { with } }

/** Who shares an expense, and how. Stored with the entry, so a later change of habit does not change old months. */
sealed interface Split {
    data object Meal : Split
    data object Equal : Split
    data object Seat : Split
    data class Only(val ids: List<String>) : Split

    val text: String get() = when (this) {
        Meal -> "meal"
        Equal -> "equal"
        Seat -> "seat"
        is Only -> "only:" + ids.joinToString(",")
    }

    companion object {
        fun of(text: String?): Split = when {
            text == "meal" -> Meal
            text == "seat" -> Seat
            text != null && text.startsWith("only:") -> Only(text.removePrefix("only:").split(',').filter { it.isNotBlank() })
            else -> Equal
        }

        fun default(category: String?): Split = when (category) {
            "bazar" -> Meal
            "rent" -> Seat
            else -> Equal
        }
    }
}

/** Money a member leaves with the mess and gets back on leaving. It is not a payment for food or rent. */
const val ADVANCE = "advance"

/** The part of a ledger row the mess accounts need. */
data class MessTx(
    val type: TxType,
    val partyId: String?,
    val paisa: Long,
    val category: String?,
    /** Expense: the member who paid from their own pocket; null = from the money of the mess. */
    val payer: String?,
    val split: Split,
    val day: Long,
)

data class MessMember(val id: String, val name: String, val info: MemberInfo, val openingPaisa: Long = 0) {
    fun presentOn(day: Long): Boolean = day >= (info.joined ?: 0) && day <= (info.left ?: Long.MAX_VALUE)

    fun daysIn(days: LongRange): Long =
        (minOf(days.last, info.left ?: Long.MAX_VALUE) - maxOf(days.first, info.joined ?: 0) + 1).coerceAtLeast(0)
}

data class CostShare(val category: String?, val paisa: Long)

/** One member's month: due = brought + mealCost + fixed − deposit − paidSelf. */
data class MemberAccount(
    val member: MessMember,
    /** Left over from the months before: positive = still had to pay. */
    val brought: Long,
    val meals: Long,
    val mealCost: Long,
    val fixed: List<CostShare>,
    /** Deposits less money given back. */
    val deposit: Long,
    /** Shopping and bills paid from the member's own pocket. */
    val paidSelf: Long,
    /** Security money lying with the mess (all time). */
    val advance: Long,
) {
    val fixedCost: Long get() = fixed.sumOf { it.paisa }
    val cost: Long get() = mealCost + fixedCost

    /** Positive = the member has to pay, negative = gets back. */
    val due: Long get() = brought + cost - deposit - paidSelf
}

data class MessMonth(
    val month: YearMonth,
    val days: LongRange,
    /** Thousandths of a meal, up to today. */
    val meals: Long,
    /** Everything that is shared by meals. */
    val mealPool: Long,
    val fixed: List<CostShare>,
    val accounts: List<MemberAccount>,
    /** Money the manager holds at the end of the month (or now). */
    val cash: Long,
) {
    /** Paisa for one meal. */
    val rate: Long get() = if (meals > 0) mealPool * 1000 / meals else 0
    val deposits: Long get() = accounts.sumOf { it.deposit }
    val fixedTotal: Long get() = fixed.sumOf { it.paisa }
    fun of(id: String?): MemberAccount? = accounts.firstOrNull { it.member.id == id }
}

/** The accounts of a mess, worked out from its rows: every phone gets the same answer from the same book. */
class MessBook(
    private val rules: MessRules,
    private val members: List<MessMember>,
    private val txs: List<MessTx>,
    meals: Map<Pair<String, Long>, DayMeals>,
    private val openingCash: Long,
    private val today: Long,
) {
    private val exceptions = meals

    fun mealsOn(member: MessMember, day: Long): DayMeals? =
        if (member.presentOn(day)) exceptions[member.id to day] ?: DayMeals() else null

    /** Thousandths of a meal in [days], future days left out. */
    private fun mealsIn(member: MessMember, days: LongRange): Long =
        (days.first..minOf(days.last, today)).sumOf { day -> mealsOn(member, day)?.count(rules.weightsOn(day)) ?: 0 }

    /** Plates to cook on [day], for each meal: whole and half ones and guests, in thousandths. */
    fun platesOn(day: Long): List<Long> {
        val eaten = members.mapNotNull { mealsOn(it, day) }
        return List(3) { i -> eaten.sumOf { it.slots[i].toLong() + it.guests[i] * 1000L } }
    }

    /** All months from the first entry to [last], oldest first. What a member owes at the end goes into the next one. */
    fun months(last: YearMonth): List<MessMonth> {
        val first = (txs.minOfOrNull { rules.monthOf(it.day) } ?: last).coerceAtMost(last)
        val byMonth = txs.groupBy { rules.monthOf(it.day) }
        val brought = members.associateTo(HashMap()) { it.id to it.openingPaisa }
        val advance = HashMap<String, Long>()
        var cash = openingCash
        return generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= last }.map { month ->
            val rows = byMonth[month].orEmpty()
            val days = rules.days(month)
            cash += rows.sumOf { it.cashDelta() }
            rows.filter { it.category == ADVANCE && it.partyId != null }.forEach { t -> advance.merge(t.partyId!!, t.received(), Long::plus) }
            val result = month(month, days, rows, brought, advance, cash)
            result.accounts.forEach { brought[it.member.id] = it.due }
            result
        }.toList()
    }

    private fun month(
        month: YearMonth, days: LongRange, rows: List<MessTx>, brought: Map<String, Long>, advance: Map<String, Long>, cash: Long,
    ): MessMonth {
        val meals = members.map { mealsIn(it, days) }
        val stay = members.map { it.daysIn(days) }
        val costs = rows.filter { it.type == TxType.EXPENSE }
        val pool = costs.filter { it.split == Split.Meal }.sumOf { it.paisa }
        val mealCost = share(pool, meals, stay)

        val fixed = costs.filter { it.split != Split.Meal }.groupBy { it.category to it.split }.map { (key, group) ->
            val total = group.sumOf { it.paisa }
            val weights = when (val split = key.second) {
                Split.Seat -> members.indices.map { members[it].info.rent * stay[it] }
                is Split.Only -> members.map { if (it.id in split.ids) 1L else 0L }
                else -> stay
            }
            CostShare(key.first, total) to share(total, weights, stay)
        }
        val accounts = members.mapIndexed { i, m ->
            val own = rows.filter { it.partyId == m.id && it.category != ADVANCE }
            MemberAccount(
                member = m,
                brought = brought[m.id] ?: 0,
                meals = meals[i],
                mealCost = mealCost[i],
                fixed = fixed.map { (cost, shares) -> CostShare(cost.category, shares[i]) }.merged(),
                deposit = own.sumOf { it.received() },
                paidSelf = costs.filter { it.payer == m.id }.sumOf { it.paisa },
                advance = advance[m.id] ?: 0,
            )
        }
        return MessMonth(month, days, meals.sum(), pool, fixed.map { it.first }.merged(), accounts, cash)
    }

    private fun List<CostShare>.merged(): List<CostShare> =
        groupBy { it.category }.map { (category, group) -> CostShare(category, group.sumOf { it.paisa }) }.filter { it.paisa != 0L }

    private fun MessTx.received(): Long = when (type) {
        TxType.PAYMENT_IN -> paisa
        TxType.PAYMENT_OUT -> -paisa
        else -> 0
    }

    private fun MessTx.cashDelta(): Long = if (type == TxType.EXPENSE && payer != null) 0 else Ledger.cashDelta(type, paisa)

    companion object {
        /** By [weights]; when nobody has any (no meal yet, no seat rent set), by days in the mess. */
        fun share(total: Long, weights: List<Long>, fallback: List<Long>): List<Long> =
            allocate(total, if (weights.any { it > 0 }) weights else fallback)

        /** Whole paisa that always add up to [total]: what is left after rounding down goes one by one to the first in the list. */
        fun allocate(total: Long, weights: List<Long>): List<Long> {
            val sum = weights.sumOf { it }
            if (sum <= 0) return weights.map { 0 }
            val parts = weights.map { w ->
                val (q, r) = (BigInteger.valueOf(total) * BigInteger.valueOf(w)).divideAndRemainder(BigInteger.valueOf(sum))
                if (r.signum() < 0) q.toLong() - 1 else q.toLong()
            }.toMutableList()
            var rest = total - parts.sum()
            for (i in parts.indices) if (rest > 0 && weights[i] > 0) { parts[i]++; rest-- }
            return parts
        }
    }
}
