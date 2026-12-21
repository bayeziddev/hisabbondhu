package com.hisabbondhu.app.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.core.app.LocaleManagerCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.MainActivity
import com.hisabbondhu.app.R
import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Money
import com.hisabbondhu.app.domain.BillItem
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.PartyType
import kotlinx.coroutines.flow.first

/** Once a day: customers whose collection date has arrived (in a personal book, anyone whose return date has), and monthly bills. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as HisabApp).container
        if (!container.settings.remindersEnabled.first()) return Result.success()
        val endOfToday = Dates.startOfToday() + 24L * 60 * 60 * 1000
        val hideAmounts = container.settings.lock.first().on
        val today = Dates.localDate(Dates.now())
        val books = container.settings.allBooks()
        books.forEachIndexed { index, slot ->
            val kind = BookKind.of(slot.profile.kind)
            val from = NotifiedBook(index, slot.file, slot.profile.name.takeIf { books.size > 1 && !hideAmounts })
            val bills = BookConfig.parse(slot.profile.config).bills.filter { it.remindOn(today) }.sortedBy { it.dueDate }
            if (bills.isNotEmpty() && slot.own) Notifications.showBills(applicationContext, bills, hideAmounts, from)
            if (kind == BookKind.MESS) {
                MessReminders.rent(applicationContext, container, slot, today, hideAmounts, from)
                return@forEachIndexed // members have no date of their own to pay on
            }
            val due = container.database(slot.file).dao().dueReminders(endOfToday).let { list ->
                if (kind == BookKind.PERSONAL) list.filter { it.receivablePaisa != 0L }
                else list.filter { it.party.type == PartyType.CUSTOMER && it.receivablePaisa > 0 }
            }
            if (due.isEmpty()) return@forEachIndexed
            Notifications.showDueReminder(
                applicationContext,
                count = due.size,
                receivable = due.sumOf { maxOf(it.receivablePaisa, 0) },
                payable = due.sumOf { maxOf(-it.receivablePaisa, 0) },
                kind = kind,
                hideAmounts = hideAmounts,
                from = from,
            )
        }
        return Result.success()
    }
}

/** Whose reminder it is. The name is shown only when there are several books; a tap opens that book. */
data class NotifiedBook(val index: Int = 0, val file: String? = null, val name: String? = null)

object Notifications {
    const val CHANNEL_REMINDERS = "reminders"

    /** Below Android 13 the in-app language only applies to activities, so workers and widgets must ask for it. */
    fun localized(context: Context): Context {
        val locales = LocaleManagerCompat.getApplicationLocales(context)
        if (locales.isEmpty) return context
        val config = Configuration(context.resources.configuration).apply { setLocale(locales[0]) }
        return context.createConfigurationContext(config)
    }

    fun createChannels(app: Context) {
        val context = localized(app)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_REMINDERS,
                    context.getString(R.string.notif_channel_reminders),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = context.getString(R.string.notif_channel_reminders_desc) },
            )
        }
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun showDueReminder(app: Context, count: Int, receivable: Long, payable: Long = 0, kind: BookKind = BookKind.SHOP, hideAmounts: Boolean = false, from: NotifiedBook = NotifiedBook()) {
        if (!canNotify(app)) return
        val context = localized(app)
        val bengali = context.resources.configuration.locales[0].language == "bn"
        val personal = kind == BookKind.PERSONAL
        val countText = if (bengali) Money.toBengaliDigits(count.toString()) else count.toString()
        show(
            context, 1001 + from.index * 10, from,
            title = context.getString(if (personal) R.string.notif_personal_title else R.string.notif_due_title, countText),
            text = if (hideAmounts) context.getString(R.string.notif_locked_text)
            else if (personal) context.getString(R.string.notif_personal_text, Money.format(receivable, bengali), Money.format(payable, bengali))
            else context.getString(R.string.notif_due_text, Money.format(receivable, bengali)),
        )
    }

    /** Rent, electricity, school fee: due tomorrow, today or a few days ago. */
    fun showBills(app: Context, bills: List<BillItem>, hideAmounts: Boolean = false, from: NotifiedBook = NotifiedBook()) {
        if (!canNotify(app)) return
        val context = localized(app)
        val bengali = context.resources.configuration.locales[0].language == "bn"
        val count = if (bengali) Money.toBengaliDigits(bills.size.toString()) else bills.size.toString()
        show(
            context, 1002 + from.index * 10, from,
            title = if (bills.size == 1 && !hideAmounts) context.getString(R.string.notif_bill_title, bills[0].name)
            else context.getString(R.string.notif_bills_title, count),
            text = if (hideAmounts) context.getString(R.string.notif_locked_text)
            else bills.joinToString(" · ") { bill ->
                val date = Dates.formatDate(Dates.startOfDay(bill.dueDate), bengali)
                if (bills.size == 1) listOfNotNull(date, bill.amountPaisa.takeIf { it > 0 }?.let { Money.format(it, bengali) }).joinToString(" · ")
                else bill.name
            },
        )
    }

    /** One line about a mess; [id] is 3–5. */
    fun showMess(app: Context, id: Int, title: Int, text: String, from: NotifiedBook) {
        if (!canNotify(app)) return
        val context = localized(app)
        show(context, 1000 + id + from.index * 10, from, context.getString(title), text)
    }

    private fun show(context: Context, id: Int, from: NotifiedBook, title: String, text: String) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_BOOK, from.file)
        }
        val pending = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(from.name)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify — ignore.
        }
    }
}
