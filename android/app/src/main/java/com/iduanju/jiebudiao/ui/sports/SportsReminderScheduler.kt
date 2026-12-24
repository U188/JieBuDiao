package com.iduanju.jiebudiao.ui.sports

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.iduanju.jiebudiao.MainActivity
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.ui.Routes
import java.text.DateFormat
import java.util.Date

/** Schedules local match reminders from the last known sports snapshot. */
class SportsReminderScheduler(private val context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val reminderStore = SportsReminderStore(appContext)
    private val alarms get() = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun reschedule(matches: Iterable<SportsReminderMatch>, nowMs: Long = System.currentTimeMillis()) {
        val rows = matches.toList()
        val enabled = reminderStore.enabledKeys()
        rows.forEach { row ->
            if (row.key in enabled) reminderStore.putSnapshot(row)
        }
        rows.mapNotNull { it.key?.pluginId }.toSet().forEach { pluginId ->
            val present = rows.filter { it.key?.pluginId == pluginId }.mapNotNull { it.key }.toSet()
            reminderStore.snapshots()
                .filter { it.key?.pluginId == pluginId && it.key !in present }
                .forEach { it.key?.let(reminderStore::removeSnapshot) }
        }
        rescheduleStored(nowMs)
    }

    fun rescheduleStored(nowMs: Long = System.currentTimeMillis()) {
        cancelScheduled()
        val candidates = SportsReminderPlanner.plan(reminderStore.snapshots(), reminderStore.enabledKeys(), nowMs)
        val scheduledIds = candidates.mapTo(linkedSetOf()) { schedule(it, nowMs) }
        preferences.edit().putStringSet(KEY_ALARM_IDS, scheduledIds).apply()
    }

    fun isMatchReminderEnabled(pluginId: String, matchId: String): Boolean =
        reminderStore.isEnabled(SportsEntityKey(pluginId, matchId))

    /** Overload for screens that already have the stable plugin id and display name. */
    fun setMatchReminder(pluginId: String, match: SportsMatch, pluginName: String, enabled: Boolean) {
        val key = SportsEntityKey(pluginId = pluginId, entityId = match.id)
        val valid = enabled && match.kickoffMs > System.currentTimeMillis() &&
            match.status.trim().lowercase() == "scheduled"
        reminderStore.setEnabled(key, valid)
        if (valid) {
            reminderStore.putSnapshot(SportsReminderMatch(
                key = key,
                kickoffMs = match.kickoffMs,
                status = match.status,
                matchId = match.id,
                leagueId = match.leagueId,
                title = match.title,
                pluginName = pluginName,
            ))
        } else {
            reminderStore.removeSnapshot(key)
            cancelAlarm(alarmId(key.pluginId, key.entityId))
        }
        rescheduleStored()
    }

    private fun schedule(candidate: SportsReminderCandidate, nowMs: Long): String {
        val alarmId = alarmId(candidate)
        val reminderAt = maxOf(nowMs + 1_000L, candidate.kickoffMs - leadMinutes() * 60_000L)
        val route = Routes.sportsMatch(candidate.key.pluginId, candidate.matchId, candidate.leagueId)
        val intent = Intent(appContext, SportsReminderReceiver::class.java)
            .setAction("$ACTION_PREFIX:$alarmId")
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_TITLE, candidate.title ?: "赛事即将开始")
            .putExtra(EXTRA_PLUGIN, candidate.pluginName.orEmpty())
            .putExtra(EXTRA_KICKOFF, candidate.kickoffMs)
            .putExtra(EXTRA_ROUTE, route)
        val pending = PendingIntent.getBroadcast(
            appContext,
            alarmId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminderAt, pending)
        } else {
            alarms.set(AlarmManager.RTC_WAKEUP, reminderAt, pending)
        }
        return alarmId
    }

    private fun cancelScheduled() {
        preferences.getStringSet(KEY_ALARM_IDS, emptySet()).orEmpty().forEach { alarmId ->
            val intent = Intent(appContext, SportsReminderReceiver::class.java).setAction("$ACTION_PREFIX:$alarmId")
            PendingIntent.getBroadcast(
                appContext,
                alarmId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )?.let(alarms::cancel)
        }
    }

    private fun cancelAlarm(alarmId: String) {
        val intent = Intent(appContext, SportsReminderReceiver::class.java).setAction("$ACTION_PREFIX:$alarmId")
        PendingIntent.getBroadcast(
            appContext,
            alarmId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )?.let(alarms::cancel)
    }

    fun leadMinutes(): Int = preferences.getInt(KEY_LEAD_MINUTES, DEFAULT_LEAD_MINUTES).coerceIn(0, 180)

    fun setLeadMinutes(minutes: Int) {
        preferences.edit().putInt(KEY_LEAD_MINUTES, minutes.coerceIn(0, 180)).apply()
        rescheduleStored()
    }

    private fun alarmId(candidate: SportsReminderCandidate): String = alarmId(candidate.key.pluginId, candidate.matchId)

    private fun alarmId(pluginId: String, matchId: String): String = "$pluginId:$matchId"

    companion object {
        const val ACTION_PREFIX = "com.iduanju.jiebudiao.sports.REMINDER"
        const val ACTION_BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED"
        const val ACTION_PACKAGE_REPLACED = "android.intent.action.MY_PACKAGE_REPLACED"
        const val EXTRA_ALARM_ID = "sports_alarm_id"
        const val EXTRA_TITLE = "sports_title"
        const val EXTRA_PLUGIN = "sports_plugin"
        const val EXTRA_KICKOFF = "sports_kickoff"
        const val EXTRA_ROUTE = "sports_route"
        const val PREFERENCES_NAME = "idj_sports"
        /** Kept only as a namespace compatibility constant; old rows are never migrated to opt-in. */
        const val KEY_MATCHES = "reminder_matches"
        const val KEY_ALARM_IDS = "reminder_alarm_ids"
        const val KEY_LEAD_MINUTES = "reminder_lead_minutes"
        const val DEFAULT_LEAD_MINUTES = 15
    }
}

class SportsReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == SportsReminderScheduler.ACTION_BOOT_COMPLETED ||
            intent.action == SportsReminderScheduler.ACTION_PACKAGE_REPLACED
        ) {
            SportsReminderScheduler(context).rescheduleStored()
            return
        }
        if (!intent.action.orEmpty().startsWith(SportsReminderScheduler.ACTION_PREFIX)) return
        val appContext = context.applicationContext
        val notificationManager = NotificationManagerCompat.from(appContext)
        createChannel(appContext)
        val alarmId = intent.getStringExtra(SportsReminderScheduler.EXTRA_ALARM_ID).orEmpty()
        val route = intent.getStringExtra(SportsReminderScheduler.EXTRA_ROUTE)
        val open = route?.let {
            PendingIntent.getActivity(
                appContext,
                alarmId.hashCode(),
                Intent(appContext, MainActivity::class.java).putExtra("route", it),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val kickoff = intent.getLongExtra(SportsReminderScheduler.EXTRA_KICKOFF, 0L)
        val time = kickoff.takeIf { it > 0L }?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }
        val plugin = intent.getStringExtra(SportsReminderScheduler.EXTRA_PLUGIN).orEmpty()
        val text = listOfNotNull(
            time?.let { "开赛时间 $it" },
            plugin.takeIf(String::isNotBlank),
        ).joinToString(" · ").ifBlank { "赛事即将开始" }
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(intent.getStringExtra(SportsReminderScheduler.EXTRA_TITLE) ?: "赛事提醒")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
        if (open != null) builder.setContentIntent(open)
        runCatching { notificationManager.notify(alarmId.hashCode(), builder.build()) }
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            manager.createNotificationChannel(android.app.NotificationChannel(
                CHANNEL_ID,
                "赛事提醒",
                android.app.NotificationManager.IMPORTANCE_DEFAULT,
            ))
        }
    }

    private companion object {
        const val CHANNEL_ID = "sports_reminders"
    }
}
