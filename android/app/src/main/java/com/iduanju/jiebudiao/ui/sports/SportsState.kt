package com.iduanju.jiebudiao.ui.sports

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsRefreshPolicy
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.plugin.PluginStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class SportsSection<T>(
    val loading: Boolean = false,
    val data: T? = null,
    val error: String? = null,
    val offline: Boolean = false,
    val stale: Boolean = false,
    val fetchedAtMs: Long? = null,
)
data class SportsHomeSource(
    val pluginId: String,
    val pluginName: String,
    val leagues: SportsSection<List<SportsLeague>>,
    val matches: SportsSection<List<SportsMatch>>,
    val refreshPolicy: SportsRefreshPolicy = SportsRefreshPolicy(),
    val standings: SportsSection<SportsStandings>? = null,
    val news: SportsSection<SportsNewsPage>? = null,
    val canPlay: Boolean = false,
    val canLoadMatch: Boolean = false,
    val activeLeagueId: String? = null,
    val canOpenTeam: Boolean = false,
    val scheduleDate: String? = null,
)
const val SPORTS_FILTER_ALL = "ALL"
const val SPORTS_FILTER_LIVE = "LIVE"
const val SPORTS_FILTER_UPCOMING = "UPCOMING"
const val SPORTS_FILTER_FINISHED = "FINISHED"

fun sportsTodayDate(zoneId: ZoneId = ZoneId.systemDefault()): String = LocalDate.now(zoneId).toString()

fun filterSportsMatches(
    matches: List<SportsMatch>,
    selectedDate: String,
    statusFilter: String = SPORTS_FILTER_ALL,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<SportsMatch> {
    val today = LocalDate.now(zoneId)
    val requestedDate = runCatching { LocalDate.parse(selectedDate) }.getOrNull() ?: return emptyList()
    return matches.filter { it.onDate(requestedDate, today, zoneId) && it.matchesFilter(statusFilter) }
}

internal fun SportsMatch.onDate(date: LocalDate, today: LocalDate, zone: ZoneId): Boolean {
    if (kickoffMs > 0) return Instant.ofEpochMilli(kickoffMs).atZone(zone).toLocalDate() == date
    return date == today && (isLive || !hasReplay && lines.none { it.kind == "replay" })
}

internal fun SportsMatch.matchesFilter(filter: String) = when (filter) {
    SPORTS_FILTER_ALL -> true
    SPORTS_FILTER_LIVE -> isLive
    SPORTS_FILTER_UPCOMING -> phase == SportsPhase.UPCOMING
    SPORTS_FILTER_FINISHED -> phase == SportsPhase.FINISHED
    else -> false
}

data class SportsHomeState(
    val leagueKey: String? = null,
    val loading: Boolean = false,
    val sources: List<SportsHomeSource> = emptyList(),
    val error: String? = null,
    val selectedDate: String = sportsTodayDate(),
    val statusFilter: String = SPORTS_FILTER_ALL,
)
data class SportsLeagueState(
    val pluginId: String,
    val league: SportsLeague?,
    val matches: SportsSection<List<SportsMatch>> = SportsSection(),
    val standings: SportsSection<SportsStandings> = SportsSection(),
    val teams: SportsSection<List<SportsTeam>> = SportsSection(),
    val news: SportsSection<SportsNewsPage> = SportsSection(),
    val newsRequestPage: Int = 1,
    val activeTab: String = "matches",
    val offline: Boolean = false,
    val stale: Boolean = false,
    val selectedDate: String = sportsTodayDate(),
    val statusFilter: String = SPORTS_FILTER_ALL,
    val canPlay: Boolean = false,
    val canLoadMatch: Boolean = false,
    val canOpenTeam: Boolean = false,
)
data class SportsMatchState(
    val detail: SportsSection<SportsMatchDetail> = SportsSection(),
    val fallback: SportsMatch? = null,
    val canPlay: Boolean = false,
    val offline: Boolean = false,
    val stale: Boolean = false,
    val canOpenTeam: Boolean = false,
    val canOpenPlayer: Boolean = false,
    val scheduleDate: String? = null,
)

private inline fun <T> sportsResult(load: () -> T): Result<T> = try {
    Result.success(load())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

private fun Throwable.sportsError() = (this as? PluginException)?.friendly ?: message?.takeIf { it.isNotBlank() } ?: "赛事数据加载失败"

internal fun <Source, T> sportsTabResult(source: Source, load: () -> SportsSection<T>): Pair<Source, SportsSection<T>> =
    source to sportsResult(load).getOrElse { SportsSection(error = it.sportsError()) }

private fun <T> SportsSection<T>.loading() = copy(loading = true, error = null)

internal fun <T> SportsSection<T>.withFallback(previous: SportsSection<T>): SportsSection<T> =
    if (error != null && data == null && previous.data != null) {
        previous.copy(loading = false, error = error, offline = true)
    } else this

internal fun SportsSection<SportsNewsPage>.mergeNews(
    previous: SportsSection<SportsNewsPage>, leagueId: String, page: Int,
): SportsSection<SportsNewsPage> {
    if (error != null && previous.data != null) return previous.copy(loading = false, error = error, offline = true)
    val batch = data ?: return this
    check(batch.page == page) { "资讯页码不一致" }
    if (page == 1) return this
    val prior = previous.data
    check(prior != null && prior.hasMore && prior.page + 1 == page) { "资讯页码不连续" }
    val existing = prior.items.forLeague(leagueId)
    val items = (existing + batch.items.forLeague(leagueId)).distinctBy { it.id }
    return copy(data = batch.copy(items = items, hasMore = batch.hasMore && items.size > existing.size))
}

internal fun SportsLeagueState.forDate(date: String) = copy(
    selectedDate = date, matches = SportsSection(), offline = false, stale = false, canPlay = false,
)

internal fun SportsLeagueState.mergeSchedule(
    date: String,
    league: SportsLeague?,
    matches: SportsSection<List<SportsMatch>>,
    canPlay: Boolean,
): SportsLeagueState {
    if (selectedDate != date) return this
    val section = matches.withFallback(this.matches)
    return copy(
        league = league ?: this.league,
        matches = section,
        offline = section.offline,
        stale = section.stale,
        canPlay = canPlay,
    )
}

internal fun SportsMatchState.startMatch(sameMatch: Boolean): SportsMatchState =
    if (sameMatch) copy(detail = detail.loading(), canPlay = false)
    else SportsMatchState(detail = SportsSection(loading = true))

internal fun SportsMatchState.mergeMatch(result: SportsMatchState): SportsMatchState {
    if (result.detail.error == null || result.detail.data != null || result.fallback != null) return result
    if (detail.data == null && fallback == null) return result
    return copy(
        detail = detail.copy(loading = false, error = result.detail.error, offline = true),
        offline = true,
        canPlay = false,
    )
}

private val sportsWrites = mutableMapOf<Pair<SportsCache, String>, Any>()

internal fun <T : Any> SportsCache.loadSection(
    key: SportsCacheKey,
    forceRefresh: Boolean = false,
    isCurrent: () -> Boolean = { true },
    fetch: () -> T,
): SportsSection<T> {
    val cached = read<T>(key)
    if (!forceRefresh && cached != null && !cached.stale) {
        return SportsSection(data = cached.data, fetchedAtMs = cached.storedAtMs)
    }
    val target = this to key.canonical
    val request = Any()
    synchronized(sportsWrites) {
        if (!isCurrent()) throw CancellationException("赛事请求已过期")
        sportsWrites[target] = request
    }
    try {
        val value = sportsResult(fetch).getOrElse { failure ->
            val fallback = read<T>(key)
            return SportsSection(
                data = fallback?.data,
                error = failure.sportsError(),
                offline = fallback != null,
                stale = fallback?.stale == true,
                fetchedAtMs = fallback?.storedAtMs,
            )
        }
        synchronized(sportsWrites) {
            if (sportsWrites[target] === request && isCurrent()) put(key, value)
        }
        return SportsSection(data = value, fetchedAtMs = System.currentTimeMillis())
    } finally {
        synchronized(sportsWrites) {
            if (sportsWrites[target] === request) sportsWrites.remove(target)
        }
    }
}

internal fun SportsCache.leaguesForSource(
    key: SportsCacheKey,
    ready: Boolean,
    readList: Boolean,
    forceRefresh: Boolean,
    isCurrent: () -> Boolean = { true },
    fetch: () -> List<SportsLeague>,
): SportsSection<List<SportsLeague>>? {
    if (ready && !readList) return null
    return loadSection(key, forceRefresh || !ready, isCurrent, fetch)
}

internal class SportsPlayback {
    class Session(provider: Any) {
        val instance = WeakReference(provider)
    }

    private val bound = mutableMapOf<String, Session>()
    private val sessions = MutableStateFlow<Map<String, Session>>(emptyMap())
    val active = sessions.asStateFlow()

    @Synchronized
    fun bind(pluginId: String, provider: Any): Session {
        bound[pluginId]?.takeIf { it.instance.get() === provider }?.let { return it }
        revoke(pluginId)
        val session = Session(provider)
        bound[pluginId] = session
        return session
    }

    @Synchronized
    fun revoke(pluginId: String, session: Session? = null) {
        if (session == null) bound.remove(pluginId)
        else if (bound[pluginId] !== session) return
        sessions.value = sessions.value - pluginId
    }

    @Synchronized
    fun grant(pluginId: String, session: Session) {
        if (bound[pluginId] === session) sessions.value = sessions.value + (pluginId to session)
    }

    fun allows(pluginId: String, session: Session?): Boolean = session != null &&
        active.value[pluginId] === session && session.instance.get() != null
}

private val playbackByStore = WeakHashMap<PluginStore, SportsPlayback>()

private class SportsSource(
    private val store: PluginStore,
    val installed: PluginStore.Installed,
    val provider: PluginSports,
    val leagues: SportsSection<List<SportsLeague>>?,
    private val playback: SportsPlayback,
    val session: SportsPlayback.Session,
    val isCurrent: () -> Boolean,
) {
    val ready: Boolean get() = leagues?.error == null && provider.inst.broken == null &&
        provider.supports("matches") && store.plugins.any { it === installed && it.enabled }
    val canPlay: Boolean get() = ready && provider.supports("play") && playback.allows(installed.id, session)

    fun checkPlayback(negotiated: Boolean = false) {
        if (!ready || !provider.supports("play")) playback.revoke(installed.id, session)
        else if (negotiated) playback.grant(installed.id, session)
    }

    fun requireReady(): PluginSports {
        if (!ready) throw PluginException("E_UNSUPPORTED", leagues?.error ?: "赛事插件能力协商失败")
        return provider
    }

    fun key(kind: SportsCacheKind, vararg args: Pair<String, String?>): SportsCacheKey =
        SportsCacheKey.scoped(kind, installed.id, installed.version, installed.entryHash, *args)

    fun newsKey(leagueId: String, page: Int) = key(SportsCacheKind.NEWS,
        "leagueId" to leagueId, "page" to page.toString())
}

private class SportsRepository(private val store: PluginStore, private val cache: SportsCache) {
    val playback = synchronized(playbackByStore) { playbackByStore.getOrPut(store) { SportsPlayback() } }

    fun installedSources() = store.plugins.filter { it.enabled && it.type == "sports" }

    fun source(
        pluginId: String,
        readList: Boolean = false,
        forceRefresh: Boolean = false,
        isCurrent: () -> Boolean,
    ): SportsSource {
        val (installed, provider, session) = synchronized(playback) {
            if (!isCurrent()) throw CancellationException("赛事请求已过期")
            sportsResult {
                val installed = store.plugins.firstOrNull { it.id == pluginId && it.enabled && it.type == "sports" }
                    ?: throw PluginException("E_UNSUPPORTED", "赛事插件未安装或已停用")
                val provider = store.sports(pluginId)
                Triple(installed, provider, playback.bind(pluginId, provider))
            }.getOrElse { failure ->
                playback.revoke(pluginId)
                throw failure
            }
        }
        return synchronized(provider) {
            val leagues = cache.leaguesForSource(
                SportsCacheKey.scoped(SportsCacheKind.LEAGUES, installed.id, installed.version, installed.entryHash),
                provider.supports("matches"), readList, forceRefresh, isCurrent, provider::leagues,
            )
            SportsSource(store, installed, provider, leagues, playback, session, isCurrent).also {
                it.checkPlayback(negotiated = true)
            }
        }
    }
}

class SportsViewModel(
    store: PluginStore,
    private val context: Context,
    private val homeSources: Set<String> = emptySet(),
    private val scheduleLeagues: Map<String, String>? = null,
    initialDate: String? = null,
) : ViewModel() {
    private val sportsCache = SportsCache.shared(context)
    private val repository = SportsRepository(store, sportsCache)
    private var homeToday = sportsTodayDate()
    private val startDate = initialDate?.let { runCatching { LocalDate.parse(it).toString() }.getOrNull() } ?: homeToday
    private val _home = MutableStateFlow(SportsHomeState(selectedDate = startDate))
    val home: StateFlow<SportsHomeState> = _home.asStateFlow()
    private val _league = MutableStateFlow<SportsLeagueState?>(null)
    val league: StateFlow<SportsLeagueState?> = _league.asStateFlow()
    private val _match = MutableStateFlow(SportsMatchState())
    val match: StateFlow<SportsMatchState> = _match.asStateFlow()
    private val homeGeneration = AtomicInteger()
    private val leagueGeneration = AtomicInteger()
    private val tabRequests = ConcurrentHashMap<String, Any>()
    private var homeSessions = emptyMap<String, SportsPlayback.Session?>()
    private var leagueSession: SportsPlayback.Session? = null
    private var matchSession: SportsPlayback.Session? = null
    private var leagueKey: Pair<String, String>? = null
    private val matchGeneration = AtomicInteger()
    private var matchKey: Triple<String, String, String?>? = null
    private var homeVisible = false
    private var homeJob: Job? = null
    private var refreshJob: Job? = null
    private var detailRefreshJob: Job? = null
    private var detailPolicy: Pair<String, SportsRefreshPolicy>? = null
    private var lastDetailUpdateMs = 0L
    private var detailVisible = false
    private var detailPluginId: String? = null
    private var detailLeagueId: String? = null
    private var detailMatchId: String? = null
    private val homeRefresh = SportsHomeRefresh()
    private val reminderScheduler = SportsReminderScheduler(context)

    init {
        viewModelScope.launch {
            val playback = repository.playback
            playback.active.collect {
                _home.value = _home.value.copy(sources = _home.value.sources.map { row ->
                    if (row.canPlay && !playback.allows(row.pluginId, homeSessions[row.pluginId])) row.copy(canPlay = false)
                    else row
                })
                val league = _league.value
                if (league?.canPlay == true && !playback.allows(league.pluginId, leagueSession)) {
                    _league.value = league.copy(canPlay = false)
                }
                val pluginId = matchKey?.first
                if (pluginId != null && _match.value.canPlay && !playback.allows(pluginId, matchSession)) {
                    _match.value = _match.value.copy(canPlay = false)
                }
            }
        }
        viewModelScope.launch {
            var previous = repository.installedSources()
            snapshotFlow { repository.installedSources() }.collect { installed ->
                val revoked = previous.filterNot { old -> installed.any { it === old } }.map { it.id }
                previous = installed
                if (revoked.isEmpty()) return@collect
                _home.value = _home.value.copy(sources = _home.value.sources.map { source ->
                    if (source.pluginId in revoked) source.copy(canPlay = false, canOpenTeam = false) else source
                })
                if (_league.value?.pluginId in revoked) _league.value = _league.value?.copy(canPlay = false, canOpenTeam = false)
                if (matchKey?.first in revoked) _match.value = _match.value.copy(canPlay = false)
            }
        }
    }

    private fun <T : Any> SportsSource.loadSection(
        key: SportsCacheKey,
        forceRefresh: Boolean,
        fetch: () -> T,
    ): SportsSection<T> = try {
        sportsCache.loadSection(key, forceRefresh, isCurrent, fetch)
    } finally {
        checkPlayback()
    }

    private fun SportsSource.loadMatches(leagueId: String?, date: String?, forceRefresh: Boolean): SportsSection<List<SportsMatch>> {
        val zone = date?.let { ZoneId.systemDefault().id }
        return loadSection(
            key(SportsCacheKind.MATCHES, "leagueId" to leagueId, "date" to date, "tz" to zone),
            forceRefresh || !ready,
        ) { requireReady().matches(leagueId, date, zone) }
    }

    private fun SportsSource.loadNews(leagueId: String, page: Int, forceRefresh: Boolean) =
        loadSection(newsKey(leagueId, page), forceRefresh) {
            requireReady().news(leagueId, page).also { check(it.page == page) { "资讯页码不一致" } }
        }

    fun setHomeDate(date: String) {
        if (runCatching { LocalDate.parse(date) }.isFailure || _home.value.selectedDate == date) return
        _home.value = _home.value.copy(
            selectedDate = date,
            error = null,
            sources = _home.value.sources.map { it.copy(matches = SportsSection(), canPlay = false) },
        )
        if (_home.value.sources.isEmpty() || _home.value.loading) loadHome() else refreshHomeMatches()
    }

    fun setHomeFilter(filter: String) {
        if (filter in setOf(SPORTS_FILTER_ALL, SPORTS_FILTER_LIVE, SPORTS_FILTER_UPCOMING, SPORTS_FILTER_FINISHED)) {
            _home.value = _home.value.copy(statusFilter = filter)
        }
    }

    fun setLeagueDate(date: String) {
        val current = _league.value ?: return
        val leagueId = leagueKey?.second ?: return
        if (runCatching { LocalDate.parse(date) }.isFailure || current.selectedDate == date) return
        _league.value = current.forDate(date)
        loadSchedule(current.pluginId, leagueId, forceRefresh = true, matchesOnly = true)
    }

    fun setLeagueFilter(filter: String) {
        if (filter in setOf(SPORTS_FILTER_ALL, SPORTS_FILTER_LIVE, SPORTS_FILTER_UPCOMING, SPORTS_FILTER_FINISHED)) {
            _league.value = _league.value?.copy(statusFilter = filter)
        }
    }

    fun openHome(today: String? = null) {
        val current = _home.value
        val followingToday = current.selectedDate == homeToday
        if (today != null) homeToday = today
        if (today != null && followingToday && current.selectedDate != today) {
            setHomeDate(today)
        } else if (homeJob?.isActive != true && current.needsLoad(System.currentTimeMillis())) {
            loadHome(forceRefresh = false, background = current.sources.isNotEmpty())
        }
    }

    fun selectHomeLeague(key: String) {
        val current = _home.value
        val option = leagueOptions(current.sources).firstOrNull { it.key == key } ?: return
        if (current.leagueKey == key) return
        _home.value = current.copy(leagueKey = key, sources = current.sources.map { it.selectLeague(option.ids[it.pluginId]) })
        loadHome()
    }

    fun reloadHome() {
        loadHome(forceRefresh = true)
    }

    fun refreshHomeMatches() {
        loadHome(forceRefresh = true, matchesOnly = true)
    }

    private fun loadHome(forceRefresh: Boolean = false, matchesOnly: Boolean = false, due: Set<String>? = null, background: Boolean = false) {
        refreshJob?.cancel()
        homeJob?.cancel()
        val generation = homeGeneration.incrementAndGet()
        val before = _home.value
        val nowMs = System.currentTimeMillis()
        val reuse = if (background && !forceRefresh) before.sources.filter {
            it.activeLeagueId != null && !it.leagues.expired(nowMs, SportsCache.LEAGUES_TTL_MS) && !it.needsSchedule(nowMs)
        }.associate { it.pluginId to it.activeLeagueId } else emptyMap()
        _home.value = before.copy(
            loading = !matchesOnly && !background,
            error = null,
            sources = before.sources.map {
                if (it.pluginId in reuse || due != null && it.pluginId !in due) it
                else it.copy(matches = it.matches.loading(), canPlay = background && it.canPlay)
            },
        )
        homeJob = viewModelScope.launch {
            val current = { homeGeneration.get() == generation }
            val catalog = withContext(Dispatchers.IO) {
                val sources = if (matchesOnly) before.sources.filter { due == null || it.pluginId in due }
                else repository.installedSources().filter { it.id in homeSources }.map { installed ->
                    before.sources.firstOrNull { it.pluginId == installed.id }?.copy(pluginName = installed.name)
                        ?: SportsHomeSource(installed.id, installed.name, SportsSection(), SportsSection())
                }
                sources.map { previous ->
                    sportsResult {
                        val source = repository.source(previous.pluginId, readList = !matchesOnly || previous.leagues.error != null,
                            forceRefresh = forceRefresh && !matchesOnly, isCurrent = current)
                        previous.copy(leagues = source.leagues?.withFallback(previous.leagues) ?: previous.leagues) to source
                    }.getOrElse { failure ->
                        val error = failure.sportsError()
                        previous.copy(
                            leagues = SportsSection<List<SportsLeague>>(error = error).withFallback(previous.leagues),
                            matches = SportsSection<List<SportsMatch>>(error = error).withFallback(previous.matches),
                            canPlay = false,
                        ) to null
                    }
                }
            }
            if (!current()) return@launch
            val options = leagueOptions(catalog.map { it.first })
            val selected = options.firstOrNull { it.key == before.leagueKey } ?: options.firstOrNull()
            val ids = scheduleLeagues ?: selected?.ids.orEmpty()
            val scoped = catalog.map { (row, source) ->
                val id = if (matchesOnly) row.activeLeagueId else ids[row.pluginId]
                row.selectLeague(id) to source
            }
            if (!matchesOnly && !background) _home.value = _home.value.copy(leagueKey = selected?.key, sources = scoped.map { (row, _) ->
                if (row.activeLeagueId == null) row else row.copy(matches = row.matches.loading(), canPlay = background && row.canPlay)
            })
            val results = withContext(Dispatchers.IO) {
                scoped.map { (row, source) ->
                    if (!current()) throw CancellationException("联赛已切换")
                    if (source == null || row.activeLeagueId == null) return@map row to source
                    sportsResult {
                        loadHomeSource(row, source, before.selectedDate, forceRefresh, matchesOnly, reuse[row.pluginId] == row.activeLeagueId)
                    }.getOrElse { failure ->
                        row.copy(matches = SportsSection<List<SportsMatch>>(error = failure.sportsError()).withFallback(row.matches)) to null
                    }
                }
            }
            if (homeGeneration.get() != generation || _home.value.selectedDate != before.selectedDate) return@launch
            val sessions = results.associate { (row, source) -> row.pluginId to source?.session }
            homeSessions = if (due == null) sessions else homeSessions + sessions
            val updated = results.associate { (row, source) -> row.pluginId to row.copy(
                canPlay = row.activeLeagueId != null && source?.canPlay == true,
                canOpenTeam = row.activeLeagueId != null && source?.ready == true && source.provider.supports("team"),
            ) }
            val refreshed = if (due == null) updated.values.toList() else _home.value.sources.map { updated[it.pluginId] ?: it }
            val schedules = updated.values.filter { it.activeLeagueId != null && reuse[it.pluginId] != it.activeLeagueId }
            homeRefresh.record(schedules, SystemClock.elapsedRealtime(), replace = due == null && reuse.isEmpty())
            _home.value = _home.value.copy(loading = false, sources = refreshed,
                leagueKey = if (matchesOnly) before.leagueKey else selected?.key)
            if (schedules.isNotEmpty()) {
                reminderScheduler.reschedule(schedules, date = LocalDate.parse(before.selectedDate))
            }
            if (scheduleLeagues == null) {
                for ((row, source) in results) {
                    if (!current()) return@launch
                    if (source == null || row.news?.loading != true) continue
                    val leagueId = row.activeLeagueId ?: continue
                    val news = withContext(Dispatchers.IO) {
                        source.loadNews(leagueId, 1, forceRefresh && !matchesOnly).withFallback(row.news)
                    }
                    if (!current()) return@launch
                    _home.value = _home.value.copy(sources = _home.value.sources.map {
                        if (it.pluginId == row.pluginId && it.activeLeagueId == leagueId) it.copy(news = news) else it
                    })
                }
            }
            if (current()) updateRefreshLoop()
        }
    }

    private fun loadHomeSource(
        previous: SportsHomeSource,
        source: SportsSource,
        date: String,
        forceRefresh: Boolean,
        matchesOnly: Boolean,
        reuseSchedule: Boolean,
    ): Pair<SportsHomeSource, SportsSource?> {
        val leagues = previous.leagues
        val league = leagues.data?.firstOrNull { it.id == previous.activeLeagueId }
            ?: throw PluginException("E_NOT_FOUND", "联赛不可用")
        val matches = if (reuseSchedule) previous.matches else source.loadMatches(league.id, date.takeUnless { it == sportsTodayDate() }, forceRefresh)
        val section = if (matchesOnly && matches.error == null && matches.data != null) {
            matches.copy(data = mergeSportsMatches(previous.matches.data.orEmpty(), matches.data))
        } else matches.withFallback(previous.matches)
        val updated = previous.copy(leagues = leagues, matches = section, canPlay = false, scheduleDate = date)
        if (!source.ready) return updated to source
        val provider = source.provider
        val standings = when {
            matchesOnly || scheduleLeagues != null -> previous.standings
            "standings" in league.tabs && provider.supports("standings") -> source.loadSection(
                source.key(SportsCacheKind.STANDINGS, "leagueId" to league.id), forceRefresh,
            ) { provider.standings(league.id) }.withFallback(previous.standings ?: SportsSection())
            else -> null
        }
        val news = when {
            matchesOnly || scheduleLeagues != null -> previous.news
            "news" in league.tabs && provider.supports("news") -> (previous.news ?: SportsSection()).loading()
            else -> null
        }
        return updated.copy(
            refreshPolicy = provider.refreshPolicy,
            canLoadMatch = provider.supports("match"),
            standings = standings,
            news = news,
        ) to source
    }

    fun setHomeVisible(visible: Boolean) {
        homeVisible = visible
        if (!visible || homeJob?.isActive != true) updateRefreshLoop()
    }

    fun setDetailVisible(
        visible: Boolean,
        pluginId: String? = null,
        leagueId: String? = null,
        matchId: String? = null,
    ) {
        detailVisible = visible
        detailPluginId = if (visible) pluginId else null
        detailLeagueId = if (visible) leagueId else null
        detailMatchId = if (visible) matchId else null
        updateDetailRefreshLoop()
    }

    private fun mergeSportsMatches(previous: List<SportsMatch>, latest: List<SportsMatch>): List<SportsMatch> {
        val latestIds = latest.mapTo(hashSetOf()) { it.id }
        val carried = previous
            .filter { it.id !in latestIds && !it.isCarried }
            .map { old ->
                old.copy(note = listOfNotNull(old.note, "[host-carried] 本轮未返回").joinToString(" · "))
            }
        return (latest + carried)
            .distinctBy { it.id }
            .sortedWith(sportsMatchOrder)
    }

    fun openLeague(pluginId: String, leagueId: String, initialTab: String) {
        val key = pluginId to leagueId
        if (leagueKey == key && _league.value != null) return
        if (initialTab !in setOf("standings", "news")) {
            loadLeague(pluginId, leagueId)
            return
        }
        leagueGeneration.incrementAndGet()
        tabRequests.clear()
        leagueKey = key
        _league.value = SportsLeagueState(pluginId, null, selectedDate = startDate)
        loadLeagueTab(initialTab)
    }

    fun loadLeague(pluginId: String, leagueId: String, retry: Boolean = false) {
        loadSchedule(pluginId, leagueId, forceRefresh = retry, matchesOnly = false)
    }

    private fun loadSchedule(pluginId: String, leagueId: String, forceRefresh: Boolean, matchesOnly: Boolean) {
        val generation = leagueGeneration.incrementAndGet()
        val key = pluginId to leagueId
        val previous = _league.value?.takeIf { leagueKey == key }
        if (leagueKey != key) tabRequests.clear()
        leagueKey = key
        val current = previous ?: SportsLeagueState(pluginId, null, selectedDate = startDate)
        val date = current.selectedDate
        _league.value = current.copy(matches = current.matches.loading(), canPlay = false)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                sportsResult {
                    val readList = !matchesOnly || current.league == null
                    val source = repository.source(pluginId, readList, forceRefresh && readList) {
                        leagueGeneration.get() == generation
                    }
                    val league = if (source.leagues == null) current.league
                    else source.leagues.data?.firstOrNull { it.id == leagueId }
                    if (league == null && source.ready) throw PluginException("E_NOT_FOUND", "联赛不存在")
                    Triple(source, league, source.loadMatches(leagueId, date.takeUnless { it == sportsTodayDate() }, forceRefresh))
                }
            }
            if (leagueGeneration.get() != generation) return@launch
            val latest = _league.value ?: return@launch
            leagueSession = result.getOrNull()?.first?.session
            _league.value = result.fold(
                onSuccess = { (source, league, matches) ->
                    val snapshot = SportsHomeSource(pluginId, source.installed.name, SportsSection(data = listOfNotNull(league)),
                        matches, activeLeagueId = leagueId)
                    reminderScheduler.reschedule(listOf(snapshot), date = LocalDate.parse(date))
                    latest.mergeSchedule(date, league, matches, source.canPlay).copy(
                        canLoadMatch = source.provider.supports("match"), canOpenTeam = source.ready && source.provider.supports("team"),
                    )
                },
                onFailure = { failure ->
                    latest.mergeSchedule(date, null, SportsSection(error = failure.sportsError()), canPlay = false)
                },
            )
            result.getOrNull()?.first?.let(::applyDetailPolicy)
        }
    }

    fun loadLeagueTab(tab: String, page: Int = 1) {
        val current = _league.value ?: return
        val selected = current.copy(activeTab = tab)
        if (tab != current.activeTab) {
            val now = System.currentTimeMillis()
            val loaded = when (tab) {
                "standings" -> !current.standings.expired(now, SportsCache.STANDINGS_TTL_MS)
                "teams" -> !current.teams.expired(now, SportsCache.TEAMS_TTL_MS)
                "news" -> current.newsRequestPage > 1 || !current.news.expired(now, SportsCache.NEWS_TTL_MS)
                else -> current.matches.loading || current.matches.data != null
            }
            if (loaded) {
                _league.value = selected
                return
            }
        }
        when (tab) {
            "standings" -> loadTab(selected, current.standings, { copy(standings = it) }) { source, leagueId, retry ->
                source.loadSection(source.key(SportsCacheKind.STANDINGS, "leagueId" to leagueId), retry) {
                    source.provider.standings(leagueId)
                }
            }
            "teams" -> loadTab(selected, current.teams, { copy(teams = it) }) { source, leagueId, retry ->
                val teams = source.loadSection(source.key(SportsCacheKind.TEAMS, "leagueId" to leagueId), retry) {
                    source.provider.teams(leagueId)
                }
                if (teams.data.orEmpty().none { it.group == null }) teams else {
                    val standings = sportsCache.currentStandings(source.installed.id, source.installed.version, source.installed.entryHash, leagueId)
                        ?: if ("standings" in current.league?.tabs.orEmpty() && source.provider.supports("standings")) {
                            source.loadSection(source.key(SportsCacheKind.STANDINGS, "leagueId" to leagueId), false) {
                                source.provider.standings(leagueId)
                            }.takeUnless { it.stale }?.data
                        } else null
                    teams.copy(data = teams.data?.map { it.withStanding(standings) })
                }
            }
            "news" -> loadTab(selected.copy(newsRequestPage = page), current.news, { copy(news = it) }) { source, leagueId, retry ->
                source.loadNews(leagueId, page, retry).mergeNews(current.news, leagueId, page)
            }
            else -> {
                _league.value = current.copy(activeTab = "matches")
                if (!current.matches.loading && current.matches.data == null) {
                    leagueKey?.let { loadLeague(it.first, it.second) }
                }
            }
        }
    }

    private fun <T> loadTab(
        selected: SportsLeagueState,
        previous: SportsSection<T>,
        update: SportsLeagueState.(SportsSection<T>) -> SportsLeagueState,
        fetch: (SportsSource, String, Boolean) -> SportsSection<T>,
    ) {
        val tab = selected.activeTab
        val refresh = previous.error != null || (tab == _league.value?.activeTab && previous.data != null)
        val leagueId = leagueKey?.second ?: return
        val request = Any()
        tabRequests[tab] = request
        _league.value = selected.update(previous.loading())
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                sportsResult {
                    val source = repository.source(selected.pluginId, readList = true) { tabRequests[tab] === request }
                    val provider = source.requireReady()
                    sportsTabResult(source) {
                        if (!provider.supports(tab)) throw PluginException("E_UNSUPPORTED", "插件未声明赛事能力：$tab")
                        if (source.leagues?.data?.none { it.id == leagueId && tab in it.tabs } == true) {
                            throw PluginException("E_NOT_FOUND", "该联赛未提供此栏目")
                        }
                        fetch(source, leagueId, refresh)
                    }
                }
            }
            if (tabRequests[tab] !== request) return@launch
            tabRequests.remove(tab)
            val latest = _league.value ?: return@launch
            val source = result.getOrNull()?.first
            leagueSession = source?.session
            val section = result.getOrNull()?.second ?: SportsSection<T>(error = result.exceptionOrNull()?.sportsError())
            _league.value = latest.update(section.withFallback(previous)).copy(
                league = source?.leagues?.data?.firstOrNull { it.id == leagueId } ?: latest.league,
                canPlay = source?.canPlay == true,
                canOpenTeam = source?.ready == true && source.provider.supports("team"),
            )
        }
    }

    fun openMatch(pluginId: String, matchId: String, leagueId: String?) {
        val state = _match.value
        if (matchKey != Triple(pluginId, matchId, leagueId) || (!state.detail.loading &&
            (state.detail.error != null || state.detail.data?.match?.phase == SportsPhase.FINISHED &&
                state.detail.expired(System.currentTimeMillis(), SportsCache.FINISHED_MATCH_TTL_MS)))) {
            loadMatch(pluginId, matchId, leagueId)
        }
    }

    fun loadMatch(pluginId: String, matchId: String, leagueId: String?) {
        val generation = matchGeneration.incrementAndGet()
        val key = Triple(pluginId, matchId, leagueId)
        val sameMatch = matchKey == key
        matchKey = key
        _match.value = _match.value.startMatch(sameMatch)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                sportsResult {
                    val source = repository.source(pluginId) { matchGeneration.get() == generation }
                    val provider = source.requireReady()
                    val loaded = if (provider.supports("match")) {
                        val detail = source.loadSection(
                            source.key(SportsCacheKind.MATCH_DETAIL, "matchId" to matchId, "leagueId" to leagueId),
                            forceRefresh = sameMatch || provider.inst.bundle.manifest.settings.isNotEmpty(),
                        ) { provider.matchDetail(matchId, leagueId) }
                        SportsMatchState(
                            detail = detail,
                            offline = detail.offline,
                            stale = detail.stale,
                        )
                    } else {
                        val matches = source.loadMatches(leagueId, startDate.takeUnless { it == sportsTodayDate() }, forceRefresh = sameMatch)
                        val row = matches.data?.firstOrNull { it.id == matchId && (leagueId == null || it.leagueId == leagueId) }
                            ?: throw PluginException("E_NOT_FOUND", matches.error ?: "比赛不存在")
                        SportsMatchState(
                            detail = SportsSection(error = matches.error, offline = matches.offline, stale = matches.stale),
                            fallback = row,
                            scheduleDate = startDate,
                            offline = matches.offline,
                            stale = matches.stale,
                        )
                    }
                    loaded to source
                }
            }
            if (matchGeneration.get() != generation) return@launch
            matchSession = result.getOrNull()?.second?.session
            val loaded = result.fold(
                onSuccess = { (state, source) -> state.copy(canPlay = source.canPlay,
                    canOpenTeam = source.provider.supports("team"), canOpenPlayer = source.provider.supports("player")) },
                onFailure = { SportsMatchState(detail = SportsSection(error = it.sportsError())) },
            )
            _match.value = _match.value.mergeMatch(loaded)
            result.getOrNull()?.second?.let(::applyDetailPolicy)
        }
    }

    private fun canAutoRefresh(): Boolean {
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.isPowerSaveMode) return false
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            return manager.activeNetworkInfo?.isConnected == true
        }
        val network = manager.activeNetwork?.let(manager::getNetworkCapabilities)
        return network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun updateRefreshLoop() {
        refreshJob?.cancel()
        refreshJob = null
        if (!homeVisible) return
        refreshJob = viewModelScope.launch {
            while (true) {
                val next = homeRefresh.nextMs ?: return@launch
                delay(next - SystemClock.elapsedRealtime())
                val current = _home.value
                if (current.loading || current.sources.any { it.matches.loading || it.news?.loading == true }) return@launch
                if (canAutoRefresh()) {
                    loadHome(forceRefresh = true, matchesOnly = true, due = homeRefresh.due(SystemClock.elapsedRealtime()), background = true)
                    return@launch
                }
                delay(60_000L)
            }
        }
    }

    private fun applyDetailPolicy(source: SportsSource) {
        if (!source.ready) return
        lastDetailUpdateMs = SystemClock.elapsedRealtime()
        detailPolicy = source.installed.id to source.provider.refreshPolicy
        updateDetailRefreshLoop()
    }

    private fun updateDetailRefreshLoop() {
        detailRefreshJob?.cancel()
        detailRefreshJob = null
        if (!detailVisible) return
        val pluginId = detailPluginId ?: return
        val policy = detailPolicy?.takeIf { it.first == pluginId }?.second ?: return
        val leagueId = detailLeagueId
        val matchId = detailMatchId
        detailRefreshJob = viewModelScope.launch {
            var lastCheck = lastDetailUpdateMs
            while (detailVisible && detailPluginId == pluginId) {
                val match = _match.value.detail.data?.match ?: _match.value.fallback
                val live = if (matchId != null) {
                    if (match?.phase == SportsPhase.FINISHED || match?.phase == SportsPhase.CANCELLED) return@launch
                    match?.isLive == true
                } else {
                    _league.value?.matches?.data.orEmpty().any { it.isLive }
                }
                val interval = policy.intervalSec(live) ?: return@launch
                delay(lastCheck + interval * 1000L - SystemClock.elapsedRealtime())
                lastCheck = SystemClock.elapsedRealtime()
                if (!detailVisible || detailPluginId != pluginId || detailLeagueId != leagueId || detailMatchId != matchId) return@launch
                if (!canAutoRefresh()) continue
                if (matchId != null) {
                    if (matchKey != Triple(pluginId, matchId, leagueId) || _match.value.detail.loading) continue
                    loadMatch(pluginId, matchId, leagueId)
                } else if (leagueId != null) {
                    if (leagueKey != (pluginId to leagueId) || _league.value?.activeTab != "matches" || _league.value?.matches?.loading != false) continue
                    loadSchedule(pluginId, leagueId, forceRefresh = true, matchesOnly = true)
                }
            }
        }
    }
}
