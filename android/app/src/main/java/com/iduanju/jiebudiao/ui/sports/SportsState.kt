package com.iduanju.jiebudiao.ui.sports

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsReplayPage
import com.iduanju.jiebudiao.core.plugin.SportsPlayerDetail
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.core.plugin.SportsTeamDetail
import com.iduanju.jiebudiao.plugin.PluginStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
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
    val liveRefreshSec: Int = 0,
    val idleRefreshSec: Int = 0,
    val minIntervalSec: Int = 0,
    val standings: SportsSection<SportsStandings>? = null,
    val news: SportsSection<SportsNewsPage>? = null,
    val capabilities: Set<String> = emptySet(),
)
data class SportsHomeState(val loading: Boolean = false, val sources: List<SportsHomeSource> = emptyList(), val error: String? = null)
internal data class SportsHomePanelState(
    val key: SportsLeagueKey? = null,
    val standings: SportsSection<SportsStandings> = SportsSection(),
    val news: SportsSection<SportsNewsPage> = SportsSection(),
)
data class SportsLeagueState(
    val pluginId: String,
    val league: SportsLeague?,
    val matches: SportsSection<List<SportsMatch>> = SportsSection(),
    val standings: SportsSection<SportsStandings> = SportsSection(),
    val teams: SportsSection<List<SportsTeam>> = SportsSection(),
    val news: SportsSection<SportsNewsPage> = SportsSection(),
    val replays: SportsSection<SportsReplayPage> = SportsSection(),
    val activeTab: String = "matches",
    val offline: Boolean = false,
    val stale: Boolean = false,
)
data class SportsMatchState(
    val detail: SportsSection<SportsMatchDetail> = SportsSection(),
    val fallback: SportsMatch? = null,
    val canPlay: Boolean = false,
    val offline: Boolean = false,
    val stale: Boolean = false,
)

private data class SportsLoadResult<T>(
    val data: T? = null,
    val error: String? = null,
    val offline: Boolean = false,
    val stale: Boolean = false,
    val fetchedAtMs: Long? = null,
)

private fun <T> SportsLoadResult<T>.asSection(): SportsSection<T> = SportsSection(
    data = data,
    error = error,
    offline = offline,
    stale = stale,
    fetchedAtMs = fetchedAtMs,
)

private class SportsRepository(private val store: PluginStore) {
    fun installedSources(): List<Pair<PluginStore.Installed, PluginSports>> = store.plugins
        .filter { it.enabled && it.type == "sports" }
        .mapNotNull { installed -> runCatching { installed to store.sports(installed.id) }.getOrNull() }

    fun source(pluginId: String): Pair<PluginStore.Installed, PluginSports> {
        val installed = store.plugins.firstOrNull { it.id == pluginId && it.enabled && it.type == "sports" }
            ?: throw PluginException("E_UNSUPPORTED", "赛事插件未安装或已停用")
        return installed to store.sports(pluginId)
    }

    fun version(pluginId: String): String = store.plugins.firstOrNull { it.id == pluginId }?.version.orEmpty()
}

class SportsViewModel(
    store: PluginStore,
    private val context: Context,
) : ViewModel() {
    private val repository = SportsRepository(store)
    private val _home = MutableStateFlow(SportsHomeState())
    val home: StateFlow<SportsHomeState> = _home.asStateFlow()
    private val _homePanel = MutableStateFlow(SportsHomePanelState())
    internal val homePanel: StateFlow<SportsHomePanelState> = _homePanel.asStateFlow()
    private val _league = MutableStateFlow<SportsLeagueState?>(null)
    val league: StateFlow<SportsLeagueState?> = _league.asStateFlow()
    private val _match = MutableStateFlow(SportsMatchState())
    val match: StateFlow<SportsMatchState> = _match.asStateFlow()
    private val homeGeneration = AtomicInteger()
    private val homePanelGeneration = AtomicInteger()
    private var homePanelKey: SportsLeagueKey? = null
    private val leagueGeneration = AtomicInteger()
    private val matchGeneration = AtomicInteger()
    private var homeVisible = false
    private var refreshJob: Job? = null
    private var detailRefreshJob: Job? = null
    private var detailVisible = false
    private var detailPluginId: String? = null
    private var detailLeagueId: String? = null
    private var detailMatchId: String? = null
    private var refreshBackoffSec = 0
    private val reminderScheduler = SportsReminderScheduler(context)
    private val sportsCache = SportsCache.shared(context)

    private fun <T> loadCached(
        key: SportsCacheKey,
        forceRefresh: Boolean = false,
        fetch: () -> T,
    ): SportsLoadResult<T> {
        val cached = sportsCache.read<T>(key)
        if (!forceRefresh && cached != null && !cached.stale) {
            return SportsLoadResult(data = cached.data, fetchedAtMs = cached.storedAtMs)
        }
        val result = runCatching(fetch)
        result.getOrNull()?.let { value ->
            sportsCache.put(key, value)
            return SportsLoadResult(data = value, fetchedAtMs = System.currentTimeMillis())
        }
        val fallback = sportsCache.read<T>(key)
        if (fallback != null) {
            return SportsLoadResult(
                data = fallback.data,
                error = result.exceptionOrNull()?.message,
                offline = true,
                stale = fallback.stale,
                fetchedAtMs = fallback.storedAtMs,
            )
        }
        return SportsLoadResult(error = result.exceptionOrNull()?.message)
    }

    private fun cacheKey(kind: SportsCacheKind, pluginId: String, vararg args: Pair<String, String?>): SportsCacheKey =
        SportsCacheKey.of(kind, pluginId, "pluginVersion" to repository.version(pluginId), *args)

    fun loadHome() {
        loadHome(forceRefresh = false)
    }

    fun reloadHome() {
        loadHome(forceRefresh = true)
    }

    fun loadHomePanels(pluginId: String, leagueId: String, forceRefresh: Boolean = false) {
        val key = SportsLeagueKey(pluginId, leagueId)
        if (!forceRefresh && homePanelKey == key && (_homePanel.value.standings.data != null || _homePanel.value.news.data != null ||
                _homePanel.value.standings.loading || _homePanel.value.news.loading)) return
        val generation = homePanelGeneration.incrementAndGet()
        homePanelKey = key
        val providerResult = runCatching { repository.source(pluginId).second }
        val provider = providerResult.getOrNull()
        val league = _home.value.sources.firstOrNull { it.pluginId == pluginId }?.leagues?.data?.firstOrNull { it.id == leagueId }
        // `league.tabs` is already filtered against the provider's runtime capabilities by
        // PluginSports.leagues(). Do not call supports() here: the home screen can reach this
        // method before the bootstrap call has completed, which would incorrectly suppress the
        // current league's panel on a cold load.
        val standingsEnabled = league?.tabs?.contains("standings") == true
        val newsEnabled = league?.tabs?.contains("news") == true
        val old = _homePanel.value.takeIf { it.key == key } ?: SportsHomePanelState(key)
        val cachedStandings = if (standingsEnabled) sportsCache.read<SportsStandings>(cacheKey(SportsCacheKind.STANDINGS, pluginId, "leagueId" to leagueId)) else null
        val cachedNews = if (newsEnabled) sportsCache.read<SportsNewsPage>(cacheKey(SportsCacheKind.NEWS, pluginId, "leagueId" to leagueId, "page" to "1")) else null
        _homePanel.value = SportsHomePanelState(
            key,
            cachedStandings?.let { SportsSection(data = it.data, stale = it.stale, fetchedAtMs = it.storedAtMs) } ?: old.standings.copy(loading = standingsEnabled, error = null),
            cachedNews?.let { SportsSection(data = it.data, stale = it.stale, fetchedAtMs = it.storedAtMs) } ?: old.news.copy(loading = newsEnabled, error = null),
        )
        if (provider == null) {
            _homePanel.value = _homePanel.value.copy(
                standings = _homePanel.value.standings.copy(loading = false, error = providerResult.exceptionOrNull()?.message),
                news = _homePanel.value.news.copy(loading = false, error = providerResult.exceptionOrNull()?.message),
            )
            return
        }
        if (!standingsEnabled && !newsEnabled) return
        viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                val standings = if (standingsEnabled) runCatching {
                    loadCached(cacheKey(SportsCacheKind.STANDINGS, pluginId, "leagueId" to leagueId), forceRefresh) { provider.standings(leagueId) }
                }.getOrElse { SportsLoadResult(error = it.message) } else null
                val news = if (newsEnabled) runCatching {
                    loadCached(cacheKey(SportsCacheKind.NEWS, pluginId, "leagueId" to leagueId, "page" to "1"), forceRefresh) { provider.news(leagueId, 1) }
                }.getOrElse { SportsLoadResult(error = it.message) } else null
                standings to news
            }
            if (homePanelGeneration.get() == generation && homePanelKey == key) {
                _homePanel.value = SportsHomePanelState(key,
                    results.first?.asSection() ?: _homePanel.value.standings.copy(loading = false),
                    results.second?.asSection() ?: _homePanel.value.news.copy(loading = false))
            }
        }
    }

    fun loadMoreHomeNews(pluginId: String, leagueId: String) {
        val key = SportsLeagueKey(pluginId, leagueId)
        val current = _homePanel.value
        val page = current.news.data ?: return
        if (homePanelKey != key || current.key != key || !page.hasMore || current.news.loading) return
        val nextPage = page.page + 1
        val generation = homePanelGeneration.get()
        _homePanel.value = current.copy(news = current.news.copy(loading = true, error = null))
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val provider = repository.source(pluginId).second
                    loadCached(cacheKey(SportsCacheKind.NEWS, pluginId, "leagueId" to leagueId, "page" to nextPage.toString())) {
                        provider.news(leagueId, nextPage)
                    }
                }.getOrElse { SportsLoadResult(error = it.message) }
            }
            if (homePanelGeneration.get() != generation || homePanelKey != key || _homePanel.value.key != key) return@launch
            val latest = _homePanel.value.news
            val newerPage = result.data
            _homePanel.value = _homePanel.value.copy(news = if (newerPage != null) {
                SportsSection(
                    data = page.copy(
                        items = (latest.data?.items.orEmpty() + newerPage.items).distinctBy { it.id },
                        page = newerPage.page,
                        hasMore = newerPage.hasMore,
                    ),
                    error = result.error,
                    offline = result.offline,
                    stale = result.stale,
                    fetchedAtMs = result.fetchedAtMs,
                )
            } else latest.copy(loading = false, error = result.error, offline = result.offline, stale = result.stale))
        }
    }

    private fun loadHome(forceRefresh: Boolean) {
        val generation = homeGeneration.incrementAndGet()
        val previous = _home.value
        val installedSources = repository.installedSources()
        val cachedSources = installedSources.map { (installedSource, provider) ->
            cachedHomeSource(installedSource, provider, previous.sources.firstOrNull { it.pluginId == installedSource.id })
        }
        // Snapshot first: a revisit never flashes an empty home while stale data is revalidated.
        _home.value = previous.copy(
            loading = cachedSources.isEmpty() || cachedSources.none { it.leagues.data != null || it.matches.data != null },
            sources = cachedSources.ifEmpty { previous.sources },
        )
        viewModelScope.launch {
            var completed = 0
            withContext(Dispatchers.IO) {
                installedSources.forEach { (installed, provider) ->
                    val oldSource = _home.value.sources.firstOrNull { it.pluginId == installed.id }
                    val leagues = loadCached(
                        cacheKey(SportsCacheKind.LEAGUES, installed.id),
                        forceRefresh,
                    ) { provider.leagues() }
                    val matches = loadCached(
                        cacheKey(
                            SportsCacheKind.MATCHES,
                            installed.id,
                            "leagueId" to null,
                            "date" to null,
                            "tz" to null,
                        ),
                        forceRefresh,
                    ) { provider.matches() }
                    val replayPages = leagues.data.orEmpty().mapNotNull { league ->
                        if (!provider.supports("replays")) return@mapNotNull null
                        runCatching {
                            loadCached(
                                cacheKey(SportsCacheKind.REPLAYS, installed.id, "leagueId" to league.id, "page" to "1"),
                                forceRefresh,
                            ) { provider.replays(league.id, 1) }
                        }.getOrNull()?.data?.items.orEmpty()
                    }.flatten()
                    val homeMatches = matches.data.orEmpty() + replayPages
                    val primary = SportsHomeSource(installed.id, installed.name,
                        leagues.asSection(), matches.copy(data = homeMatches.distinctBy { it.id }).asSection(),
                        provider.refreshPolicy.liveRefreshSec,
                        provider.refreshPolicy.idleRefreshSec,
                        provider.refreshPolicy.minIntervalSec,
                        oldSource?.standings,
                        oldSource?.news,
                        capabilities = runCatching { provider.effectiveCapabilities }.getOrDefault(emptySet()))
                    if (homeGeneration.get() == generation) {
                        _home.value = _home.value.copy(
                            loading = true,
                            sources = _home.value.sources.filterNot { it.pluginId == installed.id } + primary,
                        )
                    }
                    val previewLeagueId = leagues.data
                        ?.firstOrNull { "standings" in it.tabs }
                        ?.id
                        ?: leagues.data?.firstOrNull()?.id
                    val standings = if (provider.supports("standings") && previewLeagueId != null) {
                        loadCached(
                            cacheKey(SportsCacheKind.STANDINGS, installed.id, "leagueId" to previewLeagueId),
                            forceRefresh,
                        ) { provider.standings(previewLeagueId) }
                    } else null
                    val news = if (provider.supports("news")) {
                        loadCached(
                            cacheKey(SportsCacheKind.NEWS, installed.id, "leagueId" to null, "page" to "1"),
                            forceRefresh,
                        ) { provider.news(null, 1) }
                    } else null
                    val complete = primary.copy(standings = standings?.asSection() ?: primary.standings,
                        news = news?.asSection() ?: primary.news)
                    if (homeGeneration.get() == generation) {
                        completed++
                        _home.value = _home.value.copy(
                            loading = completed < installedSources.size,
                            sources = _home.value.sources.filterNot { it.pluginId == installed.id } + complete,
                        )
                        reminderScheduler.reschedule(reminderRows(_home.value.sources))
                    }
                }
            }
            if (homeGeneration.get() == generation) updateRefreshLoop()
        }
    }

    private fun cachedHomeSource(
        installed: PluginStore.Installed,
        provider: PluginSports,
        previous: SportsHomeSource?,
    ): SportsHomeSource {
        val leagues = sportsCache.read<List<SportsLeague>>(cacheKey(SportsCacheKind.LEAGUES, installed.id))
        val matches = sportsCache.read<List<SportsMatch>>(cacheKey(
            SportsCacheKind.MATCHES, installed.id, "leagueId" to null, "date" to null, "tz" to null,
        ))
        val leagueId = leagues?.data?.firstOrNull { "standings" in it.tabs }?.id ?: leagues?.data?.firstOrNull()?.id
        val standings = leagueId?.let {
            sportsCache.read<SportsStandings>(cacheKey(SportsCacheKind.STANDINGS, installed.id, "leagueId" to it))
        }
        val news = sportsCache.read<SportsNewsPage>(cacheKey(
            SportsCacheKind.NEWS, installed.id, "leagueId" to null, "page" to "1",
        ))
        return SportsHomeSource(
            installed.id, installed.name,
            leagues?.let { SportsSection(data = it.data, stale = it.stale, fetchedAtMs = it.storedAtMs) }
                ?: previous?.leagues ?: SportsSection(loading = true),
            matches?.let { SportsSection(data = it.data, stale = it.stale, fetchedAtMs = it.storedAtMs) }
                ?: previous?.matches ?: SportsSection(loading = true),
            provider.refreshPolicy.liveRefreshSec, provider.refreshPolicy.idleRefreshSec, provider.refreshPolicy.minIntervalSec,
            standings?.let { SportsSection(data = it.data, stale = it.stale, fetchedAtMs = it.storedAtMs) } ?: previous?.standings,
            news?.let { SportsSection(data = it.data, stale = it.stale, fetchedAtMs = it.storedAtMs) } ?: previous?.news,
            capabilities = previous?.capabilities.orEmpty(),
        )
    }

    fun refreshHomeMatches() {
        val generation = homeGeneration.incrementAndGet()
        val before = _home.value
        _home.value = before.copy(sources = before.sources.map { source ->
            source.copy(matches = source.matches.copy(loading = true, error = null))
        })
        viewModelScope.launch {
            val refreshed = withContext(Dispatchers.IO) {
                before.sources.map { source ->
                    val result = runCatching {
                        val provider = repository.source(source.pluginId).second
                        loadCached(
                            cacheKey(
                                SportsCacheKind.MATCHES,
                                source.pluginId,
                                "leagueId" to null,
                                "date" to null,
                                "tz" to null,
                            ),
                            forceRefresh = true,
                        ) { provider.matches() }
                    }.getOrElse { SportsLoadResult(error = it.message) }
                    val section = result.asSection().let { section ->
                        if (section.data == null && source.matches.data != null) {
                            section.copy(data = source.matches.data, fetchedAtMs = source.matches.fetchedAtMs, stale = true)
                        } else section
                    }
                    val merged = result.data?.let { latest ->
                        section.copy(data = mergeSportsMatches(source.matches.data.orEmpty(), latest))
                    } ?: section
                    source.copy(matches = merged)
                }
            }
            if (homeGeneration.get() == generation) {
                _home.value = SportsHomeState(sources = refreshed)
                reminderScheduler.reschedule(reminderRows(refreshed))
                refreshBackoffSec = if (refreshed.any { it.matches.error != null }) {
                    (refreshBackoffSec.takeIf { it > 0 }?.times(2) ?: 30).coerceAtMost(300)
                } else 0
            }
        }
    }

    fun setHomeVisible(visible: Boolean) {
        homeVisible = visible
        updateRefreshLoop()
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
            .filter { it.id !in latestIds && !it.note.orEmpty().contains("[host-carried]") }
            .map { old ->
                old.copy(note = listOfNotNull(old.note, "[host-carried] 本轮未返回").joinToString(" · "))
            }
        return (latest + carried)
            .distinctBy { it.id }
            .sortedWith(
                compareBy<SportsMatch> { it.status.lowercase() !in setOf("live", "inplay", "playing") }
                    .thenBy { it.kickoffMs }
                    .thenBy { it.id },
            )
    }

    private fun reminderRows(sources: List<SportsHomeSource>): List<SportsReminderMatch> =
        sources.flatMap { source ->
            source.matches.data.orEmpty().map { match ->
                SportsReminderMatch(
                    key = SportsEntityKey(source.pluginId, match.id),
                    kickoffMs = match.kickoffMs,
                    status = match.status,
                    matchId = match.id,
                    leagueId = match.leagueId,
                    title = match.title,
                    pluginName = source.pluginName,
                )
            }
        }

    fun loadLeague(pluginId: String, leagueId: String, retry: Boolean = false) {
        val generation = leagueGeneration.incrementAndGet()
        val previous = _league.value?.takeIf { it.pluginId == pluginId && it.league?.id == leagueId }
        _league.value = (previous ?: SportsLeagueState(pluginId, null)).copy(
            matches = previous?.matches?.copy(loading = true, error = null) ?: SportsSection(loading = true),
        )
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) {
                val (_, provider) = repository.source(pluginId)
                val leagues = loadCached(
                    cacheKey(SportsCacheKind.LEAGUES, pluginId),
                ) { provider.leagues() }
                val league = leagues.data?.firstOrNull { it.id == leagueId }
                    ?: throw PluginException("E_NOT_FOUND", "联赛不存在")
                val baseMatches = loadCached(
                    cacheKey(
                        SportsCacheKind.MATCHES,
                        pluginId,
                        "leagueId" to leagueId,
                        "date" to null,
                        "tz" to null,
                    ),
                ) { provider.matches(leagueId) }
                val replayPage = if (provider.supports("replays")) {
                    loadCached(
                        cacheKey(SportsCacheKind.REPLAYS, pluginId, "leagueId" to leagueId, "page" to "1"),
                    ) { provider.replays(leagueId, 1) }
                } else null
                val matches = if (replayPage?.data != null) {
                    baseMatches.copy(data = (baseMatches.data.orEmpty() + replayPage.data.items).distinctBy { it.id })
                } else baseMatches
                SportsLeagueState(pluginId, league,
                    matches.asSection(),
                    previous?.standings ?: SportsSection(), previous?.teams ?: SportsSection(), previous?.news ?: SportsSection(),
                    replays = replayPage?.asSection() ?: SportsSection(),
                    activeTab = previous?.activeTab ?: "matches",
                    offline = leagues.offline || matches.offline,
                    stale = leagues.stale || matches.stale)
            }
            if (leagueGeneration.get() == generation) _league.value = state
        }
    }

    fun loadLeagueTab(tab: String, page: Int = 1) {
        val current = _league.value ?: return
        val generation = leagueGeneration.incrementAndGet()
        _league.value = current.copy(activeTab = tab,
            standings = if (tab == "standings") current.standings.copy(loading = true, error = null) else current.standings,
            teams = if (tab == "teams") current.teams.copy(loading = true, error = null) else current.teams,
            news = if (tab == "news") current.news.copy(loading = true, error = null) else current.news,
            replays = if (tab == "replays") current.replays.copy(loading = true, error = null) else current.replays)
        viewModelScope.launch {
            val update = withContext(Dispatchers.IO) {
                val (_, provider) = repository.source(current.pluginId)
                when (tab) {
                    "standings" -> {
                        val leagueId = current.league?.id.orEmpty()
                        val result = loadCached(
                            cacheKey(SportsCacheKind.STANDINGS, current.pluginId, "leagueId" to leagueId),
                        ) { provider.standings(leagueId) }
                        current.copy(activeTab = tab, standings = result.asSection(), offline = result.offline, stale = result.stale)
                    }
                    "teams" -> {
                        val leagueId = current.league?.id.orEmpty()
                        val result = loadCached(
                            cacheKey(SportsCacheKind.TEAMS, current.pluginId, "leagueId" to leagueId),
                        ) { provider.teams(leagueId) }
                        current.copy(activeTab = tab, teams = result.asSection(), offline = result.offline, stale = result.stale)
                    }
                    "news" -> {
                        val result = loadCached(
                            cacheKey(
                                SportsCacheKind.NEWS,
                                current.pluginId,
                                "leagueId" to current.league?.id,
                                "page" to page.toString(),
                            ),
                        ) { provider.news(current.league?.id, page) }
                        current.copy(activeTab = tab, news = result.asSection(), offline = result.offline, stale = result.stale)
                    }
                    "replays" -> {
                        val leagueId = current.league?.id
                        val safePage = page.coerceAtLeast(1)
                        val result = loadCached(
                            cacheKey(SportsCacheKind.REPLAYS, current.pluginId, "leagueId" to leagueId, "page" to safePage.toString()),
                        ) { provider.replays(leagueId, safePage) }
                        val existing = current.replays.data
                        val merged = if (safePage > 1 && existing != null) {
                            result.data?.let { fresh -> fresh.copy(items = (existing.items + fresh.items).distinctBy { it.id }) } ?: existing
                        } else result.data
                        current.copy(
                            activeTab = tab,
                            replays = if (result.error == null) result.asSection().copy(data = merged) else result.asSection(),
                            offline = result.offline,
                            stale = result.stale,
                        )
                    }
                    else -> current.copy(activeTab = "matches")
                }
            }
            if (leagueGeneration.get() == generation) _league.value = update
        }
    }

    fun loadMatch(pluginId: String, matchId: String, leagueId: String?) {
        val generation = matchGeneration.incrementAndGet()
        _match.value = SportsMatchState(detail = SportsSection(loading = true))
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val (_, provider) = repository.source(pluginId)
                provider.leagues()
                if (provider.supports("match")) {
                    val detail = loadCached(
                        cacheKey(
                            SportsCacheKind.MATCH_DETAIL,
                            pluginId,
                            "matchId" to matchId,
                            "leagueId" to leagueId,
                        ),
                    ) { provider.matchDetail(matchId, leagueId) }
                    SportsMatchState(
                        detail = detail.asSection(),
                        canPlay = provider.supports("play"),
                        offline = detail.offline,
                        stale = detail.stale,
                    )
                } else {
                    val matches = loadCached(
                        cacheKey(
                            SportsCacheKind.MATCHES,
                            pluginId,
                            "leagueId" to leagueId,
                            "date" to null,
                            "tz" to null,
                        ),
                    ) { provider.matches(leagueId) }
                    val row = matches.data?.firstOrNull { it.id == matchId }
                        ?: throw PluginException("E_NOT_FOUND", "比赛不存在")
                    SportsMatchState(
                        detail = SportsSection(error = matches.error, offline = matches.offline, stale = matches.stale),
                        fallback = row,
                        canPlay = provider.supports("play"),
                        offline = matches.offline,
                        stale = matches.stale,
                    )
                }
            }
            if (matchGeneration.get() == generation) _match.value = result
        }
    }

    private fun updateRefreshLoop() {
        refreshJob?.cancel()
        refreshJob = null
        if (!homeVisible) return
        refreshJob = viewModelScope.launch {
            while (true) {
                val interval = _home.value.sources.mapNotNull { source ->
                    val hasLive = source.matches.data.orEmpty().any {
                        it.hasLive || it.status.lowercase() in setOf("live", "inplay", "playing")
                    }
                    val base = if (hasLive) source.liveRefreshSec else source.idleRefreshSec
                    if (base <= 0) return@mapNotNull null
                    val lowerBound = if (hasLive) 15 else 120
                    val upperBound = if (hasLive) 300 else 3600
                    maxOf(base, source.minIntervalSec, lowerBound).coerceAtMost(upperBound)
                }.minOrNull() ?: return@launch
                val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val delaySec = if (power.isPowerSaveMode) maxOf(interval, 60)
                else refreshBackoffSec.takeIf { it > 0 } ?: interval
                delay(delaySec * 1000L)
                val currentPower = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val network = manager.activeNetwork?.let(manager::getNetworkCapabilities)
                val online = network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                if (!currentPower.isPowerSaveMode && online) refreshHomeMatches()
            }
        }
    }

    private fun updateDetailRefreshLoop() {
        detailRefreshJob?.cancel()
        detailRefreshJob = null
        if (!detailVisible) return
        val pluginId = detailPluginId ?: return
        detailRefreshJob = viewModelScope.launch {
            val provider = withContext(Dispatchers.IO) {
                runCatching {
                    val provider = repository.source(pluginId).second
                    provider.leagues()
                    provider
                }.getOrNull()
            } ?: return@launch
            val policy = provider.refreshPolicy
            while (detailVisible && detailPluginId == pluginId) {
                val live = if (detailMatchId != null) {
                    _match.value.detail.data?.match?.status?.lowercase() in setOf("live", "inplay", "playing")
                } else {
                    _league.value?.matches?.data.orEmpty().any {
                        it.status.lowercase() in setOf("live", "inplay", "playing")
                    }
                }
                val matchStatus = _match.value.detail.data?.match?.status?.lowercase()
                if (detailMatchId != null && matchStatus in setOf("finished", "ended", "cancelled", "canceled")) {
                    return@launch
                }
                val base = if (live) policy.liveRefreshSec else policy.idleRefreshSec
                if (base <= 0) return@launch
                val lowerBound = if (live) 15 else 120
                val upperBound = if (live) 300 else 3600
                val interval = maxOf(base, policy.minIntervalSec, lowerBound)
                    .coerceAtMost(upperBound)
                delay(interval * 1000L)
                if (!detailVisible || detailPluginId != pluginId) return@launch
                val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val network = manager.activeNetwork?.let(manager::getNetworkCapabilities)
                val online = network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                if (power.isPowerSaveMode || !online) continue
                val matchId = detailMatchId
                if (matchId != null) {
                    loadMatch(pluginId, matchId, detailLeagueId)
                } else {
                    detailLeagueId?.let { loadLeague(pluginId, it) }
                }
            }
        }
    }
}
