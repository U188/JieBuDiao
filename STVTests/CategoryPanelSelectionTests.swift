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
