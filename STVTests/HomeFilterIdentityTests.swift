import XCTest
@testable import STV

final class HomeFilterIdentityTests: XCTestCase {
    func testChosenFilterIdentityIncludesRowAndOption() {
        let genre = InlineChosenFilter(rowType: "genre", optionID: "shared", name: "类型")
        let region = InlineChosenFilter(rowType: "region", optionID: "shared", name: "地区")

        XCTAssertNotEqual(genre.id, region.id, "the same option ID in two rows must identify two filter chips")
        XCTAssertEqual(genre.id, InlineChosenFilter(rowType: "genre", optionID: "shared", name: "改名").id)
    }

    func testRemovingGenreClearsDependentFiltersButOtherRowsRemainIndependent() {
        let selection = ["genre": ["drama"], "region": ["cn"], "year": ["2026"]]

        let afterGenreRemoval = InlineChosenFilter(rowType: "genre", optionID: "drama", name: "短剧").removing(from: selection)
        XCTAssertTrue(afterGenreRemoval.isEmpty, "dependent row selections cannot survive a genre change")

        let afterRegionRemoval = InlineChosenFilter(rowType: "region", optionID: "cn", name: "中国").removing(from: selection)
        XCTAssertEqual(afterRegionRemoval, ["genre": ["drama"], "year": ["2026"]])
    }
}
