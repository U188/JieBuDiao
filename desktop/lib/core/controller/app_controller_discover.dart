part of '../app_controller.dart';

extension AppControllerDiscoverExt on AppController {
  static int filterSelectType(dynamic value) {
    if (value is num) {
      return value == 1 ? 1 : 2;
    }
    switch (value?.toString().trim().toLowerCase()) {
      case '1':
        return 1;
      case 'multi':
        return 1;
      case '2':
      case 'single':
      default:
        return 2;
    }
  }

  static Map<String, Set<String>> updateFilterSelection({
    required Map<String, Set<String>> current,
    required List<FilterRow> rows,
    required String rowType,
    required String optionId,
  }) {
    final row = rows.where((row) => row.type == rowType).firstOrNull;
    final isGenre = rowType == 'genre';
    final isMulti =
        !isGenre && row != null && filterSelectType(row.selectType) == 1;
    final updated = {
      for (final entry in current.entries) entry.key: {...entry.value},
    };
    if (optionId.isEmpty) {
      updated.remove(rowType);
    } else if (isMulti) {
      final values = {...?updated[rowType]};
      if (!values.add(optionId)) values.remove(optionId);
      if (values.isEmpty) {
        updated.remove(rowType);
      } else {
        updated[rowType] = values;
      }
    } else {
      updated[rowType] = {optionId};
    }
    if (isGenre) {
      final genre = updated['genre']?.firstOrNull;
      return genre == null
          ? {}
          : {
              'genre': {genre},
            };
    }
    return updated;
  }

  static Map<String, Set<String>> resetFilterSelection() => {};

  // ==================== Home Feed ====================

  Future<void> selectHomeSource(String sourceId) async {
    if (core == null) return;
    final gen = ++_homeGen;
    activeSourceId = sourceId;
    activeHomeGroup = null;
    activeCategoryId = null;
    homePage = 1;
    homeHasMore = false;
    loadingHome = true;
    homeError = null;
    notifyListeners();
    try {
      final res = await core!.invoke('plugin.home', {
        'pluginId': sourceId,
      }) as Map<String, dynamic>;
      if (gen != _homeGen) return;
      homeCategories = ((res['categories'] as List?) ?? const [])
          .map((e) => CategoryDef.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
      homeItems = ((res['items'] as List?) ?? const [])
          .map((e) => MediaItem.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
      final groups = homeGroups;
      if (groups.isNotEmpty) {
        activeHomeGroup = groups.first;
      }
      if (homeCategories.isNotEmpty) {
        activeCategoryId =
            homeCategories.where((c) => c.isHome).firstOrNull?.id ??
            visibleHomeSubCategories.firstOrNull?.id ??
            homeCategories.first.id;
        homeHasMore = true;
      }
      if (homeItems.isEmpty && activeCategoryId != null) {
        await selectHomeCategory(activeCategoryId!, generation: gen);
      }
    } catch (e) {
      if (gen != _homeGen) return;
      homeError = e.toString();
      homeItems = [];
    } finally {
      if (gen == _homeGen) {
        loadingHome = false;
        notifyListeners();
      }
    }
  }

  Future<void> selectHomeGroup(String group) async {
    activeHomeGroup = group;
    final firstSub = visibleHomeSubCategories.firstOrNull;
    notifyListeners();
    if (firstSub != null) {
      await selectHomeCategory(firstSub.id);
    }
  }

  Future<void> selectHomeCategory(String categoryId, {int? generation}) async {
    if (core == null || activeSourceId == null) return;
    final gen = generation ?? ++_homeGen;
    activeCategoryId = categoryId;
    homePage = 1;
    homeOffset = 0;
    homeSessionId = null;
    homeHasMore = false;
    loadingHome = true;
    homeError = null;
    notifyListeners();
    try {
      final res = await core!.invoke('plugin.category', {
        'pluginId': activeSourceId,
        'categoryId': categoryId,
        'page': 1,
        'offset': 0,
      }) as Map<String, dynamic>;
      if (gen != _homeGen) return;
      homeItems = ((res['items'] as List?) ?? const [])
          .map((e) => MediaItem.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
      homeOffset = (res['nextOffset'] as num?)?.toInt() ?? homeItems.length;
      homeSessionId = res['sessionId']?.toString();
      homeHasMore = res['hasMore'] == true;
    } catch (e) {
      if (gen != _homeGen) return;
      homeError = e.toString();
    } finally {
      if (gen == _homeGen) {
        loadingHome = false;
        notifyListeners();
      }
    }
  }

  Future<void> loadMoreHome() async {
    if (core == null || activeSourceId == null || activeCategoryId == null) {
      return;
    }
    if (loadingMoreHome || !homeHasMore) return;
    loadingMoreHome = true;
    notifyListeners();
    try {
      final nextPage = homePage + 1;
      final res = await core!.invoke('plugin.category', {
        'pluginId': activeSourceId,
        'categoryId': activeCategoryId,
        'page': nextPage,
        'offset': homeOffset,
        if (homeSessionId != null && homeSessionId!.isNotEmpty)
          'sessionId': homeSessionId,
        'seenIds': homeItems.map((e) => e.id).take(200).toList(),
      }) as Map<String, dynamic>;
      final added = ((res['items'] as List?) ?? const [])
          .map((e) => MediaItem.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
      final seen = homeItems.map((e) => e.id).toSet();
      final fresh = added.where((e) => !seen.contains(e.id)).toList();
      homeItems = [...homeItems, ...fresh];
      homePage = nextPage;
      homeOffset =
          (res['nextOffset'] as num?)?.toInt() ?? (homeOffset + added.length);
      final ns = res['sessionId']?.toString();
      if (ns != null && ns.isNotEmpty) homeSessionId = ns;
      homeHasMore = res['hasMore'] == true && fresh.isNotEmpty;
    } catch (e) {
      showToast('加载更多失败：$e');
    } finally {
      loadingMoreHome = false;
      notifyListeners();
    }
  }

  // ==================== Discover (`找剧`: 榜单 / 筛选 / 剧星榜) ====================

  void setDiscoverMode(int mode) {
    discoverMode = mode;
    notifyListeners();
    ensureDiscoverLoaded();
  }

  Future<void> ensureDiscoverLoaded() async {
    if (core == null) return;
    if (discoverMode == 0) {
      final pid = discoverPluginId ?? rankCapablePlugins.firstOrNull?.id;
      if (pid != null &&
          (discoverRankItems.isEmpty || discoverPluginId != pid)) {
        await selectDiscoverRankPlugin(pid);
      }
    } else if (discoverMode == 1) {
      final pid = filterPluginId ?? filterCapablePlugins.firstOrNull?.id;
      if (pid != null && (filterRows.isEmpty || filterPluginId != pid)) {
        await selectFilterPlugin(pid);
      }
    } else if (discoverMode == 2) {
      final pid = actorRankPluginId ?? peopleRankPlugins.firstOrNull?.id;
      if (pid != null && (rankedActors.isEmpty || actorRankPluginId != pid)) {
        await selectActorRankPlugin(pid);
      }
    }
  }

  List<String> get discoverRankGroups {
    final groups = <String>[];
    for (final c in discoverCategories) {
      final g = c.resolvedGroup;
      if (g != null && !groups.contains(g)) {
        groups.add(g);
      }
    }
    return groups;
  }

  List<CategoryDef> get discoverVisibleRankSubs {
    final groups = discoverRankGroups;
    if (groups.isEmpty) return discoverCategories;
    final g = (discoverRankGroup != null && groups.contains(discoverRankGroup))
        ? discoverRankGroup!
        : groups.first;
    return discoverCategories.where((c) => c.resolvedGroup == g).toList();
  }

  Future<void> selectDiscoverRankPlugin(String pid) async {
    if (core == null) return;
    discoverPluginId = pid;
    discoverRankGroup = null;
    discoverRankCatId = null;
    loadingDiscoverRank = true;
    notifyListeners();
    try {
      final pl = plugins.where((p) => p.id == pid).firstOrNull;
      var cats = pl?.cachedCategories ?? const <CategoryDef>[];
      if (cats.isEmpty) {
        final h = await core!.invoke('plugin.home', {
          'pluginId': pid,
        }) as Map<String, dynamic>;
        cats = ((h['categories'] as List?) ?? const [])
            .map(
              (e) => CategoryDef.fromJson(Map<String, dynamic>.from(e as Map)),
            )
            .toList();
      }
      final ranked = cats.where((c) => c.isRank).toList();
      discoverCategories = ranked.isNotEmpty ? ranked : cats;
      final groups = discoverRankGroups;
      if (groups.isNotEmpty) discoverRankGroup = groups.first;
      final firstSub = discoverVisibleRankSubs.firstOrNull;
      if (firstSub != null) {
        await selectDiscoverRankCategory(firstSub.id);
      }
    } catch (e) {
      showToast('加载榜单失败：$e');
    } finally {
      loadingDiscoverRank = false;
      notifyListeners();
    }
  }

  Future<void> selectDiscoverRankGroup(String group) async {
    discoverRankGroup = group;
    final first = discoverVisibleRankSubs.firstOrNull;
    notifyListeners();
    if (first != null) await selectDiscoverRankCategory(first.id);
  }

  Future<void> selectDiscoverRankCategory(
    String catId, {
    bool loadMore = false,
  }) async {
    if (core == null || discoverPluginId == null) return;
    if (loadMore && (!discoverRankHasMore || loadingDiscoverRank)) return;
    if (!loadMore) {
      discoverRankCatId = catId;
      discoverRankPage = 1;
      discoverRankOffset = 0;
      discoverRankSessionId = null;
      discoverRankItems = [];
    }
    loadingDiscoverRank = true;
    notifyListeners();
    try {
      final page = loadMore ? discoverRankPage + 1 : 1;
      final res = await core!.invoke('plugin.category', {
        'pluginId': discoverPluginId,
        'categoryId': catId,
        'page': page,
        'offset': loadMore ? discoverRankOffset : 0,
        if (loadMore &&
            discoverRankSessionId != null &&
            discoverRankSessionId!.isNotEmpty)
          'sessionId': discoverRankSessionId,
        if (loadMore)
          'seenIds': discoverRankItems.map((e) => e.id).take(200).toList(),
      }) as Map<String, dynamic>;
      final fetched = ((res['items'] as List?) ?? const [])
          .map((e) => MediaItem.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
      if (loadMore) {
        final seen = discoverRankItems.map((e) => e.id).toSet();
        final fresh = fetched.where((e) => !seen.contains(e.id)).toList();
        discoverRankItems = [...discoverRankItems, ...fresh];
        discoverRankHasMore = res['hasMore'] == true && fresh.isNotEmpty;
      } else {
        discoverRankItems = fetched;
        discoverRankHasMore = res['hasMore'] == true && fetched.isNotEmpty;
      }
      discoverRankPage = page;
      discoverRankOffset =
          (res['nextOffset'] as num?)?.toInt() ??
          (discoverRankOffset + fetched.length);
      final ns = res['sessionId']?.toString();
      if (ns != null && ns.isNotEmpty) discoverRankSessionId = ns;
    } catch (e) {
      showToast('加载榜单失败：$e');
    } finally {
      loadingDiscoverRank = false;
      notifyListeners();
    }
  }

  Future<void> selectFilterPlugin(String pid) async {
    if (core == null && discoverFilterInvoker == null) return;
    filterPluginId = pid;
    selectedFilters = {};
    filterRows = [];
    filterItems = [];
    loadingFilter = true;
    notifyListeners();
    await _loadFilterPanelAndQuery(genre: '');
  }

  Future<void> selectFilterOption(String rowType, String optionId) async {
    // The current rows describe the previous panel while a genre/reset panel
    // request is in flight. Ignore taps from those stale rows.
    if (_loadingFilterPanel) return;
    selectedFilters = updateFilterSelection(
      current: selectedFilters,
      rows: filterRows,
      rowType: rowType,
      optionId: optionId,
    );
    if (rowType == 'genre') {
      // Genre changes reload dependent rows and discard every other dimension.
      final kept = selectedFilters['genre']?.firstOrNull ?? '';
      await _loadFilterPanelAndQuery(genre: kept);
      return;
    }
    await queryFilteredItems(loadMore: false);
  }

  int get selectedFilterValueCount =>
      selectedFilters.values.fold(0, (count, values) => count + values.length);

  List<String> get selectedFilterIds =>
      AppControllerDiscoverExt.flattenFilterIds(selectedFilters);

  static List<String> flattenFilterIds(Map<String, Set<String>> selections) =>
      selections.values
          .expand((values) => values)
          .where((id) => id.isNotEmpty)
          .toSet()
          .toList()
        ..sort();

  Future<void> resetAllFilters() async {
    selectedFilters = resetFilterSelection();
    await _loadFilterPanelAndQuery(genre: '');
  }

  Future<void> _loadFilterPanelAndQuery({required String genre}) async {
    if ((core == null && discoverFilterInvoker == null) ||
        filterPluginId == null) {
      return;
    }
    final panelGen = ++_filterPanelGen;
    ++_filterGen;
    final pid = filterPluginId!;
    _loadingFilterPanel = true;
    filterOffset = 0;
    filterSessionId = null;
    filterHasMore = false;
    filterRows = [];
    filterItems = [];
    loadingFilter = true;
    notifyListeners();
    try {
      final res = await _invokeFilter('plugin.filter_panel', {
        'pluginId': pid,
        'genre': genre,
      }) as Map<String, dynamic>;
      if (panelGen != _filterPanelGen || pid != filterPluginId) return;
      filterRows = ((res['rows'] as List?) ?? const []).map((e) {
        final json = Map<String, dynamic>.from(e as Map);
        json['selectType'] = filterSelectType(json['selectType']);
        return FilterRow.fromJson(json);
      }).toList();
      final validOptions = {
        for (final row in filterRows)
          row.type: row.items.map((option) => option.id).toSet(),
      };
      selectedFilters = {
        for (final entry in selectedFilters.entries)
          if (validOptions.containsKey(entry.key))
            entry.key: entry.value
                .where(
                  (optionId) => validOptions[entry.key]!.contains(optionId),
                )
                .toSet(),
      }..removeWhere((_, values) => values.isEmpty);
    } catch (e) {
      if (panelGen != _filterPanelGen || pid != filterPluginId) return;
      showToast('加载筛选条件失败：$e');
    }
    if (panelGen != _filterPanelGen || pid != filterPluginId) return;
    _loadingFilterPanel = false;
    await queryFilteredItems(loadMore: false);
  }

  Future<void> queryFilteredItems({required bool loadMore}) async {
    if ((core == null && discoverFilterInvoker == null) ||
        filterPluginId == null) {
      return;
    }
    if (loadMore && (!filterHasMore || loadingFilter)) return;
    final gen = ++_filterGen;
    final pid = filterPluginId!;
    final filters = selectedFilterIds;
    final offset = loadMore ? filterOffset : 0;
    final sessionId = loadMore ? filterSessionId : null;
    final seenIds = loadMore
        ? filterItems.map((e) => e.id).take(200).toList()
        : <String>[];
    if (!loadMore) {
      filterOffset = 0;
      filterSessionId = null;
      filterHasMore = false;
      filterItems = [];
    }
    loadingFilter = true;
    notifyListeners();
    try {
      final res = await _invokeFilter('plugin.category', {
        'pluginId': pid,
        'categoryId': '__filter',
        'page': (offset ~/ 12) + 1,
        'filters': filters,
        'offset': offset,
        'sessionId': sessionId ?? '',
        'seenIds': seenIds,
      }) as Map<String, dynamic>;
      if (gen != _filterGen || pid != filterPluginId) return;
      final fetched = ((res['items'] as List?) ?? const [])
          .map((e) => MediaItem.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList();
      if (loadMore) {
        final seen = filterItems.map((e) => e.id).toSet();
        filterItems = [
          ...filterItems,
          ...fetched.where((e) => !seen.contains(e.id)),
        ];
      } else {
        filterItems = fetched;
      }
      filterOffset =
          (res['nextOffset'] as num?)?.toInt() ?? (offset + fetched.length);
      filterSessionId = res['sessionId']?.toString();
      filterHasMore = res['hasMore'] == true && fetched.isNotEmpty;
    } catch (e) {
      if (gen == _filterGen && pid == filterPluginId) {
        showToast('筛选加载失败：$e');
      }
    } finally {
      if (gen == _filterGen && pid == filterPluginId) {
        loadingFilter = _loadingFilterPanel;
        notifyListeners();
      }
    }
  }

  Future<dynamic> _invokeFilter(String method, Map<String, dynamic> params) {
    final invoker = discoverFilterInvoker;
    if (invoker != null) return invoker(method, params);
    return core!.invoke(method, params);
  }

  Future<void> selectActorRankPlugin(String pid) async {
    _actorRankGen++;
    actorRankPluginId = pid;
    rankedActors = [];
    actorRankOffset = 0;
    actorRankSessionId = '';
    actorRankHasMore = true;
    loadingActorRank = false;
    await loadMoreActorRank();
  }

  void setActorGenderFilter(String gender) {
    actorGenderFilter = gender;
    notifyListeners();
  }

  List<RankedActorItem> get filteredRankedActors => actorGenderFilter == 'all'
      ? rankedActors
      : rankedActors.where((a) => a.gender == actorGenderFilter).toList();

  Future<void> loadMoreActorRank() async {
    if (core == null || actorRankPluginId == null) return;
    if (loadingActorRank || !actorRankHasMore) return;
    final gen = _actorRankGen;
    final pid = actorRankPluginId!;
    loadingActorRank = true;
    notifyListeners();
    try {
      final res = await core!.invoke('plugin.people_rank', {
        'pluginId': pid,
        'offset': actorRankOffset,
        'sessionId': actorRankSessionId,
        'limit': 20,
        'startRank': rankedActors.length,
      }) as Map<String, dynamic>;
      if (gen != _actorRankGen || pid != actorRankPluginId) return;
      final fetched = ((res['actors'] as List?) ?? const [])
          .map(
            (e) =>
                RankedActorItem.fromJson(Map<String, dynamic>.from(e as Map)),
          )
          .toList();
      final seen = rankedActors.map((a) => a.id).toSet();
      rankedActors = [
        ...rankedActors,
        ...fetched.where((a) => !seen.contains(a.id)),
      ];
      final rd = (res['rankDate'] ?? '').toString();
      if (rd.isNotEmpty) actorRankDate = rd;
      actorRankOffset =
          (res['nextOffset'] as num?)?.toInt() ??
          (actorRankOffset + fetched.length);
      actorRankSessionId = (res['sessionId'] ?? actorRankSessionId).toString();
      actorRankHasMore =
          res['hasMore'] == true &&
          fetched.isNotEmpty &&
          rankedActors.length < 200;
    } catch (e) {
      if (gen == _actorRankGen) {
        showToast('加载剧星榜失败：$e');
      }
    } finally {
      if (gen == _actorRankGen) {
        loadingActorRank = false;
        notifyListeners();
      }
    }
  }
}
