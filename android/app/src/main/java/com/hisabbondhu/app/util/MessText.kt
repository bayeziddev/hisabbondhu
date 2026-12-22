package com.hisabbondhu.app.util

import android.content.Context
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.Qty
import com.hisabbondhu.app.domain.MemberAccount
import com.hisabbondhu.app.domain.MessMonth
import com.hisabbondhu.app.ui.categoryText

/** The accounts of a mess in words: the same lines on the screen, in the PDF and in messages. */
object MessText {
    private fun bn(context: Context) = context.resources.configuration.locales[0].language == "bn"

    /** How one member's result comes about, top to bottom; [total] lines are the sums. */
    data class Line(val label: String, val value: String, val total: Boolean = false)

    fun statement(context: Context, month: MessMonth, a: MemberAccount): List<Line> {
        val b = bn(context)
        fun m(p: Long) = Money.format(p, b)
        return buildList {
            add(Line(context.getString(R.string.mess_line_meals, Qty.format(a.meals, b), m(month.rate)), m(a.mealCost)))
            a.fixed.forEach { add(Line(categoryText(context, it.category), m(it.paisa))) }
            add(Line(context.getString(R.string.mess_total_cost), m(a.cost), total = true))
            if (a.brought != 0L) add(Line(context.getString(if (a.brought > 0) R.string.mess_brought_due else R.string.mess_brought_extra), m(kotlin.math.abs(a.brought))))
            add(Line(context.getString(R.string.mess_deposited), m(a.deposit)))
            if (a.paidSelf != 0L) add(Line(context.getString(R.string.mess_paid_self), m(a.paidSelf)))
            add(Line(result(context, a.due), m(kotlin.math.abs(a.due)), total = true))
        }
    }

    fun result(context: Context, due: Long): String =
        context.getString(if (due > 0) R.string.mess_will_pay else if (due < 0) R.string.mess_will_get else R.string.balance_settled)

    /** For WhatsApp or SMS to one member. */
    fun forMember(context: Context, mess: String, month: MessMonth, a: MemberAccount): String {
        val b = bn(context)
        val head = context.getString(R.string.mess_msg_head, a.member.name, Dates.formatMonth(month.month, b))
        val lines = statement(context, month, a).joinToString("\n") { "${it.label}: ${it.value}" }
        val ask = if (a.due > 0) "\n" + context.getString(R.string.mess_msg_please) else ""
        return "$head\n$lines$ask\n— $mess"
    }

    /** For the WhatsApp group of the mess. */
    fun forGroup(context: Context, mess: String, month: MessMonth): String {
        val b = bn(context)
        fun m(p: Long) = Money.format(p, b)
        val sums = listOf(
            R.string.mess_rate to m(month.rate),
            R.string.mess_total_meals to Qty.format(month.meals, b),
            R.string.mess_total_bazar to m(month.mealPool),
            R.string.mess_other_costs to m(month.fixedTotal),
            R.string.mess_total_deposit to m(month.deposits),
            R.string.mess_cash to m(month.cash),
        ).joinToString("\n") { (label, value) -> context.getString(label) + ": " + value }
        val people = month.shown().joinToString("\n") { "• ${it.member.name}: ${result(context, it.due)} ${m(kotlin.math.abs(it.due))}" }
        return "$mess — ${Dates.formatMonth(month.month, b)}\n\n$sums\n\n$people"
    }
}

/** Members who were there in this month, or still have something open. */
fun MessMonth.shown(): List<MemberAccount> =
    accounts.filter { it.member.daysIn(days) > 0 || it.due != 0L || it.brought != 0L }.sortedByDescending { it.due }
