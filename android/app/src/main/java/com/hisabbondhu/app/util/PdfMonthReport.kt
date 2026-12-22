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
import com.hisabbondhu.app.ui.categoryText
import com.hisabbondhu.app.ui.memberText
import com.hisabbondhu.app.ui.screens.reports.GroupTotal
import com.hisabbondhu.app.ui.screens.reports.PersonalReportUi
import com.hisabbondhu.app.ui.screens.reports.percentOf
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One month of a personal book as an A4 PDF (works offline). */
object PdfMonthReport {
    const val W = 595
    const val H = 842
    private const val M = 36f

    suspend fun create(context: Context, report: PersonalReportUi, bookName: String): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        draw(context, report, bookName) {
            page?.let { doc.finishPage(it) }
            doc.startPage(PdfDocument.PageInfo.Builder(W, H, ++pageNo).create()).also { page = it }.canvas
        }
        page?.let { doc.finishPage(it) }
        val file = File(Share.exportDir(context), "month-${report.month}-${System.currentTimeMillis()}.pdf")
        file.outputStream().use { doc.writeTo(it) }
        doc.close()
        file
    }

    /** Draws the report; [nextPage] gives a fresh A4 canvas each time one is needed. */
    fun draw(context: Context, report: PersonalReportUi, bookName: String, nextPage: () -> Canvas) {
        val bn = context.resources.configuration.locales[0].language == "bn"
        val regular = ResourcesCompat.getFont(context, R.font.hind_siliguri_regular) ?: Typeface.DEFAULT
        val bold = ResourcesCompat.getFont(context, R.font.hind_siliguri_bold) ?: Typeface.DEFAULT_BOLD
        fun paint(size: Float, tf: Typeface, color: String = "#212529") = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; typeface = tf; this.color = Color.parseColor(color)
        }
        val title = paint(18f, bold, "#087F5B")
        val h = paint(12f, bold)
        val body = paint(11f, regular)
        val muted = paint(9f, regular, "#6C757D")
        val line = Paint().apply { color = Color.parseColor("#DEE2E6"); strokeWidth = 1f }
        fun m(p: Long) = Money.format(p, bn)
        fun s(id: Int, vararg args: Any) = context.getString(id, *args)
        fun percent(amount: Long, total: Long) =
            s(R.string.percent, percentOf(amount, total).toString().let { if (bn) Money.toBengaliDigits(it) else it })

        lateinit var canvas: Canvas
        var y = M

        fun text(t: String, x: Float, p: TextPaint, width: Int, end: Boolean = false): Float {
            val align = if (end) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            val layout = StaticLayout.Builder.obtain(t, 0, t.length, p, width).setAlignment(align).build()
            canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
            return layout.height.toFloat()
        }
        fun newPage() {
            canvas = nextPage()
            y = M
        }
        fun row(label: String, middle: String, value: String, p: TextPaint = body) {
            if (y > H - 70) newPage()
            val height = text(label, M, p, 300)
            text(middle, M + 300, muted, 100, end = true)
            text(value, M + 400, p, 123, end = true)
            y += height + 4f
        }
        fun section(name: String, items: List<GroupTotal>, total: Long, label: (String?) -> String) {
            if (items.isEmpty()) return
            if (y > H - 110) newPage()
            y += 12f
            y += text(name, M, h, 400) + 2f
            canvas.drawLine(M, y, W - M, y, line)
            y += 5f
            items.forEach { row(label(it.key), percent(it.amount, total), m(it.amount)) }
        }

        newPage()
        val sum = report.summary
        val full = (W - 2 * M).toInt()
        y += text(bookName.ifBlank { s(R.string.app_name) }, M, title, full)
        y += text(s(R.string.report_month) + " • " + Dates.formatMonth(report.month, bn), M, h, full)
        y += text(s(R.string.pdf_generated_on, Dates.formatDateTime(Dates.now(), bn)), M, muted, full) + 12f
        val left = sum.income - sum.spent
        row(s(R.string.month_income), "", m(sum.income), h)
        row(s(R.string.list_expense), "", m(sum.spent), h)
        row(s(if (left < 0) R.string.month_short else R.string.month_left), "", m(kotlin.math.abs(left)), h)
        if (report.lastSpent > 0) y += text(s(R.string.last_month_value, m(report.lastSpent)), M, muted, full)
        section(s(R.string.top_categories), report.categories, sum.spent) { categoryText(context, it) }
        if (sum.purchases != 0L) row(s(R.string.spent_on_credit), "", m(sum.purchases))
        if (report.members.any { it.key != null }) section(s(R.string.by_member), report.members, sum.spent) { memberText(context, it) }
        section(s(R.string.income_sources), report.income, sum.income) { categoryText(context, it) }
        if (y > H - 90) newPage()
        y += 14f
        y += text(s(R.string.personal_disclaimer), M, muted, full)
        y = H - 40f
        text(s(R.string.pdf_footer_plain), M, muted, full)
    }
}
