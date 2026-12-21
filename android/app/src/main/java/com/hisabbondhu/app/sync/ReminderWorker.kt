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
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.PartyType
import kotlinx.coroutines.flow.first

/** Once a day: customers whose collection date has arrived; in a personal book, anyone whose return date has. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as HisabApp).container
        if (!container.settings.remindersEnabled.first()) return Result.success()
        val endOfToday = Dates.startOfToday() + 24L * 60 * 60 * 1000
        val kind = BookKind.of(container.settings.currentBusiness()?.kind)
        val due = container.db.dao().dueReminders(endOfToday).let { list ->
            if (kind == BookKind.PERSONAL) list.filter { it.receivablePaisa != 0L }
            else list.filter { it.party.type == PartyType.CUSTOMER && it.receivablePaisa > 0 }
        }
        if (due.isEmpty()) return Result.success()
        Notifications.showDueReminder(
            applicationContext,
            count = due.size,
            receivable = due.sumOf { maxOf(it.receivablePaisa, 0) },
            payable = due.sumOf { maxOf(-it.receivablePaisa, 0) },
            kind = kind,
            hideAmounts = container.settings.lock.first().on,
        )
        return Result.success()
    }
}

object Notifications {
    const val CHANNEL_REMINDERS = "reminders"

    /** Below Android 13 the in-app language only applies to activities, so workers must ask for it. */
    private fun localized(context: Context): Context {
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

    fun showDueReminder(app: Context, count: Int, receivable: Long, payable: Long = 0, kind: BookKind = BookKind.SHOP, hideAmounts: Boolean = false) {
        if (!canNotify(app)) return
        val context = localized(app)
        val bengali = context.resources.configuration.locales[0].language == "bn"
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val personal = kind == BookKind.PERSONAL
        val countText = if (bengali) Money.toBengaliDigits(count.toString()) else count.toString()
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(context.getString(if (personal) R.string.notif_personal_title else R.string.notif_due_title, countText))
            .setContentText(
                if (hideAmounts) context.getString(R.string.notif_locked_text)
                else if (personal) context.getString(R.string.notif_personal_text, Money.format(receivable, bengali), Money.format(payable, bengali))
                else context.getString(R.string.notif_due_text, Money.format(receivable, bengali)),
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(1001, notification)
        } catch (_: SecurityException) {
            // Permission revoked between check and notify — ignore.
        }
    }
}
