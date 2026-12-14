import SwiftUI

/// 找剧 (ui-redesign 01–03): underline tabs 榜单 / 筛选找片.
/// 榜单 = segmented 剧种 + tone chips + top-3 posters + ranked list rows.
/// 筛选找片 = one card panel (segmented 剧种, named chip rows, 已选 summary + 重置) that collapses into a sticky glass
/// strip once it scrolls away; 「展开」 springs back to the full panel.
struct CategoryView: View {
    enum Mode: String, CaseIterable { case rank = "榜单", filter = "筛选找片" }
    @ObservedObject private var pluginStore = PluginStore.shared
    @State private var mode: Mode = {
        #if DEBUG
        if ProcessInfo.processInfo.environment["STV_CATEGORY_MODE"] == "filter" { return .filter }
        #endif
        return .rank
    }()
    @State private var selectedRankPluginID: String = ""
    @State private var selectedFilterPluginID: String = ""
    @State private var selectedGroup: String = ""
    @State private var selectedCatID: String = ""
    @State private var panel: HGPanel?
    @State private var panelError: Error?
    @State private var selected: [String: [String]] = [:]
    /// Display names of the selected option per dimension (the panel reloads per 剧种).
    @State private var selectedNames: [String: [String: String]] = [:]
    @StateObject private var pager = Pager()
    @State private var panelGeneration = 0
    @State private var collapsed = false
    @State private var scrolled = false
    @State private var warmingHome = false

    private var videoPlugins: [InstalledPlugin] {
        pluginStore.visiblePlugins.filter { $0.enabled && [.video, .shortdrama].contains($0.manifest.type) }
    }
    /// Rank tab prefers plugins that actually expose `isRank` boards (non-adult & peopleRank-capable first).
    private var rankPlugins: [InstalledPlugin] {
        let withRanks = videoPlugins.filter { $0.cachedCategories.contains(where: \.isRank) }
        if !withRanks.isEmpty {
            return withRanks.sorted { (!$0.manifest.adult && $1.manifest.adult) }
        }
        return videoPlugins.sorted { a, b in
            let sa = (!a.manifest.adult ? 4 : 0) + (PluginRuntime.supportsCapability(a.id, "peopleRank") ? 2 : 0) + (a.manifest.type == .shortdrama ? 1 : 0)
            let sb = (!b.manifest.adult ? 4 : 0) + (PluginRuntime.supportsCapability(b.id, "peopleRank") ? 2 : 0) + (b.manifest.type == .shortdrama ? 1 : 0)
            return sa > sb
        }
    }
    private var filterPlugins: [InstalledPlugin] {
        videoPlugins.filter { PluginRuntime.supportsCapability($0.id, "filterPanel") }
            .sorted { (!$0.manifest.adult && $1.manifest.adult) }
    }
    private var activeRankPlugin: InstalledPlugin? {
        rankPlugins.first { $0.id == selectedRankPluginID } ?? rankPlugins.first
    }
    private var activeFilterPlugin: InstalledPlugin? {
        filterPlugins.first { $0.id == selectedFilterPluginID } ?? filterPlugins.first
    }
    private var activeRankCategories: [PluginCategory] {
        guard let p = activeRankPlugin else { return [] }
        let ranked = p.cachedCategories.filter(\.isRank)
        return ranked.isEmpty ? p.cachedCategories : ranked
    }
    /// Groups derived from explicit `category.group` or `"<组>·<榜>"` names (e.g. "全部·热播", "真人剧·热播").
    private var rankGroups: [String] {
        let cats = activeRankCategories
        let hasExplicitGroup = cats.contains { ($0.group ?? "").isEmpty == false }
        var out: [String] = []
        if hasExplicitGroup {
            for c in cats {
                let g = (c.group ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !g.isEmpty && !out.contains(g) { out.append(g) }
            }
            return out
        }
        for c in cats {
            guard let dot = c.name.firstIndex(of: "·") else { continue }
            let g = String(c.name[..<dot])
            if !g.isEmpty && !out.contains(g) { out.append(g) }
        }
        return out
    }
    private var visibleRankSubs: [PluginCategory] {
        let cats = activeRankCategories
        let groups = rankGroups
        if groups.isEmpty { return cats }
        let g = groups.contains(selectedGroup) ? selectedGroup : groups[0]
        if cats.contains(where: { ($0.group ?? "").isEmpty == false }) {
            return cats.filter { ($0.group ?? "").trimmingCharacters(in: .whitespacesAndNewlines) == g }
        }
        return cats.filter { $0.name.hasPrefix(g + "·") }
    }
    private var activeRankCategory: PluginCategory? {
        visibleRankSubs.first { $0.id == selectedCatID } ?? visibleRankSubs.first
    }
    private func shortRankLabel(_ c: PluginCategory) -> String {
        if !rankGroups.isEmpty, let dot = c.name.firstIndex(of: "·") {
            return String(c.name[c.name.index(after: dot)...])
        }
        return c.name
    }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    HStack(alignment: .center, spacing: 10) {
                        UnderlineTabs(items: Mode.allCases, selection: $mode, label: \.rawValue, idPrefix: "category.mode")
                        Spacer(minLength: 0)
                        let switcherPlugins = mode == .rank ? rankPlugins : filterPlugins
                        let currentPlugin = mode == .rank ? activeRankPlugin : activeFilterPlugin
                        if switcherPlugins.count > 1, let currentPlugin {
                            Menu {
                                ForEach(switcherPlugins) { p in
                                    Button {
                                        if mode == .rank { selectedRankPluginID = p.id } else { switchFilterPlugin(to: p.id) }
                                    } label: {
                                        if p.id == currentPlugin.id {
                                            Label(p.manifest.name, systemImage: "checkmark")
                                        } else {
                                            Text(p.manifest.name)
                                        }
                                    }
                                }
                            } label: {
                                HStack(spacing: 4) {
                                    Text(currentPlugin.manifest.name).dsFont(12, .semibold, relativeTo: .caption).lineLimit(1)
                                    Image(systemName: "chevron.down").font(.system(size: 9, weight: .bold))
                                }
                                .foregroundStyle(STVTheme.secondary)
                                .padding(.horizontal, 10).frame(height: 30)
                                .liquidGlass(Capsule(), interactive: true)
                            }
                        }
                        NavigationLink(value: Route.search) { DSBarLabel(systemName: "magnifyingglass") }
                            .buttonStyle(GlassPress())
                            .accessibilityLabel("搜索")
                    }
                    .padding(.horizontal, 20).padding(.top, 8)
                    .id("category.top")
                    Group {
                        if mode == .rank { rankContent } else { filterContent }
                    }
                    .transition(.opacity)
                }
                .padding(.bottom, 24)
                .compatScrollContent()
            }
            .scrollIndicators(.hidden)
            .compatOnScrolled(threshold: 6) { v in scrolled = v }
            .overlay(alignment: .top) { topFade }
            .overlay(alignment: .top) {
                // The animation is scoped to the strip; on the scroll view it also animated every cell that changed in
                // the same update.
                ZStack(alignment: .top) {
                    if mode == .filter && collapsed {
                        stickyBar { withAnimation(DS.panel) { proxy.scrollTo("category.top", anchor: .top) } }
                            .transition(.move(edge: .top).combined(with: .opacity))
                    }
                }
                .animation(DS.panel, value: collapsed)
            }
        }
        .coordinateSpace(name: "category")
        .dsAmbient(visible: !scrolled)
        .toolbar(.hidden, for: .navigationBar)
        .task(id: pluginStore.revision) {
            await ensureInitialized()
        }
        .compatOnChange(of: mode) {
            collapsed = false
            Task { await ensureInitialized() }
        }
        .compatOnChange(of: selectedRankPluginID) {
            selectedGroup = ""
            selectedCatID = ""
            Task { await warmCategoriesAndReload() }
        }
        .compatOnChange(of: selectedFilterPluginID) {
            Task { await loadPanel(); reload() }
        }
        .compatOnChange(of: selectedGroup) {
            if let first = visibleRankSubs.first { selectedCatID = first.id }
            reload()
        }
        .compatOnChange(of: selectedCatID) { reload() }
    }

    /// `.topfade`: page colour under the status bar, fading out over the content once it scrolls.
    private var topFade: some View {
        Color.clear.frame(height: collapsed && mode == .filter ? 52 : 2)
            .frame(maxWidth: .infinity)
            .background { LiquidEdgeFade(visible: scrolled) }
            .allowsHitTesting(false)
    }

    // MARK: 榜单

    @ViewBuilder private var rankContent: some View {
        let gutter = layout.pagePadding
        if rankPlugins.isEmpty {
            pluginInstallEmpty(
                title: "暂未安装片源插件",
                message: "App 不再内置第三方片源。请前往「我的 → 插件」安装视频或短剧插件后查看榜单。"
            )
        } else {
            let groups = rankGroups
            if !groups.isEmpty {
                SegmentedTabs(
                    items: groups,
                    selection: Binding(get: { groups.contains(selectedGroup) ? selectedGroup : groups[0] }, set: { selectedGroup = $0 }),
                    label: { $0 },
                    idPrefix: "category.genre"
                )
                .padding(.horizontal, gutter).padding(.top, 22)
            }
            let subs = visibleRankSubs
            if !subs.isEmpty {
                ChipRow(
                    items: subs,
                    selection: Binding(get: { activeRankCategory ?? subs[0] }, set: { selectedCatID = $0.id }),
                    label: { shortRankLabel($0) },
                    idPrefix: "category.sub"
                )
                .padding(.top, groups.isEmpty ? 18 : 12)
            }
            if let e = pager.error, pager.items.isEmpty {
                ErrorStateView(error: e) { reload() }.padding(.top, 24)
            } else {
                let items = pager.items
                let topCount = layout.tier == .compact ? 3 : layout.posterCols
                LazyVGrid(columns: cols, spacing: 16) {
                    ForEach(Array(items.prefix(topCount).enumerated()), id: \.element.id) { i, s in
                        PosterCellView(series: s, rank: i + 1)
                    }
                    if items.isEmpty && (pager.isLoading || warmingHome) { skeletonCells(topCount) }
                }
                .padding(.horizontal, gutter).padding(.top, 18)
                let rest = Array(items.dropFirst(topCount))
                if layout.tier == .expanded {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 24, alignment: .top), count: 2), spacing: 0) {
                        ForEach(Array(rest.enumerated()), id: \.element.id) { i, s in
                            VStack(spacing: 0) {
                                if i >= 2 { Hairline() }
                                RankListRow(series: s, rank: i + topCount + 1)
                            }
                            .onAppear { if i + topCount == items.count - 1, pager.hasMore, !pager.isLoading { pager.loadMore() } }
                        }
                    }
                    .padding(.horizontal, gutter).padding(.top, 14)
                    footer
                } else {
                    LazyVStack(spacing: 0) {
                        ForEach(Array(rest.enumerated()), id: \.element.id) { i, s in
                            VStack(spacing: 0) {
                                if i > 0 { Hairline() }
                                RankListRow(series: s, rank: i + topCount + 1)
                            }
                            .onAppear { if i + topCount == items.count - 1, pager.hasMore, !pager.isLoading { pager.loadMore() } }
                        }
                        footer
                    }
                    .padding(.horizontal, gutter).padding(.top, 12)
                }
            }
        }
    }

    // MARK: 筛选找片

    @ViewBuilder private var filterContent: some View {
        if filterPlugins.isEmpty {
            pluginInstallEmpty(
                title: "暂无支持多维筛选的插件",
                message: "安装支持「筛选找片（filterPanel）」能力的插件后即可在此按题材、年份等维度找剧。"
            )
        } else {
            Group {
                if let panel { filterPanel(panel) }
                else if let panelError { ErrorStateView(error: panelError) { Task { await loadPanel(); reload() } } }
                else { ShimmerBlock().frame(height: 230).padding(.horizontal, 16) }
            }
            .padding(.top, 22)
            .compatOnFrame(in: .named("category")) { f in let v = f.maxY < 40
                if v != collapsed { collapsed = v }
            }
            if let e = pager.error, pager.items.isEmpty {
                ErrorStateView(error: e) { reload() }.padding(.top, 24)
            } else if panel != nil {
                let items = pager.items
                LazyVGrid(columns: cols, spacing: 16) {
                    ForEach(Array(items.enumerated()), id: \.element.id) { i, s in
                        PosterCellView(series: s, subtitle: DS.genres(s) ?? DS.heat(s))
                            .onAppear { if i == items.count - 1, pager.hasMore, !pager.isLoading { pager.loadMore() } }
                    }
                    if pager.isLoading { skeletonCells(items.isEmpty ? layout.posterCols * 2 : layout.posterCols) }
                }
                .padding(.horizontal, layout.pagePadding).padding(.top, 16)
                footer
            }
        }
    }

    private func pluginInstallEmpty(title: String, message: String) -> some View {
        VStack(spacing: 16) {
            DSEmptyState(title, systemImage: "puzzlepiece.extension", message: message)
            NavigationLink(value: Route.plugins) {
                PillButtonLabel(title: "前往插件管理")
            }
            .buttonStyle(PressScale())
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 56)
    }

    private func filterPanel(_ p: HGPanel) -> some View {
        let genreRow = p.rows.first { $0.type == "genre" }
        return VStack(alignment: .leading, spacing: 0) {
            if let genreRow {
                let options = [HGFilterOption(id: "", name: "全部")] + genreRow.items
                SegmentedTabs(items: options, selection: binding(genreRow, options), label: \.name, idPrefix: "filter.genre")
                    .padding(.trailing, 14).padding(.bottom, 8)
            }
            ForEach(p.rows.filter { $0.type != "genre" }) { row in
                let options = [HGFilterOption(id: "", name: "全部")] + row.items
                HStack(spacing: 6) {
                    Text(row.name).font(.system(size: 13)).foregroundStyle(STVTheme.tertiary).lineLimit(1)
                        .frame(minWidth: 36, alignment: .leading).fixedSize()
                    if row.selectType == 1 {
                        FilterMultiOptionRow(options: options, selection: multiBinding(row), idPrefix: "filter.\(row.type)")
                    } else if row.prefersDropdown {
                        FilterDropdownPicker(rowName: row.name, options: options, selection: binding(row, options), idPrefix: "filter.\(row.type)")
                            .padding(.trailing, 14)
                    } else {
                        ChipRow(items: options, selection: binding(row, options), label: \.name, neutral: { $0.id.isEmpty }, leading: 0,
                                idPrefix: "filter.\(row.type)")
                    }
                }
                .frame(height: 44)
            }
            summary(p)
        }
        .padding(.top, 14).padding(.leading, 14)
        .dsCard(20)
        .padding(.horizontal, 16)
    }

    private func picks(_ p: HGPanel) -> [FilterPanelSelectionGuard.Pick] {
        FilterPanelSelectionGuard.picks(selected, names: selectedNames, for: p)
    }

    private func summary(_ p: HGPanel) -> some View {
        let list = picks(p)
        return HStack(spacing: 7) {
            Text("已选").font(.system(size: 13)).foregroundStyle(STVTheme.tertiary)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 7) {
                    if list.isEmpty {
                        Text("全部剧集").font(.system(size: 13)).foregroundStyle(STVTheme.tertiary)
                    }
                    ForEach(list) { pk in
                        Button { remove(pk.type, valueID: pk.valueID) } label: {
                            HStack(spacing: 3) {
                                Text(pk.name).font(.system(size: 12)).foregroundStyle(STVTheme.text)
                                Image(systemName: "xmark").font(.system(size: 8, weight: .bold)).foregroundStyle(STVTheme.tertiary)
                            }
                            .padding(.leading, 9).padding(.trailing, 6).frame(height: 24)
                            .background(Capsule().fill(STVTheme.glass))
                        }
                        .buttonStyle(PressScale())
                        .transition(.scale(scale: 0.8).combined(with: .opacity))
                        .accessibilityIdentifier("filter.pick.\(pk.name)")
                    }
                }
                .animation(DS.select, value: list)
            }
            .compatScrollBounceBasedOnSize(axes: .horizontal)
            Button { resetAll() } label: {
                HStack(spacing: 4) {
                    Image(systemName: "arrow.counterclockwise").font(.system(size: 12, weight: .semibold))
                    Text("重置").font(.system(size: 13, weight: .semibold))
                }
                .foregroundStyle(STVTheme.accent)
                .frame(height: 44).contentShape(Rectangle())
            }
            .buttonStyle(PressScale())
            .opacity(FilterPanelSelectionGuard.hasSelection(selected) ? 1 : 0.4)
            .disabled(!FilterPanelSelectionGuard.hasSelection(selected))
            .accessibilityIdentifier("filter.reset")
        }
        .padding(.trailing, 14)
        .frame(height: 48)
        .overlay(alignment: .top) { Hairline() }
        .padding(.top, 6)
    }

    private func stickyBar(expand: @escaping () -> Void) -> some View {
        let list = panel.map(picks) ?? []
        return HStack(spacing: 8) {
            Image(systemName: "line.3.horizontal.decrease").font(.system(size: 15, weight: .semibold)).foregroundStyle(STVTheme.accent).accessibilityHidden(true)
            Text(list.isEmpty ? "全部剧集" : list.map(\.name).joined(separator: " · "))
                .font(.system(size: 15, weight: .semibold)).foregroundStyle(STVTheme.text).lineLimit(1)
            if !list.isEmpty {
                Text("\(list.count)").font(.system(size: 11, weight: .bold)).foregroundStyle(STVTheme.onAccent)
                    .padding(.horizontal, 5).frame(minWidth: 18, minHeight: 18)
                    .background(Capsule().fill(STVTheme.accent))
            }
            Spacer(minLength: 0)
            Button(action: expand) {
                HStack(spacing: 2) {
                    Text("展开").font(.system(size: 13))
                    Image(systemName: "chevron.down").font(.system(size: 10, weight: .semibold))
                }
                .foregroundStyle(STVTheme.secondary)
                .padding(.leading, 12).padding(.trailing, 8).frame(height: 32)
                .background(Capsule().fill(STVTheme.glass))
                .contentShape(Capsule().inset(by: -6))
            }
            .buttonStyle(PressScale())
            .accessibilityIdentifier("filter.expand")
        }
        .padding(.leading, 16).padding(.trailing, 8)
        .frame(height: 48)
        .dsBar(24)
        .padding(.horizontal, 12).padding(.top, 2)
        .accessibilityIdentifier("filter.sticky")
    }

    @ViewBuilder private var footer: some View {
        if !pager.hasMore && !pager.isLoading && !pager.items.isEmpty {
            Text("没有更多了").font(.system(size: 12)).foregroundStyle(STVTheme.tertiary).frame(maxWidth: .infinity).padding(.vertical, 18)
        }
    }

    private func skeletonCells(_ n: Int) -> some View {
        ForEach(0..<n, id: \.self) { _ in
            VStack(alignment: .leading, spacing: 7) {
                ShimmerBlock().aspectRatio(3 / 4, contentMode: .fit)
                ShimmerBlock().frame(height: 12).frame(maxWidth: 80)
            }
        }
    }

    @Environment(\.layoutMetrics) private var layout
    private var cols: [GridItem] { layout.posterGridItems(spacing: 10, alignment: .top) }

    // MARK: Data

    private func binding(_ row: HGFilterRow, _ options: [HGFilterOption]) -> Binding<HGFilterOption> {
        let token = FilterPanelSelectionToken(generation: panelGeneration, pluginID: activeFilterPlugin?.id ?? "")
        return Binding(get: { options.first { $0.id == (selected[row.type]?.first ?? "") } ?? options[0] },
                       set: { option in
            guard FilterPanelSelectionGuard.allows(token: token, currentGeneration: panelGeneration,
                                                   currentPluginID: activeFilterPlugin?.id ?? "", panel: panel,
                                                   rowType: row.type, optionIDs: [option.id]) else { return }
            select(option, dimension: row.type)
        })
    }

    private func multiBinding(_ row: HGFilterRow) -> Binding<[String]> {
        let token = FilterPanelSelectionToken(generation: panelGeneration, pluginID: activeFilterPlugin?.id ?? "")
        return Binding(get: { selected[row.type] ?? [] }, set: { values in
            guard FilterPanelSelectionGuard.allows(token: token, currentGeneration: panelGeneration,
                                                   currentPluginID: activeFilterPlugin?.id ?? "", panel: panel,
                                                   rowType: row.type, optionIDs: values) else { return }
            selected[row.type] = values
            selectedNames[row.type] = Dictionary(uniqueKeysWithValues: row.items.filter { values.contains($0.id) }.map { ($0.id, $0.name) })
            reload()
        })
    }

    private func select(_ option: HGFilterOption, dimension: String) {
        if dimension == "genre" {
            invalidatePanelRequest()
            selected = option.id.isEmpty ? [:] : ["genre": [option.id]]
            selectedNames = option.id.isEmpty ? [:] : ["genre": [option.id: option.name]]
            Task { await loadPanel(); reload() }
        } else {
            selected[dimension] = option.id.isEmpty ? nil : [option.id]
            selectedNames[dimension] = option.id.isEmpty ? nil : [option.id: option.name]
            reload()
        }
    }

    private func remove(_ type: String, valueID: String) {
        if type == "genre" { select(HGFilterOption(id: "", name: "全部"), dimension: "genre") }
        else {
            withAnimation(DS.select) {
                selected[type]?.removeAll { $0 == valueID }
                selectedNames[type]?.removeValue(forKey: valueID)
                if selected[type]?.isEmpty == true { selected[type] = nil; selectedNames[type] = nil }
            }
            reload()
        }
    }

    private func resetAll() {
        invalidatePanelRequest()
        withAnimation(DS.select) {
            selected = [:]
            selectedNames = [:]
        }
        Task { await loadPanel(); reload() }
    }

    /// Invalidates in-flight panel responses and callbacks retained by controls in the old panel.
    private func invalidatePanelRequest() {
        panelGeneration += 1
        panel = nil
        panelError = nil
    }

    private func switchFilterPlugin(to pluginID: String) {
        guard selectedFilterPluginID != pluginID else { return }
        invalidatePanelRequest()
        selected = [:]
        selectedNames = [:]
        selectedFilterPluginID = pluginID
    }

    private func ensureInitialized() async {
        if mode == .filter {
            if let fp = activeFilterPlugin, selectedFilterPluginID != fp.id { switchFilterPlugin(to: fp.id) }
            if panel == nil { await loadPanel() }
            if pager.items.isEmpty { reload() }
        } else {
            if let rp = activeRankPlugin, selectedRankPluginID != rp.id { selectedRankPluginID = rp.id }
            await warmCategoriesAndReload()
        }
    }

    private func warmCategoriesAndReload() async {
        guard let p = activeRankPlugin else { return }
        if p.cachedCategories.isEmpty {
            warmingHome = true
            let prov = JSVideoProvider(source: .plugin(p.id))
            _ = try? await prov.list(SiteCategory(id: JSVideoProvider.homeID, title: "推荐", path: JSVideoProvider.homeID), page: 1)
            warmingHome = false
        }
        let groups = rankGroups
        if !groups.isEmpty && !groups.contains(selectedGroup) {
            selectedGroup = groups[0]
        }
        if let first = visibleRankSubs.first, !visibleRankSubs.contains(where: { $0.id == selectedCatID }) {
            selectedCatID = first.id
        }
        reload()
    }

    private func loadPanel() async {
        invalidatePanelRequest()
        guard let p = activeFilterPlugin else { return }
        let generation = panelGeneration, pluginID = p.id, selectedGenre = selected["genre"]?.first ?? ""
        do {
            let fresh = try await JSVideoProvider(source: .plugin(pluginID)).filterPanel(genre: selectedGenre)
            guard FilterPanelSelectionGuard.matches(token: FilterPanelSelectionToken(generation: generation, pluginID: pluginID),
                                                    currentGeneration: panelGeneration, currentPluginID: activeFilterPlugin?.id ?? "",
                                                    requestedGenre: selectedGenre, currentGenre: selected["genre"]?.first ?? "") else { return }
            withAnimation(DS.panel) {
                selected = FilterPanelSelectionGuard.pruned(selected, for: fresh, preservingGenre: selectedGenre)
                selectedNames = FilterPanelSelectionGuard.names(selected, for: fresh, cachedNames: selectedNames)
                panel = fresh
            }
        } catch {
            guard FilterPanelSelectionGuard.matches(token: FilterPanelSelectionToken(generation: generation, pluginID: pluginID),
                                                    currentGeneration: panelGeneration, currentPluginID: activeFilterPlugin?.id ?? "",
                                                    requestedGenre: selectedGenre, currentGenre: selected["genre"]?.first ?? "") else { return }
            panelError = error
        }
    }

    private func reload() {
        if mode == .rank {
            guard let p = activeRankPlugin else { return }
            let prov = JSVideoProvider(source: .plugin(p.id))
            if let cat = activeRankCategory {
                let sc = SiteCategory(id: cat.id, title: cat.name, path: cat.id, isRank: cat.isRank, group: cat.group)
                pager.reset { prev, seen in try await prov.listBoard(sc, prev: prev, seenIds: seen.map(\.seriesId)) }
            } else {
                let homeCat = SiteCategory(id: JSVideoProvider.homeID, title: "推荐", path: JSVideoProvider.homeID)
                pager.reset { prev, _ in try await prov.list(homeCat, page: max(1, prev.nextOffset ?? 1)) }
            }
        } else {
            guard let p = activeFilterPlugin, panel != nil else { return }
            let ids = selected.values.flatMap { $0 }.filter { !$0.isEmpty }.sorted()
            let prov = JSVideoProvider(source: .plugin(p.id))
            pager.reset { prev, seen in
                try await prov.filteredList(filterIds: ids, offset: prev.nextOffset ?? 0, sessionId: prev.sessionId, seenIds: seen.map(\.seriesId))
            }
        }
    }
}

struct FilterPanelSelectionToken: Equatable {
    let generation: Int
    let pluginID: String
}

/// Pure validation for controls retaining a previous panel's binding and selections in a refreshed panel.
enum FilterPanelSelectionGuard {
    struct Pick: Identifiable, Hashable {
        let type: String
        let valueID: String
        let name: String
        var id: String { type + ":" + valueID }
    }

    static func picks(_ selection: [String: [String]], names: [String: [String: String]], for panel: HGPanel) -> [Pick] {
        var order = panel.rows.map(\.type)
        if !order.contains("genre"), selection["genre"]?.contains(where: { !$0.isEmpty }) == true {
            order.insert("genre", at: 0)
        }
        return order.flatMap { type in
            (selection[type] ?? []).compactMap { id in
                guard !id.isEmpty else { return nil }
                let panelName = panel.rows.first { $0.type == type }?.items.first { $0.id == id }?.name ?? ""
                let cachedName = names[type]?[id] ?? ""
                let name = !panelName.isEmpty ? panelName : (!cachedName.isEmpty ? cachedName : id)
                return Pick(type: type, valueID: id, name: name)
            }
        }
    }

    static func hasSelection(_ selection: [String: [String]]) -> Bool {
        selection.values.contains { values in values.contains { !$0.isEmpty } }
    }

    static func names(_ selection: [String: [String]], for panel: HGPanel,
                      cachedNames: [String: [String: String]]) -> [String: [String: String]] {
        var result: [String: [String: String]] = [:]
        for id in selection["genre"] ?? [] where !id.isEmpty {
            let cachedName = cachedNames["genre"]?[id] ?? ""
            result["genre", default: [:]][id] = cachedName.isEmpty ? id : cachedName
        }
        for row in panel.rows {
            for option in row.items where selection[row.type]?.contains(option.id) == true && !option.name.isEmpty {
                result[row.type, default: [:]][option.id] = option.name
            }
        }
        return result
    }

    static func matches(token: FilterPanelSelectionToken, currentGeneration: Int, currentPluginID: String,
                        requestedGenre: String, currentGenre: String) -> Bool {
        token.generation == currentGeneration && token.pluginID == currentPluginID && requestedGenre == currentGenre
    }

    static func allows(token: FilterPanelSelectionToken, currentGeneration: Int, currentPluginID: String,
                       panel: HGPanel?, rowType: String, optionIDs: [String]) -> Bool {
        guard token.generation == currentGeneration, token.pluginID == currentPluginID,
              let row = panel?.rows.first(where: { $0.type == rowType }) else { return false }
        let validIDs = Set(row.items.map(\.id) + [""])
        return optionIDs.allSatisfy { validIDs.contains($0) }
    }

    static func pruned(_ selection: [String: [String]], for panel: HGPanel, preservingGenre genre: String = "") -> [String: [String]] {
        var result: [String: [String]] = [:]
        for row in panel.rows {
            let validIDs = Set(row.items.map(\.id).filter { !$0.isEmpty })
            let values = (selection[row.type] ?? []).filter { validIDs.contains($0) }
            if !values.isEmpty { result[row.type] = row.selectType == 1 ? values : Array(values.prefix(1)) }
        }
        // The requested genre scopes the panel response, even if the plugin omits the genre row
        // or doesn't echo the selected value among that row's options.
        if !genre.isEmpty { result["genre"] = [genre] }
        return result
    }
}

extension HGFilterRow {
    /// Year dimensions carry 15–30+ numeric values that are tedious to swipe horizontally; use a native dropdown menu.
    var prefersDropdown: Bool {
        type == "year" || name.contains("年份") || name.contains("年代")
    }
}

/// A filter row whose `selectType == 1` allows independent option toggles.
struct FilterMultiOptionRow: View {
    let options: [HGFilterOption]
    @Binding var selection: [String]
    var idPrefix: String = "filter.multi"

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(options) { option in
                    let isSelected = option.id.isEmpty ? selection.isEmpty : selection.contains(option.id)
                    Button {
                        DS.tick()
                        withAnimation(DS.select) {
                            if option.id.isEmpty { selection = [] }
                            else {
                                if selection.contains(option.id) { selection.removeAll { $0 == option.id } }
                                else { selection.append(option.id) }
                            }
                        }
                    } label: { Text(option.name) }
                        .buttonStyle(ToneChipStyle(on: isSelected, neutral: option.id.isEmpty))
                        .accessibilityIdentifier("\(idPrefix).\(option.name)")
                        .accessibilityAddTraits(isSelected ? .isSelected : [])
                }
            }
        }
        .compatScrollBounceBasedOnSize(axes: .horizontal)
    }
}

struct FilterDropdownPicker: View {
    let rowName: String
    let options: [HGFilterOption]
    @Binding var selection: HGFilterOption
    var idPrefix: String = "filter.dropdown"

    private func title(for opt: HGFilterOption) -> String {
        opt.id.isEmpty ? "全部\(rowName)" : opt.name
    }

    var body: some View {
        let isAll = selection.id.isEmpty
        HStack(spacing: 6) {
            Menu {
                ForEach(options) { opt in
                    Button {
                        DS.tick()
                        selection = opt
                    } label: {
                        if opt.id == selection.id {
                            Label(title(for: opt), systemImage: "checkmark")
                        } else {
                            Text(title(for: opt))
                        }
                    }
                }
            } label: {
                HStack(spacing: 6) {
                    Text(title(for: selection))
                        .font(.system(size: 13.5, weight: isAll ? .medium : .semibold))
                        .lineLimit(1)
                    Image(systemName: "chevron.up.chevron.down")
                        .font(.system(size: 10.5, weight: .semibold))
                        .opacity(0.75)
                }
                .foregroundStyle(isAll ? STVTheme.text : STVTheme.onAccent)
                .padding(.horizontal, 12)
                .frame(height: 30)
                .background(Capsule().fill(isAll ? STVTheme.glass : STVTheme.accent))
                .contentShape(Capsule())
            }
            .accessibilityIdentifier("\(idPrefix).dropdown")

            if !isAll, let allOpt = options.first {
                Button {
                    DS.tick()
                    selection = allOpt
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 15))
                        .foregroundStyle(STVTheme.tertiary)
                        .frame(width: 26, height: 30)
                        .contentShape(Rectangle())
                }
                .buttonStyle(PressScale())
                .accessibilityLabel("清除\(rowName)")
            }
            Spacer(minLength: 0)
        }
    }
}
