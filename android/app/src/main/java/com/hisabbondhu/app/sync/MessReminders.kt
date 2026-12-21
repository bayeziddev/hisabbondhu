package com.hisabbondhu.app.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.repo.MessRepository
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.toPayWithRent
import java.time.LocalDate
import kotlinx.coroutines.flow.first

/** At 8 in the evening, from what this phone last synced: is it this member's turn to shop tomorrow? */
class MessEveningWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as HisabApp).container
        MessReminders.each(container) { slot, from ->
            val board = BookConfig.parse(slot.profile.config).board
            val tomorrow = Dates.localDate(Dates.now()).toEpochDay() + 1
            if (slot.me != null && board.turnOn(tomorrow) == slot.me) {
                val hide = container.settings.lock.first().on
                val list = if (hide) "" else board.toBuy.joinToString(", ") { it.text }
                Notifications.showMess(
                    applicationContext, 3, R.string.notif_mess_turn,
                    list.ifEmpty { Notifications.localized(applicationContext).getString(R.string.notif_mess_turn_text) }, from,
                )
            }
        }
        return Result.success()
    }
}

object MessReminders {
    /** Every mess on the phone, unless reminders are switched off. */
    suspend fun each(container: AppContainer, block: suspend (BookSlot, NotifiedBook) -> Unit) {
        if (!container.settings.remindersEnabled.first()) return
        val books = container.settings.allBooks()
        val hide = container.settings.lock.first().on
        books.forEachIndexed { index, slot ->
            if (BookKind.of(slot.profile.kind) == BookKind.MESS) {
                block(slot, NotifiedBook(index, slot.file, slot.profile.name.takeIf { books.size > 1 && !hide }))
            }
        }
    }

    /** Notices of somebody else that came with a sync. Each is told once, and never an old one after joining. */
    suspend fun newNotices(app: Context, container: AppContainer) {
        val seen = container.settings.noticesSeen()
        val recent = maxOf(seen, Dates.now() - NEW_FOR_MS)
        val hide = container.settings.lock.first().on
        var newest = seen
        each(container) { slot, from ->
            val notice = BookConfig.parse(slot.profile.config).board.notices.maxByOrNull { it.at } ?: return@each
            newest = maxOf(newest, notice.at)
            if (slot.own || notice.at <= recent) return@each
            Notifications.showMess(
                app, 4, R.string.notif_mess_notice,
                if (hide) Notifications.localized(app).getString(R.string.notif_locked_text) else notice.text, from,
            )
        }
        if (newest > seen) container.settings.setNoticesSeen(newest)
    }

    suspend fun rent(app: Context, container: AppContainer, slot: BookSlot, today: LocalDate, hideAmounts: Boolean, from: NotifiedBook) {
        val board = BookConfig.parse(slot.profile.config).board
        if (!board.remindRentOn(today)) return
        val view = MessRepository.load(container.database(slot.file), slot)
        val pay = view.current.of(slot.me)?.toPayWithRent(view.today) ?: return
        if (pay <= 0) return
        val context = Notifications.localized(app)
        val bengali = context.resources.configuration.locales[0].language == "bn"
        val day = board.rentDay.toString().let { if (bengali) Money.toBengaliDigits(it) else it }
        Notifications.showMess(
            app, 5, R.string.notif_mess_rent,
            if (hideAmounts) context.getString(R.string.notif_locked_text)
            else context.getString(R.string.notif_mess_rent_text, Money.format(pay, bengali), day), from,
        )
    }

    private const val NEW_FOR_MS = 3 * 86_400_000L
}
