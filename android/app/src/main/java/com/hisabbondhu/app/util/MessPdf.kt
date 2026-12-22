package com.hisabbondhu.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.core.Qty
import com.hisabbondhu.app.domain.MemberAccount
import com.hisabbondhu.app.domain.MessMonth
import com.hisabbondhu.app.ui.categoryText
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The month of a mess, or one member's statement, as an A4 PDF or as one picture for a WhatsApp group. */
object MessPdf {
    const val W = 595
    const val H = 842
    private const val M = 36f

    /** [member] = null for the whole mess. */
    suspend fun pdf(context: Context, mess: String, month: MessMonth, member: MemberAccount? = null): File = withContext(Dispatchers.IO) {
        val doc = PdfDocument()
        var pageNo = 0
        var page: PdfDocument.Page? = null
        draw(context, mess, month, member, H.toFloat()) {
            page?.let { doc.finishPage(it) }
            doc.startPage(PdfDocument.PageInfo.Builder(W, H, ++pageNo).create()).also { page = it }.canvas
        }
        page?.let { doc.finishPage(it) }
        file(context, month, "pdf").also { file -> file.outputStream().use { doc.writeTo(it) }; doc.close() }
    }

    suspend fun image(context: Context, mess: String, month: MessMonth): File = withContext(Dispatchers.IO) {
        val bitmap = bitmap(context, mess, month)
        file(context, month, "png").also { file -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** One picture as tall as it needs to be. */
    fun bitmap(context: Context, mess: String, month: MessMonth, member: MemberAccount? = null): Bitmap {
        val height = draw(context, mess, month, member, Float.MAX_VALUE) { Canvas() } // only to measure
        return Bitmap.createBitmap(W * 2, (height * 2).toInt(), Bitmap.Config.ARGB_8888).also { bitmap ->
            bitmap.eraseColor(Color.WHITE)
            draw(context, mess, month, member, Float.MAX_VALUE) { Canvas(bitmap).apply { scale(2f, 2f) } }
        }
    }

    private fun file(context: Context, month: MessMonth, type: String) =
        File(Share.exportDir(context), "mess-${month.month}-${System.currentTimeMillis()}.$type")

    /** Draws on pages of [pageHeight]; [nextPage] gives a fresh canvas each time. Returns where the last page ends. */
    fun draw(context: Context, mess: String, month: MessMonth, member: MemberAccount?, pageHeight: Float, nextPage: () -> Canvas): Float {
        val bn = context.resources.configuration.locales[0].language == "bn"
        val regular = ResourcesCompat.getFont(context, R.font.hind_siliguri_regular) ?: Typeface.DEFAULT
        val bold = ResourcesCompat.getFont(context, R.font.hind_siliguri_bold) ?: Typeface.DEFAULT_BOLD
        fun paint(size: Float, tf: Typeface, color: String = "#212529") = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size; typeface = tf; this.color = Color.parseColor(color)
        }
        val title = paint(18f, bold, "#087F5B")
        val h = paint(12f, bold)
        val body = paint(11f, regular)
        val small = paint(9.5f, regular)
        val smallBold = paint(9.5f, bold)
        val muted = paint(9f, regular, "#6C757D")
        val red = paint(9.5f, bold, "#C92A2A")
        val green = paint(9.5f, bold, "#2B8A3E")
        val line = Paint().apply { color = Color.parseColor("#DEE2E6"); strokeWidth = 1f }
        fun m(p: Long) = Money.format(p, bn)
        fun s(id: Int, vararg args: Any) = context.getString(id, *args)
        val full = (W - 2 * M).toInt()

        var canvas = nextPage()
        var y = M
        fun text(t: String, x: Float, p: TextPaint, width: Int, end: Boolean = false, lines: Int = Int.MAX_VALUE): Float {
            val align = if (end) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
            val layout = StaticLayout.Builder.obtain(t, 0, t.length, p, width).setAlignment(align)
                .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).build()
            canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
            return layout.height.toFloat()
        }
        fun room(needed: Float) {
            if (y + needed > pageHeight - M) { canvas = nextPage(); y = M }
        }
        fun pair(label: String, value: String, p: TextPaint = body) {
            room(24f)
            val height = text(label, M, p, 380)
            text(value, M + 380, p, full - 380, end = true)
            y += height + 4f
        }
        fun rule() { canvas.drawLine(M, y, W - M, y, line); y += 5f }

        y += text(mess, M, title, full)
        y += text(listOfNotNull(member?.member?.name, Dates.formatMonth(month.month, bn)).joinToString(" • "), M, h, full)
        y += text(s(R.string.pdf_generated_on, Dates.formatDateTime(Dates.now(), bn)), M, muted, full) + 10f

        if (member != null) {
            MessText.statement(context, month, member).forEach {
                if (it.total) rule()
                pair(it.label, it.value, if (it.total) h else body)
            }
            if (member.advance != 0L) { y += 6f; pair(s(R.string.mess_advance_held), m(member.advance)) }
        } else {
            pair(s(R.string.mess_rate), m(month.rate), h)
            pair(s(R.string.mess_total_meals), Qty.format(month.meals, bn))
            pair(s(R.string.mess_total_bazar), m(month.mealPool))
            month.fixed.forEach { pair(categoryText(context, it.category), m(it.paisa)) }
            pair(s(R.string.mess_total_deposit), m(month.deposits))
            pair(s(R.string.mess_cash), m(month.cash))
            y += 8f

            // name, meals, food, other costs, paid in, brought forward, result
            val widths = intArrayOf(118, 42, 66, 66, 72, 72, 87)
            fun columns(cells: List<String>, p: TextPaint, last: TextPaint = p) {
                room(34f)
                var x = M
                var tallest = 0f
                cells.forEachIndexed { i, cell ->
                    val width = widths[i] - 4
                    tallest = maxOf(tallest, text(cell, x, if (i == cells.lastIndex) last else p, width, end = i > 0, lines = 2))
                    x += widths[i]
                }
                y += tallest + 3f
                rule()
            }
            columns(
                listOf(R.string.name, R.string.mess_meals, R.string.mess_col_food, R.string.mess_col_other, R.string.mess_col_paid, R.string.mess_col_before, R.string.mess_col_result).map { s(it) },
                smallBold,
            )
            month.shown().forEach { a ->
                columns(
                    listOf(
                        a.member.name, Qty.format(a.meals, bn), m(a.mealCost), m(a.fixedCost), m(a.deposit + a.paidSelf), m(a.brought),
                        MessText.result(context, a.due) + " " + m(kotlin.math.abs(a.due)),
                    ),
                    small, if (a.due > 0) red else if (a.due < 0) green else small,
                )
            }
        }
        y += 10f
        room(24f)
        y += text(s(R.string.pdf_footer_plain), M, muted, full)
        return y + M
    }
}
