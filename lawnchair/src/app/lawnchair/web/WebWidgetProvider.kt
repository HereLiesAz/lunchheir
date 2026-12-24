package app.lawnchair.web

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.android.launcher3.R

/** A native hosted widget: snapshot in the collection, live page when opened. */
class WebWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { update(context, manager, it) }
        WebSnapshotWorker.renderNow(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach {
            WebWidgetStore.remove(context, it)
            WebSnapshotStore.remove(context, it)
        }
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        super.onRestored(context, oldWidgetIds, newWidgetIds)
        WebWidgetStore.restoreIds(context, oldWidgetIds, newWidgetIds)
        newWidgetIds.forEach { update(context, AppWidgetManager.getInstance(context), it) }
        WebSnapshotWorker.renderNow(context)
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, WebWidgetProvider::class.java))
                .forEach { update(context, manager, it) }
        }

        fun update(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.web_widget)
            val config = WebWidgetStore.get(context, widgetId)
            if (config == null) {
                views.setTextViewText(R.id.web_widget_title, context.getString(R.string.web_widget_configure))
                val configure = Intent(context, WebWidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                views.setOnClickPendingIntent(
                    R.id.web_widget_root,
                    PendingIntent.getActivity(
                        context,
                        widgetId,
                        configure,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            } else {
                views.setTextViewText(R.id.web_widget_title, config.title)
                WebSnapshotStore.load(context, widgetId)?.let {
                    views.setImageViewBitmap(R.id.web_widget_snapshot, it)
                    it.recycle()
                }
                views.setContentDescription(R.id.web_widget_root, config.title)
                val open = Intent(context, WebContentActivity::class.java)
                    .putExtra(WebContentActivity.EXTRA_URL, config.url)
                    .putExtra(WebContentActivity.EXTRA_TITLE, config.title)
                    .putStringArrayListExtra(WebContentActivity.EXTRA_SELECTORS, ArrayList(config.selectors))
                views.setOnClickPendingIntent(
                    R.id.web_widget_root,
                    PendingIntent.getActivity(
                        context,
                        widgetId,
                        open,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
            manager.updateAppWidget(widgetId, views)
        }
    }
}
