package com.hawa.airwidget

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import kotlin.concurrent.thread

class AirWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == REFRESH) refreshInBackground(context, force = true) else super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        RefreshJob.schedule(context)
        drawAll(context)
        refreshInBackground(context, force = false)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        draw(context, manager, id, false)

    override fun onDisabled(context: Context) =
        context.getSystemService(JobScheduler::class.java).cancel(RefreshJob.ID)

    private fun refreshInBackground(context: Context, force: Boolean) {
        val age = System.currentTimeMillis() - Store(context).fetchedAt
        if (!force && age in 0..25 * 60_000) return
        if (force) drawAll(context, busy = true)
        val pending = goAsync()
        thread {
            try {
                Fetcher.refresh(context) { drawAll(context, busy = true) }
            } finally {
                drawAll(context)
                pending.finish()
            }
        }
    }

    companion object {
        private const val REFRESH = "com.hawa.airwidget.REFRESH"

        fun drawAll(context: Context, busy: Boolean = false) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, AirWidget::class.java)).forEach { draw(context, manager, it, busy) }
        }

        private fun draw(context: Context, manager: AppWidgetManager, id: Int, busy: Boolean) {
            val o = manager.getAppWidgetOptions(id)
            fun dp(name: String, fallback: Int) = o.getInt(name, 0).let { if (it > 0) it else fallback }.toFloat()
            // Portrait is min width by max height; landscape is the reverse.
            val portrait = SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 160))
            val landscape = SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160))
            val renderer = Renderer(context)
            val snapshot = Store(context).snapshot()
            fun views(s: SizeF) = build(context, renderer, snapshot, s, busy)
            manager.updateAppWidget(
                id,
                if (Build.VERSION.SDK_INT >= 31) {
                    @Suppress("DEPRECATION")
                    val sizes = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                        ?.filter { it.width > 0 && it.height > 0 }?.distinct()?.take(4)
                    RemoteViews((if (sizes.isNullOrEmpty()) listOf(portrait) else sizes).associateWith { views(it) })
                } else RemoteViews(views(landscape), views(portrait)),
            )
        }

        private fun build(context: Context, renderer: Renderer, snapshot: Snapshot, size: SizeF, busy: Boolean): RemoteViews {
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), flags)
            val refresh = PendingIntent.getBroadcast(context, 1, Intent(context, AirWidget::class.java).setAction(REFRESH), flags)
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setImageViewBitmap(R.id.picture, renderer.bitmap(snapshot, size.width, size.height, busy = busy))
                setContentDescription(R.id.picture, renderer.describe(snapshot))
                setOnClickPendingIntent(R.id.picture, open)
                setOnClickPendingIntent(R.id.refresh, refresh)
                setInt(R.id.refresh, "setImageAlpha", if (busy) 80 else 220)
                setViewVisibility(R.id.refresh, if (Renderer.isStrip(size.height)) android.view.View.GONE else android.view.View.VISIBLE)
            }
        }
    }
}

class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val ok = Fetcher.refresh(this)
            AirWidget.drawAll(this)
            jobFinished(params, !ok)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        const val ID = 1

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(ID) != null) return
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(context, RefreshJob::class.java))
                    .setPeriodic(Store.HOUR).setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build(),
            )
        }
    }
}
