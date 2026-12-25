package com.maty.gastos.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.maty.gastos.MainActivity
import com.maty.gastos.R
import com.maty.gastos.data.ExpenseStore
import com.maty.gastos.data.month
import com.maty.gastos.data.total
import com.maty.gastos.ui.formatMoney
import com.maty.gastos.ui.monthName
import java.io.File
import java.time.YearMonth
import kotlin.concurrent.thread

/** Muestra lo gastado en el mes y abre la carga rápida con un toque. */
class GastosWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        thread {
            try { draw(context, manager, ids) } finally { pending.finish() }
        }
    }

    companion object {
        /** Se llama fuera del hilo principal, después de guardar. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, GastosWidget::class.java))
            if (ids.isNotEmpty()) draw(context, manager, ids)
        }

        fun canPin(context: Context): Boolean =
            AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

        /** Le pide al launcher que ponga el widget; el usuario confirma en el cartel del sistema. */
        fun pin(context: Context) {
            AppWidgetManager.getInstance(context)?.requestPinAppWidget(ComponentName(context, GastosWidget::class.java), null, null)
        }

        private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val month = YearMonth.now()
            val spent = ExpenseStore(File(context.filesDir, "gastos.json")).load().filter { it.month() == month }.total()
            fun open(code: Int, action: String) = PendingIntent.getActivity(
                context, code,
                Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val views = RemoteViews(context.packageName, R.layout.widget_gastos)
            views.setTextViewText(R.id.widget_title, "Gastaste en ${monthName(month)}")
            views.setTextViewText(R.id.widget_total, formatMoney(spent))
            views.setOnClickPendingIntent(R.id.widget_add, open(1, MainActivity.ACTION_QUICK_ADD))
            views.setOnClickPendingIntent(R.id.widget_root, open(2, Intent.ACTION_MAIN))
            manager.updateAppWidget(ids, views)
        }
    }
}
