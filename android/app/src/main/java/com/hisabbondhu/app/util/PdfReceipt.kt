package com.hisabbondhu.app.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.Qty
import com.hisabbondhu.app.data.local.TxRow
import com.hisabbondhu.app.domain.Memo
import com.hisabbondhu.app.ui.unitRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil

/** What is printed on a sale receipt (cash memo). [balancePaisa] = everything the customer owes now, or null. */
class ReceiptData(
    val rows: List<TxRow>,
    val shopName: String,
    val shopPhone: String,
    val shopAddress: String,
    val balancePaisa: Long?,
)

/** Sale receipt: A5-wide, as tall as its content, so it reads well on a phone. Works offline. */
object PdfReceipt {
    const val WIDTH = 420
    private const val M = 28f
    private const val INNER = WIDTH - 2 * 28

    suspend fun create(context: Context, data: ReceiptData): File = withContext(Dispatchers.IO) {
        val height = ceil(render(context, data, null)).toInt()
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH, height, 1).create())
            render(context, data, page.canvas)
            doc.finishPage(page)
            File(Share.exportDir(context), "memo-${Memo.number(data.rows.first())}.pdf")
                .also { f -> f.outputStream().use { doc.writeTo(it) } }
        } finally {
            doc.close()
        }
    }

    /** Draws the receipt and returns its height; with a null [canvas] it only measures. */
    fun render(context: Context, data: ReceiptData, canvas: Canvas?): Float {
        val bn = context.resources.configuration.locales[0].language == "bn"
        val regular = ResourcesCompat.getFont(context, R.font.hind_siliguri_regular) ?: Typeface.DEFAULT
        val bold = ResourcesCompat.getFont(context, R.font.hind_siliguri_bold) ?: Typeface.DEFAULT_BOLD
        fun paint(size: Float, tf: Typeface, color: String = "#212529") = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; typeface = tf; this.color = Color.parseColor(color)
        }
        val title = paint(19f, bold, "#087F5B")
        val head = paint(11f, bold)
        val body = paint(11f, regular)
        val muted = paint(9.5f, regular, "#6C757D")
        val total = paint(14f, bold)
        val due = paint(12f, bold, "#C92A2A")
        val line = Paint().apply { color = Color.parseColor("#DEE2E6"); strokeWidth = 1f }
        fun m(p: Long) = Money.format(p, bn)

        val left = Layout.Alignment.ALIGN_NORMAL
        val right = Layout.Alignment.ALIGN_OPPOSITE
        val center = Layout.Alignment.ALIGN_CENTER
        var y = M

        fun text(s: String, x: Float, width: Int, p: TextPaint, align: Layout.Alignment = left): Float {
            val layout = StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(align).build()
            canvas?.run { save(); translate(x, y); layout.draw(this); restore() }
            return layout.height.toFloat()
        }
        fun rule() {
            y += 6f
            canvas?.drawLine(M, y, WIDTH - M, y, line)
            y += 6f
        }
        fun pair(label: String, value: String, p: TextPaint) {
            val a = text(label, M, INNER / 2, p)
            val b = text(value, M + INNER / 2, INNER / 2, p, right)
            y += maxOf(a, b) + 2f
        }

        canvas?.drawColor(Color.WHITE)
        val sum = Memo.merge(data.rows)
        y += text(data.shopName.ifBlank { context.getString(R.string.app_name) }, M, INNER, title, center)
        listOf(data.shopAddress, data.shopPhone).filter { it.isNotBlank() }.forEach { y += text(it, M, INNER, muted, center) }
        y += 6f
        y += text(context.getString(R.string.receipt_title), M, INNER, head, center)
        rule()
        val a = text(context.getString(R.string.receipt_no, Memo.number(sum)), M, INNER / 2, muted)
        val b = text(Dates.formatDateTime(sum.tx.occurredAt, bn), M + INNER / 2, INNER / 2, muted, right)
        y += maxOf(a, b)
        sum.partyName?.let { name ->
            y += text(context.getString(R.string.receipt_customer, name + sum.partyPhone?.let { "  •  $it" }.orEmpty()), M, INNER, body)
        }
        rule()

        data.rows.filter { it.productName != null }.forEach { r ->
            val unit = r.productUnit?.let { " " + context.getString(unitRes(it)) }.orEmpty()
            val gross = r.tx.totalPaisa + r.tx.discountPaisa
            val name = text(r.productName.orEmpty(), M, INNER - 110, head)
            text(m(gross), WIDTH - M - 100, 100, body, right)
            y += name
            y += text(Qty.format(r.tx.qtyMilli, bn) + unit + " × " + m(r.tx.ratePaisa), M, INNER - 110, muted) + 4f
        }
        if (data.rows.any { it.productName != null }) rule()

        if (sum.tx.discountPaisa != 0L) {
            pair(context.getString(R.string.receipt_subtotal), m(sum.tx.totalPaisa + sum.tx.discountPaisa), body)
            pair(context.getString(R.string.discount), m(-sum.tx.discountPaisa), body)
        }
        pair(context.getString(R.string.total), m(sum.tx.totalPaisa), total)
        pair(context.getString(R.string.receipt_paid), m(sum.tx.paidPaisa), body)
        if (sum.tx.duePaisa > 0) pair(context.getString(R.string.due), m(sum.tx.duePaisa), due)
        if (data.balancePaisa != null && data.balancePaisa > 0) {
            pair(context.getString(R.string.receipt_balance, Dates.formatDate(Dates.now(), bn)), m(data.balancePaisa), body)
        }
        sum.tx.note?.let { rule(); y += text(context.getString(R.string.note) + ": " + it, M, INNER, muted) }
        y += 14f
        y += text(context.getString(R.string.receipt_thanks), M, INNER, head, center)
        y += text(context.getString(R.string.pdf_footer), M, INNER, muted, center)
        return y + M
    }
}
