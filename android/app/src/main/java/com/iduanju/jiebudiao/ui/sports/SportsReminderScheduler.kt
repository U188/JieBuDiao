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
import com.iduanju.jiebudiao.ui.Routes
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.util.Date

private const val ALARM_WINDOW = 100
private const val KEY_WAITING_IDS = "waitingAlarmIds"

/** Schedules local match reminders from the last known sports snapshot. */
class SportsReminderScheduler(private val context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val alarms get() = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun reschedule(sources: Collection<SportsHomeSource>, nowMs: Long = System.currentTimeMillis(), date: LocalDate? = null) {
        val previous = decode(preferences.getString(KEY_MATCHES, "[]"))
        val rows = SportsReminderPlanner.update(previous, sources, nowMs, date)
        val changed = previous != rows
        if (changed) preferences.edit().putString(KEY_MATCHES, encode(rows)).apply()
        scheduleRows(rows, nowMs, changed)
    }

    internal fun scheduleMatch(row: SportsCenterRow) {
        val now = System.currentTimeMillis()
        val previous = decode(preferences.getString(KEY_MATCHES, "[]"))
        val source = row.source.copy(matches = SportsSection(data = listOf(row.match)))
        val incoming = SportsReminderPlanner.update(emptyList(), listOf(source), now)
        val rows = incoming + previous.filter { it.kickoffMs > now && (it.key?.pluginId != row.source.pluginId || it.matchId != row.match.id) }
        preferences.edit().putString(KEY_MATCHES, encode(rows)).apply()
        scheduleRows(rows, now, true)
    }

    fun rescheduleStored(nowMs: Long = System.currentTimeMillis()) {
        val rows = decode(preferences.getString(KEY_MATCHES, "[]"))
        scheduleRows(rows, nowMs, true)
    }

    internal fun scheduled(key: SportsEntityKey): Boolean {
        val id = "${key.pluginId}:${key.entityId}"
        return id in preferences.getStringSet(KEY_ALARM_IDS, emptySet()).orEmpty() ||
            id in preferences.getStringSet(KEY_WAITING_IDS, emptySet()).orEmpty()
    }

    internal fun refill() {
        if (preferences.getStringSet(KEY_WAITING_IDS, emptySet()).isNullOrEmpty()) return
        scheduleRows(decode(preferences.getString(KEY_MATCHES, "[]")), System.currentTimeMillis(), false)
    }

    private fun scheduleRows(rows: List<SportsReminderMatch>, nowMs: Long, force: Boolean) {
        val sent = preferences.getStringSet(KEY_SENT, emptySet()).orEmpty()
        val active = sent.filterTo(mutableSetOf()) { (it.substringBefore(':').toLongOrNull() ?: 0L) > nowMs }
        if (active.size != sent.size) preferences.edit().putStringSet(KEY_SENT, active).apply()
        val followed = SportsFollowStore(appContext).followedKeys()
        val matches = SportsFollowStore(appContext, "matches").followedKeys()
        val leagues = SportsFollowStore(appContext, "leagues").followedKeys()
        val candidates = SportsReminderPlanner.plan(rows.filter { row ->
            val key = row.key ?: return@filter false
            (row.hasTeam && followed.follows(key.copy(leagueId = row.leagueId))) ||
                (row.matchId.isNotBlank() && SportsEntityKey(key.pluginId, row.matchId) in matches) ||
                row.leagueId?.takeIf(String::isNotBlank)?.let { SportsEntityKey(key.pluginId, it) in leagues } == true
        }, nowMs).filterNot { "${it.kickoffMs}:${alarmId(it)}" in active }
        val window = candidates.take(ALARM_WINDOW)
        val waiting = candidates.drop(ALARM_WINDOW).mapTo(linkedSetOf(), ::alarmId)
        val registered = preferences.getStringSet(KEY_ALARM_IDS, emptySet()).orEmpty()
        val scheduledIds = window.mapTo(linkedSetOf(), ::alarmId)
        if (!force && registered == scheduledIds && waiting == preferences.getStringSet(KEY_WAITING_IDS, emptySet())) return
        cancelScheduled(if (force) registered else registered - scheduledIds)
        window.forEach { if (force || alarmId(it) !in registered) schedule(it, nowMs) }
        preferences.edit().putStringSet(KEY_ALARM_IDS, scheduledIds).putStringSet(KEY_WAITING_IDS, waiting).apply()
    }

    private fun schedule(candidate: SportsReminderCandidate, nowMs: Long): String {
        val alarmId = alarmId(candidate)
        val reminderAt = maxOf(nowMs + 1_000L, candidate.kickoffMs - leadMinutes() * 60_000L)
        val date = Instant.ofEpochMilli(candidate.kickoffMs).atZone(ZoneId.systemDefault()).toLocalDate()
        val route = Routes.sportsMatch(candidate.key.pluginId, candidate.matchId, candidate.leagueId, date.toString())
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

    private fun cancelScheduled(ids: Set<String>) {
        ids.forEach { alarmId ->
            val intent = Intent(appContext, SportsReminderReceiver::class.java).setAction("$ACTION_PREFIX:$alarmId")
            PendingIntent.getBroadcast(
                appContext,
                alarmId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )?.let(alarms::cancel)
        }
    }

    fun leadMinutes(): Int = preferences.getInt(KEY_LEAD_MINUTES, DEFAULT_LEAD_MINUTES).coerceIn(0, 180)

    fun setLeadMinutes(minutes: Int) {
        preferences.edit().putInt(KEY_LEAD_MINUTES, minutes.coerceIn(0, 180)).apply()
        rescheduleStored()
    }

    private fun alarmId(candidate: SportsReminderCandidate): String =
        "${candidate.key.pluginId}:${candidate.matchId}"

    private fun encode(rows: List<SportsReminderMatch>): String {
        val array = JSONArray()
        rows.forEach { row ->
            val key = row.key ?: return@forEach
            array.put(JSONObject()
                .put("pluginId", key.pluginId)
                .put("entityId", key.entityId)
                .put("kickoffMs", row.kickoffMs)
                .put("status", row.status).put("hasTeam", row.hasTeam)
                .put("matchId", row.matchId)
                .put("leagueId", row.leagueId ?: JSONObject.NULL)
                .put("title", row.title ?: JSONObject.NULL)
                .put("pluginName", row.pluginName ?: JSONObject.NULL))
        }
        return array.toString()
    }

    private fun decode(raw: String?): List<SportsReminderMatch> = runCatching {
        val array = JSONArray(raw ?: "[]")
        buildList {
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                val pluginId = row.optString("pluginId").trim()
                val entityId = row.optString("entityId").trim()
                if (pluginId.isBlank() || entityId.isBlank()) continue
                add(SportsReminderMatch(
                    key = SportsEntityKey(pluginId, entityId),
                    kickoffMs = row.optLong("kickoffMs"),
                    status = row.optString("status"),
                    hasTeam = row.optBoolean("hasTeam", true),
                    matchId = row.optString("matchId").ifBlank { entityId },
                    leagueId = row.optString("leagueId").takeUnless { it.isBlank() || it == "null" },
                    title = row.optString("title").takeUnless { it.isBlank() || it == "null" },
                    pluginName = row.optString("pluginName").takeUnless { it.isBlank() || it == "null" },
                ))
            }
        }
    }.getOrDefault(emptyList())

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
        const val KEY_MATCHES = "reminder_matches"
        const val KEY_ALARM_IDS = "reminder_alarm_ids"
        const val KEY_SENT = "reminder_sent"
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
        val alarmId = intent.getStringExtra(SportsReminderScheduler.EXTRA_ALARM_ID).orEmpty()
        val kickoff = intent.getLongExtra(SportsReminderScheduler.EXTRA_KICKOFF, 0L)
        val preferences = appContext.getSharedPreferences(SportsReminderScheduler.PREFERENCES_NAME, Context.MODE_PRIVATE)
        val sent = preferences.getStringSet(SportsReminderScheduler.KEY_SENT, emptySet()).orEmpty()
        val delivery = "$kickoff:$alarmId"
        if (delivery in sent || alarmId !in preferences.getStringSet(SportsReminderScheduler.KEY_ALARM_IDS, emptySet()).orEmpty()) return
        val notificationManager = NotificationManagerCompat.from(appContext)
        createChannel(appContext)
        val route = intent.getStringExtra(SportsReminderScheduler.EXTRA_ROUTE)
        val open = route?.let {
            PendingIntent.getActivity(
                appContext,
                alarmId.hashCode(),
                Intent(appContext, MainActivity::class.java).setAction(intent.action).putExtra("route", it),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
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
        runCatching { notificationManager.notify(alarmId, alarmId.hashCode(), builder.build()) }.onSuccess {
            preferences.edit().putStringSet(SportsReminderScheduler.KEY_SENT, sent + delivery).apply()
            SportsReminderScheduler(appContext).refill()
        }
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
