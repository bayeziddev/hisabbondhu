package com.hisabbondhu.app.domain

import com.hisabbondhu.app.data.local.TxRow

/** One sale (or purchase, return) of several products = one ledger row per product sharing a `memoId`. */
object Memo {
    /**
     * Spreads the money paid now over the products, first product first. The rows always add up to exactly [paid];
     * anything above the total stays on the last row, where validation refuses it.
     */
    fun allocatePaid(totals: List<Long>, paid: Long): List<Long> {
        var left = paid
        return totals.mapIndexed { i, total ->
            val part = if (i == totals.lastIndex) left else minOf(total, left)
            left -= part
            part
        }
    }

    /** The whole memo as one row, for messages and totals. */
    fun merge(rows: List<TxRow>): TxRow {
        val first = rows.first()
        if (rows.size == 1) return first
        return first.copy(
            tx = first.tx.copy(
                qtyMilli = 0,
                ratePaisa = 0,
                discountPaisa = rows.sumOf { it.tx.discountPaisa },
                totalPaisa = rows.sumOf { it.tx.totalPaisa },
                paidPaisa = rows.sumOf { it.tx.paidPaisa },
                note = rows.firstNotNullOfOrNull { it.tx.note },
            ),
            productName = rows.mapNotNull { it.productName }.joinToString(", "),
            productUnit = null,
            isReversed = rows.any { it.isReversed },
        )
    }

    /** Short number printed on a receipt. */
    fun number(row: TxRow): String = (row.tx.memoId ?: row.tx.id).take(8).uppercase()
}
