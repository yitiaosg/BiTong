package cn.bitong

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Device settings. They are not part of a backup. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var remind: Boolean
        get() = sp.getBoolean("remind", false)
        set(v) = sp.edit().putBoolean("remind", v).apply()
    var remindHour: Int
        get() = sp.getInt("remindHour", 21)
        set(v) = sp.edit().putInt("remindHour", v).apply()
    var lock: Boolean
        get() = sp.getBoolean("lock", false)
        set(v) = sp.edit().putBoolean("lock", v).apply()
    var refresh: Int
        get() = sp.getInt("refresh", 15)
        set(v) = sp.edit().putInt("refresh", v).apply()
    var source: Source
        get() = runCatching { Source.valueOf(sp.getString("source", null) ?: "AUTO") }.getOrDefault(Source.AUTO)
        set(v) = sp.edit().putString("source", v.name).apply()
}

private fun openApp(context: Context) = PendingIntent.getActivity(context, 0,
    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

/** A daily check at the chosen hour for periods that end today or are overdue. */
object Reminder {
    private const val CHANNEL = "settle"

    private fun alarm(context: Context) = PendingIntent.getBroadcast(context, 1,
        Intent(context, ReminderReceiver::class.java).setAction("cn.bitong.REMIND"),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun schedule(context: Context) {
        val prefs = Prefs(context)
        val manager = context.getSystemService(AlarmManager::class.java)
        if (!prefs.remind) {
            manager.cancel(alarm(context))
            return
        }
        val now = ZonedDateTime.now()
        var at = now.truncatedTo(ChronoUnit.DAYS).withHour(prefs.remindHour)
        if (!at.isAfter(now)) at = at.plusDays(1)
        // Inexact is fine for a daily reminder and needs no exact-alarm permission.
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), alarm(context))
    }

    /** Plans whose pending period ends today or earlier, with the days overdue. */
    fun due(plans: List<Plan>, today: LocalDate): List<Pair<Plan, Long>> = plans.filter { !it.archived }.mapNotNull { p ->
        val n = p.entries.size
        val end = p.end(n)
        if (end > today || p.report().next == null) null else p to ChronoUnit.DAYS.between(end, today)
    }

    fun post(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val due = due(loadPlans(context), LocalDate.now())
        if (due.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "结算提醒", NotificationManager.IMPORTANCE_DEFAULT))
        val text = due.joinToString("；") { (p, late) ->
            "「${p.name}」第 ${p.entries.size + 1} 期" + if (late == 0L) "今天结束" else "已结束 $late 天"
        }
        val notification = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_coin_mono)
            .setContentTitle("记得记录本期盈亏")
            .setContentText(text)
            .setStyle(android.app.Notification.BigTextStyle().bigText("$text。无交易可填 0。"))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        manager.notify(1, notification)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "cn.bitong.REMIND") Reminder.post(context)
        Reminder.schedule(context)
        Widget.refresh(context)
    }
}

class PlanWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Widget.render(context, manager, ids)
    }
}

/** Home screen summary of the current plan. Hidden while the app lock is on. */
object Widget {
    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, PlanWidget::class.java))
        if (ids.isNotEmpty()) render(context, manager, ids)
    }

    fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget)
        views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
        val p = loadPlans(context).current()
        views.setViewVisibility(R.id.widget_progress, View.GONE)
        when {
            Prefs(context).lock -> {
                views.setTextViewText(R.id.widget_title, "币通")
                views.setTextViewText(R.id.widget_value, "已锁定")
                views.setTextViewText(R.id.widget_detail, "打开应用后查看")
            }
            p == null -> {
                views.setTextViewText(R.id.widget_title, "币通")
                views.setTextViewText(R.id.widget_value, "还没有计划")
                views.setTextViewText(R.id.widget_detail, "轻触新建交易计划")
            }
            else -> {
                val r = p.report()
                val n = p.entries.size
                val next = r.next
                views.setTextViewText(R.id.widget_title, "${p.name} · 第 ${n + 1} 期")
                views.setTextViewText(R.id.widget_value,
                    if (next == null) "推算已暂停" else "目标 ${next.pnl.fmt(true)} ${p.unit}")
                val overdue = p.end(n) < LocalDate.now() && next != null
                views.setTextViewText(R.id.widget_detail,
                    (if (overdue) "本期已结束，待记录 · " else "") +
                        "总资产 ${r.balance.total.fmt()} · 累计 ${r.balance.profit.fmt(true)}")
                p.goal?.let { goal ->
                    val progress = r.balance.profit.ratio(goal - p.initial)
                    views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                    views.setProgressBar(R.id.widget_progress, 1000, (progress * 1000).toInt().coerceIn(0, 1000), false)
                }
            }
        }
        manager.updateAppWidget(ids, views)
    }
}
