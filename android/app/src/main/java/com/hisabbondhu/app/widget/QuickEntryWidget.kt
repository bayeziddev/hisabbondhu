package com.hisabbondhu.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.hisabbondhu.app.HisabApp
import com.hisabbondhu.app.MainActivity
import com.hisabbondhu.app.R
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.TxType
import com.hisabbondhu.app.sync.Notifications
import com.hisabbondhu.app.ui.labelRes
import kotlinx.coroutines.launch

/**
 * Home screen widget: one tap opens a new expense, the other a new sale (income in a personal book) in the open book.
 * It never shows amounts, because anyone can see a home screen. With the app lock on, the PIN is asked first.
 */
class QuickEntryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        (context.applicationContext as HisabApp).container.appScope.launch {
            try {
                show(context.applicationContext, manager, ids)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** After the open book, its name or the language changed. */
        suspend fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, QuickEntryWidget::class.java))
            if (ids.isNotEmpty()) show(app, manager, ids)
        }

        private suspend fun show(app: Context, manager: AppWidgetManager, ids: IntArray) {
            manager.updateAppWidget(ids, views(app))
        }

        suspend fun views(app: Context): RemoteViews {
            val book = (app.applicationContext as HisabApp).container.settings.currentBusiness()
            val kind = BookKind.of(book?.kind)
            val text = Notifications.localized(app)
            val second = when (kind) {
                BookKind.PERSONAL -> TxType.CASH_IN
                BookKind.MESS -> TxType.PAYMENT_IN
                BookKind.SHOP -> TxType.SALE
            }
            return RemoteViews(app.packageName, R.layout.widget_quick_entry).apply {
                setTextViewText(R.id.widget_title, book?.name?.ifBlank { null } ?: text.getString(R.string.app_name))
                setTextViewText(R.id.widget_expense_text, text.getString(if (kind == BookKind.MESS) R.string.mess_bazar else TxType.EXPENSE.labelRes(kind)))
                setTextViewText(R.id.widget_second_text, text.getString(second.labelRes(kind)))
                setOnClickPendingIntent(R.id.widget_title, open(app, null))
                setOnClickPendingIntent(R.id.widget_expense, open(app, TxType.EXPENSE))
                setOnClickPendingIntent(R.id.widget_second, open(app, second))
            }
        }

        private fun open(app: Context, type: TxType?): PendingIntent {
            val intent = Intent(app, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_NEW_ENTRY, type?.name)
            // The request code tells the buttons apart: extras alone do not make another PendingIntent.
            return PendingIntent.getActivity(app, 2000 + (type?.ordinal ?: 99), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        fun canAdd(context: Context): Boolean =
            android.os.Build.VERSION.SDK_INT >= 26 && AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

        /** The launcher asks the user where to put it. */
        fun add(context: Context) {
            if (canAdd(context) && android.os.Build.VERSION.SDK_INT >= 26) {
                AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, QuickEntryWidget::class.java), null, null)
            }
        }
    }
}
