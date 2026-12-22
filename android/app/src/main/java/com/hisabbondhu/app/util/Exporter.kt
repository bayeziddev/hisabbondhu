package com.hisabbondhu.app.util

import android.content.Context
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.data.repo.MessView
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.ui.categoryText
import com.hisabbondhu.app.ui.labelRes
import com.hisabbondhu.app.ui.memberText
import com.hisabbondhu.app.ui.screens.mess.dayMs
import com.hisabbondhu.app.ui.screens.mess.splitText
import com.hisabbondhu.app.ui.unitRes
import com.hisabbondhu.app.ui.words
import java.io.File
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Data portability: users can always take their data out (Excel or CSV, JSON full backup that can be restored). */
object Exporter {
    const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")
    private val isoLocal = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    private fun fileStamp(): String = java.time.ZonedDateTime.now(Dates.zone).format(stamp)

    suspend fun transactionsCsv(context: Context, container: AppContainer, from: Long, to: Long): File =
        withContext(Dispatchers.IO) {
            val rows = container.db.dao().rowsInRange(from, to)
            val file = File(Share.exportDir(context), "hisabbondhu-transactions-${fileStamp()}.csv")
            file.bufferedWriter(Charsets.UTF_8).use { w ->
                w.write("\uFEFF") // BOM so Excel shows Bangla correctly
                w.write(
                    "date,type,party,product,quantity,rate_tk,discount_tk,total_tk,paid_tk,due_tk," +
                        "method,category,note,is_reversal,id,member\n",
                )
                rows.forEach { r ->
                    val t = r.tx
                    val cols = listOf(
                        java.time.Instant.ofEpochMilli(t.occurredAt).atZone(Dates.zone).format(isoLocal),
                        t.type.name,
                        r.partyName.orEmpty(),
                        r.productName.orEmpty(),
                        if (t.qtyMilli != 0L) (t.qtyMilli / 1000.0).toString() else "",
                        tk(t.ratePaisa),
                        tk(t.discountPaisa),
                        tk(t.totalPaisa),
                        tk(t.paidPaisa),
                        tk(t.totalPaisa - t.paidPaisa),
                        t.method.name,
                        t.category?.let { categoryText(context, it) }.orEmpty(),
                        t.note.orEmpty(),
                        if (t.reversalOf != null) "yes" else "",
                        t.id,
                        r.payerName ?: t.member?.let { memberText(context, it) }.orEmpty(),
                    )
                    w.write(cols.joinToString(",") { csv(it) })
                    w.write("\n")
                }
            }
            file
        }

    /** Entries of the period, and today's balances and stock. A personal book has no products. */
    suspend fun xlsx(context: Context, container: AppContainer, from: Long, to: Long): File = withContext(Dispatchers.IO) {
        val kind = BookKind.of(container.settings.currentBusiness()?.kind)
        val shop = kind == BookKind.SHOP
        val mess = if (kind == BookKind.MESS) container.mess.view.first() else null
        val text = { id: Int -> context.getString(id) }
        val unit = { key: String? -> key?.let { text(unitRes(it)) } }
        val entries = Sheet(
            text(R.string.all_transactions),
            listOfNotNull(
                R.string.xlsx_date, R.string.xlsx_type, if (shop) R.string.party else R.string.xlsx_person,
                R.string.product.takeIf { shop }, R.string.quantity.takeIf { shop }, R.string.unit.takeIf { shop },
                R.string.rate.takeIf { shop }, R.string.discount.takeIf { shop },
                R.string.total, R.string.xlsx_paid, R.string.due, R.string.payment_method, R.string.category,
                R.string.member_for.takeIf { !shop && mess == null }, R.string.mess_paid_by.takeIf { mess != null },
                R.string.mess_split.takeIf { mess != null }, R.string.mess_written_by.takeIf { mess != null },
                R.string.note, R.string.cancelled,
            ).map(text),
            container.db.dao().rowsInRange(from, to).map { r ->
                val t = r.tx
                val product = if (!shop) emptyList() else listOf(
                    cell(r.productName),
                    t.qtyMilli.takeIf { it != 0L }?.let { Cell.Qty(it) },
                    cell(unit(r.productUnit)),
                    t.ratePaisa.takeIf { it != 0L }?.let { Cell.Money(it) },
                    t.discountPaisa.takeIf { it != 0L }?.let { Cell.Money(it) },
                )
                listOf(Cell.Date(t.occurredAt), cell(text(t.type.labelRes(kind))), cell(r.partyName)) + product +
                    listOf(
                        Cell.Money(t.totalPaisa), Cell.Money(t.paidPaisa), Cell.Money(t.totalPaisa - t.paidPaisa),
                        cell(text(t.method.labelRes())), cell(t.category?.let { categoryText(context, it) }),
                    ) +
                    when {
                        shop -> emptyList()
                        mess == null -> listOf(cell(t.member?.let { memberText(context, it) }))
                        else -> listOf(
                            cell(r.payerName),
                            cell(if (t.type == TxType.EXPENSE) splitText(context, t.split, t.category) { mess.person(it)?.name } else null),
                            cell(r.authorName),
                        )
                    } +
                    listOf(cell(t.note), cell(if (t.reversalOf != null || r.isReversed) text(R.string.cancelled) else null))
            },
        )
        val parties = if (mess != null) messSheet(context, mess, from) else Sheet(
            text(if (shop) R.string.party else R.string.xlsx_person),
            listOf(R.string.name, R.string.xlsx_type, R.string.xlsx_phone, R.string.address, R.string.you_will_get, R.string.you_will_give, R.string.note).map(text),
            container.ledger.allParties().first().map { p ->
                listOf(
                    cell(p.party.name), cell(text(p.party.type.words(kind).one)), cell(p.party.phone), cell(p.party.address),
                    Cell.Money(maxOf(p.receivablePaisa, 0)), Cell.Money(maxOf(-p.receivablePaisa, 0)), cell(p.party.note),
                )
            },
        )
        val products = if (!shop) null else Sheet(
            text(R.string.nav_products),
            listOf(R.string.name, R.string.category, R.string.current_stock, R.string.unit, R.string.purchase_price, R.string.sale_price).map(text),
            container.ledger.products().first().map { p ->
                listOf(
                    cell(p.product.name), cell(p.product.category), Cell.Qty(p.stockMilli), cell(unit(p.product.unit)),
                    Cell.Money(p.product.purchasePricePaisa), Cell.Money(p.product.salePricePaisa),
                )
            },
        )
        val file = File(Share.exportDir(context), "hisabbondhu-${fileStamp()}.xlsx")
        Xlsx.write(file.outputStream().buffered(), listOfNotNull(entries, parties, mess?.let { mealSheet(context, it, from, to) }, products))
        file
    }

    /** What every member has eaten, paid and owes in the month that holds [from]. */
    private fun messSheet(context: Context, mess: MessView, from: Long): Sheet {
        val month = mess.month(mess.rules.monthOf(Dates.localDate(from).toEpochDay())) ?: mess.current
        val bn = context.resources.configuration.locales[0].language == "bn"
        return Sheet(
            context.getString(R.string.mess_members) + " " + Dates.formatMonth(month.month, bn),
            listOf(
                R.string.name, R.string.mess_room, R.string.xlsx_phone, R.string.mess_meals, R.string.mess_col_food, R.string.mess_col_other,
                R.string.mess_deposited, R.string.mess_paid_self, R.string.mess_col_before, R.string.mess_will_pay, R.string.mess_will_get, R.string.mess_advance_held,
            ).map(context::getString),
            month.accounts.map { a ->
                listOf(
                    cell(a.member.name), cell(a.member.info.room), cell(mess.person(a.member.id)?.phone), Cell.Qty(a.meals),
                    Cell.Money(a.mealCost), Cell.Money(a.fixedCost), Cell.Money(a.deposit), Cell.Money(a.paidSelf), Cell.Money(a.brought),
                    Cell.Money(maxOf(a.due, 0)), Cell.Money(maxOf(-a.due, 0)), Cell.Money(a.advance),
                )
            },
        )
    }

    /** One row a day, one column a member. */
    private fun mealSheet(context: Context, mess: MessView, from: Long, to: Long): Sheet {
        val first = maxOf(Dates.localDate(from).toEpochDay(), mess.months.first().days.first)
        val days = first..minOf(Dates.localDate(to - 1).toEpochDay(), mess.today)
        val people = mess.members.filter { it.daysIn(days) > 0 }
        return Sheet(
            context.getString(R.string.mess_meal_sheet),
            listOf(context.getString(R.string.xlsx_date)) + people.map { it.name },
            days.map { day ->
                val weights = mess.rules.weightsOn(day)
                listOf<Cell?>(Cell.Date(dayMs(day))) + people.map { m -> mess.book.mealsOn(m, day)?.let { Cell.Qty(it.count(weights)) } }
            },
        )
    }

    suspend fun fullBackupJson(context: Context, container: AppContainer): File = withContext(Dispatchers.IO) {
        val file = File(Share.exportDir(context), "hisabbondhu-backup-${fileStamp()}.json")
        file.writeText(container.backup.encode(container.backup.create()), Charsets.UTF_8)
        file
    }

    /** A backup file of every book on this phone. */
    suspend fun allBackups(context: Context, container: AppContainer): List<File> = withContext(Dispatchers.IO) {
        container.settings.allBooks().mapIndexed { i, slot ->
            val backup = container.backupOf(slot.file)
            File(Share.exportDir(context), "hisabbondhu-backup-${fileStamp()}-${i + 1}.json").apply { writeText(backup.encode(backup.create()), Charsets.UTF_8) }
        }
    }

    private fun tk(paisa: Long): String {
        val sign = if (paisa < 0) "-" else ""
        val a = kotlin.math.abs(paisa)
        return sign + (a / 100).toString() + "." + (a % 100).toString().padStart(2, '0')
    }

    private fun csv(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        // Prevent CSV/formula injection when opened in spreadsheet apps.
        val safe = if (value.startsWith("=") || value.startsWith("+") || value.startsWith("@")) "'$value" else value
        return if (needsQuote) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
