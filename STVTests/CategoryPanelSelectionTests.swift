import XCTest
@testable import STV

final class CategoryPanelSelectionTests: XCTestCase {
    private let token = FilterPanelSelectionToken(generation: 7, pluginID: "plugin-a")
    private let panel = HGPanel(rows: [
        HGFilterRow(type: "year", name: "年份", selectType: nil,
                    items: [HGFilterOption(id: "2026", name: "2026")]),
        HGFilterRow(type: "region", name: "地区", selectType: 1,
                    items: [HGFilterOption(id: "cn", name: "中国"), HGFilterOption(id: "us", name: "美国")])
    ])

    func testRetainedSetterIsRejectedImmediatelyAfterInvalidationAndAfterPanelReturns() {
        XCTAssertFalse(allows(generation: 8, panel: nil))
        XCTAssertFalse(allows(generation: 8, panel: panel))
        XCTAssertFalse(allows(generation: 9, panel: panel), "returning to the same genre cannot revive an old setter")
    }

    func testPanelResponseRequiresMatchingGenerationPluginAndGenre() {
        XCTAssertTrue(matches())
        XCTAssertFalse(matches(generation: 8))
        XCTAssertFalse(matches(pluginID: "plugin-b"))
        XCTAssertFalse(matches(requestedGenre: "drama", currentGenre: "movie"))
    }

    func testSetterRequiresSamePluginAndVisibleRow() {
        XCTAssertFalse(allows(pluginID: "plugin-b", panel: panel))
        XCTAssertFalse(allows(panel: nil))
        XCTAssertFalse(allows(panel: HGPanel(rows: [])))
        XCTAssertTrue(allows(panel: panel))
    }

    func testSetterRejectsInvalidOptionsIncludingMixedMultiSelection() {
        XCTAssertTrue(allows(panel: panel, values: [""]))
        XCTAssertTrue(allows(panel: panel, rowType: "region", values: []))
        XCTAssertTrue(allows(panel: panel, rowType: "region", values: ["cn", "us"]))
        XCTAssertFalse(allows(panel: panel, rowType: "region", values: ["cn", "removed"]))
        XCTAssertFalse(allows(panel: panel, values: ["2025"]))
    }

    func testRefreshedPanelPrunesMissingRowsAndOptions() {
        let selection = ["year": ["2025", "2026"], "region": ["cn", "removed", "us"], "gone": ["old"]]
        XCTAssertEqual(FilterPanelSelectionGuard.pruned(selection, for: panel),
                       ["year": ["2026"], "region": ["cn", "us"]])
    }

    func testGenreIsPreservedWhenRefreshOmitsGenreRowOrOption() {
        let panelWithoutGenre = HGPanel(rows: [panel.rows[0]])
        XCTAssertEqual(FilterPanelSelectionGuard.pruned(["genre": ["drama"], "year": ["2026"]],
                                                        for: panelWithoutGenre, preservingGenre: "drama"),
                       ["genre": ["drama"], "year": ["2026"]])

        let panelWithDifferentGenre = HGPanel(rows: [
            HGFilterRow(type: "genre", name: "剧种", selectType: 2,
                        items: [HGFilterOption(id: "movie", name: "电影")]),
        ])
        XCTAssertEqual(FilterPanelSelectionGuard.pruned(["genre": ["drama"]],
                                                        for: panelWithDifferentGenre, preservingGenre: "drama"),
                       ["genre": ["drama"]])
    }

    func testSummaryKeepsScopedGenreNameAndOrderWhenGenreRowIsMissing() {
        let selection = FilterPanelSelectionGuard.pruned(
            ["genre": ["drama"], "year": ["2026", "removed"], "region": ["us", "cn"], "gone": ["old"]],
            for: panel, preservingGenre: "drama")
        let names = FilterPanelSelectionGuard.names(selection, for: panel,
                                                   cachedNames: ["genre": ["drama": "短剧"], "gone": ["old": "旧值"]])
        let picks = FilterPanelSelectionGuard.picks(selection, names: names, for: panel)

        XCTAssertEqual(picks.map(\.id), ["genre:drama", "year:2026", "region:us", "region:cn"])
        XCTAssertEqual(picks.map(\.name), ["短剧", "2026", "美国", "中国"])
        XCTAssertEqual(picks.first?.type, "genre")
        XCTAssertEqual(picks.first?.valueID, "drama", "the summary retains the identity needed to remove the genre")
        XCTAssertNil(names["gone"])
    }

    func testSummaryKeepsGenrePositionAndCachedNameWhenOptionIsMissing() {
        let fresh = HGPanel(rows: [panel.rows[0],
            HGFilterRow(type: "genre", name: "剧种", selectType: 2,
                        items: [HGFilterOption(id: "movie", name: "电影")])
        ])
        let selection = FilterPanelSelectionGuard.pruned(["genre": ["drama"], "year": ["2026"]],
                                                        for: fresh, preservingGenre: "drama")
        let names = FilterPanelSelectionGuard.names(selection, for: fresh, cachedNames: ["genre": ["drama": "短剧"]])
        let picks = FilterPanelSelectionGuard.picks(selection, names: names, for: fresh)
        XCTAssertEqual(picks.map(\.id), ["year:2026", "genre:drama"])
        XCTAssertEqual(picks.map(\.name), ["2026", "短剧"])
    }

    func testSummaryUsesGenreIDWithoutCachedNameAndKeepsRowIdentity() {
        let selection = ["genre": ["2026"], "year": ["2026"]]
        let names = FilterPanelSelectionGuard.names(selection, for: panel, cachedNames: [:])
        XCTAssertEqual(names["genre"]?["2026"], "2026")
        let picks = FilterPanelSelectionGuard.picks(selection, names: names, for: panel)
        XCTAssertEqual(picks.map(\.id), ["genre:2026", "year:2026"])
        XCTAssertEqual(picks.map(\.name), ["2026", "2026"])
    }

    func testSummaryFallsBackFromEmptyPanelNameToCachedNameThenGenreID() {
        let fresh = HGPanel(rows: [
            HGFilterRow(type: "genre", name: "剧种", selectType: 2,
                        items: [HGFilterOption(id: "drama", name: "")]),
        ])
        let names = FilterPanelSelectionGuard.names(["genre": ["drama", "movie"]], for: fresh,
                                                   cachedNames: ["genre": ["drama": "短剧"]])
        let picks = FilterPanelSelectionGuard.picks(["genre": ["drama", "movie"]], names: names, for: fresh)
        XCTAssertEqual(picks.map(\.name), ["短剧", "movie"])
        XCTAssertEqual(picks.map(\.id), ["genre:drama", "genre:movie"])
    }

    func testSummaryPrefersCurrentPanelLabelOverCachedName() {
        let fresh = HGPanel(rows: [
            HGFilterRow(type: "genre", name: "剧种", selectType: 2,
                        items: [HGFilterOption(id: "drama", name: "新短剧")]),
        ])
        let selection = ["genre": ["drama"]]
        let cachedNames = ["genre": ["drama": "旧短剧"]]
        let names = FilterPanelSelectionGuard.names(selection, for: fresh, cachedNames: cachedNames)
        XCTAssertEqual(names["genre"]?["drama"], "新短剧")
        XCTAssertEqual(FilterPanelSelectionGuard.picks(selection, names: cachedNames, for: fresh).first?.name, "新短剧")
    }

    func testHiddenPreservedGenreKeepsResetEnabledAndCanBeRemoved() {
        let panelWithoutGenre = HGPanel(rows: [panel.rows[0]])
        let selected = FilterPanelSelectionGuard.pruned(["genre": ["drama"]], for: panelWithoutGenre,
                                                       preservingGenre: "drama")
        let picks = FilterPanelSelectionGuard.picks(selected, names: [:], for: panelWithoutGenre)

        XCTAssertTrue(FilterPanelSelectionGuard.hasSelection(selected))
        XCTAssertFalse(picks.isEmpty, "the hidden genre remains visible as a removable summary pick")
        XCTAssertEqual(picks.first?.type, "genre")
        XCTAssertEqual(picks.first?.valueID, "drama")
        XCTAssertFalse(FilterPanelSelectionGuard.hasSelection([:]))
        XCTAssertFalse(FilterPanelSelectionGuard.hasSelection(["genre": []]))
        XCTAssertFalse(FilterPanelSelectionGuard.hasSelection(["genre": [""]]))
    }

    func testResetAvailabilityDoesNotDependOnVisibleSummaryPicks() {
        let selection = ["hidden": ["retained"]]
        XCTAssertTrue(FilterPanelSelectionGuard.picks(selection, names: [:], for: panel).isEmpty)
        XCTAssertTrue(FilterPanelSelectionGuard.hasSelection(selection))
    }

    private func allows(generation: Int = 7, pluginID: String = "plugin-a", panel: HGPanel?,
                        rowType: String = "year", values: [String] = ["2026"]) -> Bool {
        FilterPanelSelectionGuard.allows(token: token, currentGeneration: generation, currentPluginID: pluginID,
                                        panel: panel, rowType: rowType, optionIDs: values)
    }

    private func matches(generation: Int = 7, pluginID: String = "plugin-a",
                         requestedGenre: String = "drama", currentGenre: String = "drama") -> Bool {
        FilterPanelSelectionGuard.matches(token: token, currentGeneration: generation, currentPluginID: pluginID,
                                        requestedGenre: requestedGenre, currentGenre: currentGenre)
    }
}
