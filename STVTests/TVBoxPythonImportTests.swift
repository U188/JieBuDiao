import XCTest
@testable import STV

final class TVBoxPythonImportTests: XCTestCase {
    private let fm = FileManager.default

    private func directory() throws -> URL {
        let dir = fm.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        addTeardownBlock { try FileManager.default.removeItem(at: dir) }
        return dir
    }

    private func parse(_ snapshot: PythonImport) throws -> TVBoxConfig {
        let text = String(decoding: snapshot.json, as: UTF8.self)
        guard case .config(let config) = try TVBoxConfig.parse(text, "clan://localhost/" + snapshot.fileName) else {
            throw TVBoxError("Expected a TVBox config")
        }
        return config
    }

    func testVisibleDirectChildrenAndFlatLocalCopies() throws {
        let dir = try directory(), local = try directory()
        let contents = Data("abc".utf8)
        for name in ["Z.py", "a.test.PY", "__INIT__.Py", ".hidden.py", "other.js"] {
            try contents.write(to: dir.appendingPathComponent(name))
        }
        let sub = dir.appendingPathComponent("nested.py", isDirectory: true)
        try fm.createDirectory(at: sub, withIntermediateDirectories: false)
        try contents.write(to: sub.appendingPathComponent("inside.py"))
        let link = dir.appendingPathComponent("link.py")
        try fm.createSymbolicLink(at: link, withDestinationURL: dir.appendingPathComponent("Z.py"))

        let snapshot = try PythonImport.scan(folder: URL(fileURLWithPath: dir.path, isDirectory: true))
        let id = RepoRecord.id("folder:" + dir.standardizedFileURL.absoluteString)
        XCTAssertEqual(snapshot.fileName, "python-\(id).json")
        XCTAssertEqual(snapshot.title, "Python · " + dir.lastPathComponent)
        XCTAssertEqual(try PythonImport.scan(folder: dir).json, snapshot.json)
        let config = try parse(snapshot)
        XCTAssertTrue(config.hasCode)
        XCTAssertEqual(config.sites.map(\.name), ["a.test", "Z"])
        XCTAssertEqual(config.sites.map(\.key), ["a.test.PY", "Z.py"].map { id + "-" + String(Bytes.hex(Bytes.md5($0)).prefix(12)) })
        let copy = "tvbpy-ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.py"
        try snapshot.saveScripts(in: local)
        try snapshot.saveScripts(in: local)
        XCTAssertEqual(try fm.contentsOfDirectory(atPath: local.path), [copy])
        let net = TVBoxNet(local)
        for site in config.sites {
            XCTAssertEqual(site.type, 3)
            XCTAssertEqual(site.kind, .py)
            XCTAssertEqual(site.api, "clan://localhost/" + copy)
            let saved = try XCTUnwrap(net.localFile(site.api))
            XCTAssertEqual(saved.path, local.resolvingSymlinksInPath().appendingPathComponent(copy).path)
            XCTAssertEqual(try Data(contentsOf: saved), contents)
        }
        let target = local.appendingPathComponent(copy), corrupt = Data("xyz".utf8)
        try corrupt.write(to: target)
        XCTAssertThrowsError(try snapshot.saveScripts(in: local))
        XCTAssertEqual(try Data(contentsOf: target), corrupt)
        XCTAssertThrowsError(try PythonImport.scan(file: link))
    }

    func testSameFilenameInDifferentFoldersHasDistinctSiteKeys() throws {
        let first = try directory(), second = try directory()
        for dir in [first, second] {
            try Data("abc".utf8).write(to: dir.appendingPathComponent("Demo.py"))
        }
        let a = try XCTUnwrap(parse(PythonImport.scan(folder: first)).sites.first)
        let b = try XCTUnwrap(parse(PythonImport.scan(folder: second)).sites.first)
        XCTAssertEqual(a.api, b.api)
        XCTAssertNotEqual(a.key, b.key)
    }

    func testRequiresOneReadableNonemptyScriptOrFolder() throws {
        let dir = try directory(), script = dir.appendingPathComponent("one.py")
        XCTAssertThrowsError(try PythonImport.scan())
        XCTAssertThrowsError(try PythonImport.scan(folder: dir, file: script))
        XCTAssertThrowsError(try PythonImport.scan(folder: dir))
        XCTAssertThrowsError(try PythonImport.scan(file: script))
        XCTAssertThrowsError(try PythonImport.scan(folder: URL(string: "https://example.invalid/scripts")!))
        for name in ["__init__.py", ".hidden.py", "other.txt"] {
            let ignored = dir.appendingPathComponent(name)
            try Data([1]).write(to: ignored)
            XCTAssertThrowsError(try PythonImport.scan(file: ignored))
        }
        try Data().write(to: script)
        XCTAssertThrowsError(try PythonImport.scan(file: script)) { XCTAssertTrue($0.localizedDescription.contains("为空")) }
        XCTAssertThrowsError(try PythonImport.scan(folder: dir))
    }

    func testWhitespaceNamesHaveDistinctKeys() throws {
        let dir = try directory()
        for name in ["a.py", " a.py"] { try Data([1]).write(to: dir.appendingPathComponent(name)) }
        let config = try parse(PythonImport.scan(folder: dir))
        XCTAssertEqual(config.sites.count, 2)
        XCTAssertNotEqual(config.sites[0].key, config.sites[1].key)
    }

    func testScriptCountLimit() throws {
        let dir = try directory()
        for i in 0..<100 { try Data([1]).write(to: dir.appendingPathComponent("\(i).py")) }
        XCTAssertEqual(try parse(PythonImport.scan(folder: dir)).sites.count, 100)
        try Data([1]).write(to: dir.appendingPathComponent("extra.py"))
        XCTAssertThrowsError(try PythonImport.scan(folder: dir)) { XCTAssertTrue($0.localizedDescription.contains("100")) }
    }

    func testDirectChildLimitIncludesNonPythonEntries() throws {
        let dir = try directory()
        for i in 0...10_000 {
            try Data().write(to: dir.appendingPathComponent("\(i).txt"))
        }
        XCTAssertThrowsError(try PythonImport.scan(folder: dir)) { XCTAssertTrue($0.localizedDescription.contains("10000")) }
    }

    func testFileAndAggregateLimitsCountEvenIdenticalContents() throws {
        let dir = try directory(), extra = dir.appendingPathComponent("extra.py")
        let full = Data(repeating: 65, count: 4 << 20)
        try (full + Data([1])).write(to: extra)
        XCTAssertThrowsError(try PythonImport.scan(file: extra)) { XCTAssertTrue($0.localizedDescription.contains("4 MiB")) }
        try fm.removeItem(at: extra)
        for i in 0..<3 { try full.write(to: dir.appendingPathComponent("\(i).py")) }
        XCTAssertEqual(try parse(PythonImport.scan(folder: dir)).sites.count, 3)
        try Data([1]).write(to: extra)
        XCTAssertThrowsError(try PythonImport.scan(folder: dir)) { XCTAssertTrue($0.localizedDescription.contains("12 MiB")) }
    }

    @MainActor func testStableSingleFileReimportAndTrust() async throws {
        let store = TVBoxStore.shared
        await store.ready()
        let previous = store.activeRepo?.id
        let dir = try directory(), source = dir.appendingPathComponent("Demo.PY")
        let original = Data(UUID().uuidString.utf8), changed = Data(UUID().uuidString.utf8)
        let local = TVBoxStore.backupRoot.appendingPathComponent("local", isDirectory: true)
        let net = TVBoxNet(local)
        try original.write(to: source)
        guard case .imported(let first) = try await store.importPython(file: source) else { return XCTFail("expected config") }
        defer {
            store.remove(first.id)
            if let previous { store.select(previous) }
            for bytes in [original, changed] {
                try? fm.removeItem(at: local.appendingPathComponent("tvbpy-\(Bytes.hex(Bytes.sha256(Array(bytes)))).py"))
            }
        }
        let id = RepoRecord.id("file:" + source.standardizedFileURL.absoluteString)
        XCTAssertEqual(first.record.url, "clan://localhost/python-\(id).json")
        XCTAssertEqual(first.name, "Python · Demo.PY")
        XCTAssertTrue(first.needsTrust)
        let site = try XCTUnwrap(first.sites.first)
        XCTAssertEqual(site.site.key, id + "-" + RepoRecord.id("Demo.PY"))
        store.setTrust(first.id, .trusted)
        guard case .imported(let same) = try await store.importPython(file: source) else { return XCTFail("expected config") }
        XCTAssertEqual(first.id, same.id)
        XCTAssertTrue(same.trusted)
        XCTAssertEqual(try Data(contentsOf: source), original)

        try changed.write(to: source)
        guard case .imported(let next) = try await store.importPython(file: source) else { return XCTFail("expected config") }
        XCTAssertEqual(first.id, next.id)
        XCTAssertTrue(next.needsTrust)
        let updated = try XCTUnwrap(next.sites.first)
        XCTAssertEqual(updated.uid, site.uid)
        XCTAssertNotEqual(updated.site.api, site.site.api)
        XCTAssertEqual(try net.local(site.site.api), original)
        XCTAssertEqual(try net.local(updated.site.api), changed)
        XCTAssertEqual(try Data(contentsOf: source), changed)
    }

    @MainActor func testOnlyGeneratedAttachmentNamesAreReserved() async throws {
        let store = TVBoxStore.shared
        let hex = String(repeating: "a", count: 64)
        let reserved = "tvbpy-\(hex).py"
        for name in [reserved, reserved.uppercased()] {
            do {
                _ = try await store.importLocal(Data([1]), fileName: name)
                XCTFail("accepted reserved attachment")
            } catch { XCTAssertTrue(error.localizedDescription.contains("保留")) }
        }
        for name in ["x" + reserved, "tvbpy-\(hex.dropLast()).py", "tvbpy-\(hex)a.py", "tvbpy-\(hex.dropLast())g.py", "tvbpy-\(hex).js"] {
            XCTAssertFalse(PythonImport.isReserved(name))
        }
        let ordinary = "tvbpy-\(UUID().uuidString).py"
        guard case .attachment(let saved) = try await store.importLocal(Data([1]), fileName: ordinary) else { return XCTFail("expected attachment") }
        XCTAssertEqual(saved, ordinary)
        try fm.removeItem(at: TVBoxStore.backupRoot.appendingPathComponent("local").appendingPathComponent(saved))
    }

    func testGeneratedScriptExtractionRequiresExactLocalURLAndRecursesJSON() throws {
        let name = "tvbpy-" + String(repeating: "a", count: 64) + ".py"
        let nested = """{"outer":["{\\"api\\":\\"clan://localhost/\(name)\\"}","clan://localhost/\(name)"]}"""
        let parsed = try LenientJson.parse(nested)
        XCTAssertEqual(TVBoxStore.pythonFiles(in: parsed), [name])

        for invalid in [
            "https://localhost/\(name)",
            "clan://localhost.evil/\(name)",
            "clan://localhost/../\(name)",
            "clan://localhost/\(name)?download=1",
            "clan://localhost/tvbpy-" + String(repeating: "g", count: 64) + ".py",
            "clan://localhost/tvbpy-" + String(repeating: "a", count: 63) + ".py",
        ] {
            XCTAssertTrue(TVBoxStore.pythonFiles(in: invalid).isEmpty, invalid)
        }

        let wrappedUrl = "prefix clan://localhost/\(name)"
        XCTAssertTrue(TVBoxStore.pythonFiles(in: wrappedUrl).isEmpty)
    }

    func testBackupPairsPythonURLWithRepoIDAndDeduplicatesScripts() throws {
        let sourceID = String(repeating: "a", count: 12)
        let url = "clan://localhost/python-\(sourceID).json"
        let repoID = RepoRecord.id(url)
        let script = "tvbpy-\(String(repeating: "b", count: 64)).py"
        XCTAssertEqual(
            try AppBackup.pythonRequiredPaths(repoID: repoID, url: url, scripts: [script, script]),
            Set(["local/python-\(sourceID).json", "repos/\(repoID).json", "local/\(script)"])
        )
        XCTAssertThrowsError(try AppBackup.pythonRequiredPaths(repoID: repoID, url: "clan://localhost/python-\(String(repeating: "c", count: 12)).json", scripts: []))
        for invalidURL in [
            "clan://localhost/python-\(sourceID).json/extra",
            "clan://localhost/python-\(sourceID).json?download=1",
            "clan://localhost.evil/python-\(sourceID).json",
            "clan://localhost/python-\(sourceID.uppercased()).json",
        ] {
            XCTAssertThrowsError(try AppBackup.pythonRequiredPaths(repoID: RepoRecord.id(invalidURL), url: invalidURL, scripts: []), invalidURL)
        }
    }

    func testBackupPythonRepoWithMissingOrInvalidIDFailsExplicitly() {
        let url = "clan://localhost/python-\(String(repeating: "a", count: 12)).json"
        for repo in [
            ["url": url],
            ["url": url, "id": 42],
            ["url": url, "id": "../unsafe"],
            ["url": url, "id": String(repeating: "b", count: 12)],
        ] as [[String: Any]] {
            XCTAssertThrowsError(try AppBackup.pythonRequiredPaths(in: [repo]), "\(repo)") { error in
                XCTAssertTrue(error.localizedDescription.contains("Python 配置备份失败"), error.localizedDescription)
            }
        }
    }

    func testBackupPythonBudgetRejectsSingleAndAggregateOverflow() {
        XCTAssertThrowsError(try AppBackup.validatePythonBudget(currentBytes: 0, requiredSizes: [(4 << 20) + 1]))
        XCTAssertThrowsError(try AppBackup.validatePythonBudget(currentBytes: 23 << 20, requiredSizes: [1 << 20, 1]))
    }

    func testBackupCollectorIncludesEveryRequiredFileAndFailsOnMissingFile() throws {
        let root = try directory()
        let first = Data("config".utf8), second = Data("script".utf8)
        try fm.createDirectory(at: root.appendingPathComponent("local"), withIntermediateDirectories: true)
        try fm.createDirectory(at: root.appendingPathComponent("repos"), withIntermediateDirectories: true)
        try first.write(to: root.appendingPathComponent("local/python-a.json"))
        try second.write(to: root.appendingPathComponent("repos/a.json"))
        let paths: Set<String> = ["local/python-a.json", "repos/a.json"]
        XCTAssertEqual(try AppBackup.collectPythonFiles(root: root, paths: paths, currentBytes: 0), [
            "local/python-a.json": first,
            "repos/a.json": second,
        ])
        try fm.removeItem(at: root.appendingPathComponent("repos/a.json"))
        XCTAssertThrowsError(try AppBackup.collectPythonFiles(root: root, paths: paths, currentBytes: 0))
    }

    func testBackupCollectorChecksAggregateSizeBeforeReadingFiles() throws {
        let root = try directory()
        try fm.createDirectory(at: root.appendingPathComponent("local"), withIntermediateDirectories: true)
        let large = Data(repeating: 1, count: 4 << 20)
        try large.write(to: root.appendingPathComponent("local/a.py"))
        try large.write(to: root.appendingPathComponent("local/b.py"))
        XCTAssertThrowsError(try AppBackup.collectPythonFiles(
            root: root,
            paths: ["local/a.py", "local/b.py"],
            currentBytes: 17 << 20
        ))
    }

    func testBackupBoundedReaderRejectsGrowthAndShrinkage() throws {
        let growingFile = try directory().appendingPathComponent("growing")
        try Data("abcd".utf8).write(to: growingFile)
        let growingHandle = try FileHandle(forReadingFrom: growingFile)
        defer { try? growingHandle.close() }
        XCTAssertThrowsError(try AppBackup.readBoundedPythonBundleFile(handle: growingHandle, expectedSize: 3, path: "growing"))

        let shrinkingFile = try directory().appendingPathComponent("shrinking")
        try Data("ab".utf8).write(to: shrinkingFile)
        let shrinkingHandle = try FileHandle(forReadingFrom: shrinkingFile)
        defer { try? shrinkingHandle.close() }
        XCTAssertThrowsError(try AppBackup.readBoundedPythonBundleFile(handle: shrinkingHandle, expectedSize: 3, path: "shrinking"))
    }

    func testBackupStateRejectsOversizedSparseFileBeforeReading() throws {
        let stateFile = try directory().appendingPathComponent("tvbox_store_v2.json")
        fm.createFile(atPath: stateFile.path, contents: nil)
        let handle = try FileHandle(forWritingTo: stateFile)
        try handle.truncate(atOffset: UInt64((4 << 20) + 1))
        try handle.close()

        XCTAssertThrowsError(try AppBackup.readBoundedPythonBundleFile(at: stateFile, path: "tvbox_store_v2.json")) { error in
            XCTAssertTrue(error.localizedDescription.contains("4 MiB"), error.localizedDescription)
        }
    }

    func testBackupStateGrowthIsLimitedToExpectedSizePlusOne() throws {
        let stateFile = try directory().appendingPathComponent("tvbox_store_v2.json")
        fm.createFile(atPath: stateFile.path, contents: nil)
        let expectedSize = 4 << 20
        let writer = try FileHandle(forWritingTo: stateFile)
        try writer.truncate(atOffset: UInt64(expectedSize + 1))
        try writer.close()
        let reader = try FileHandle(forReadingFrom: stateFile)
        defer { try? reader.close() }

        XCTAssertThrowsError(try AppBackup.readBoundedPythonBundleFile(
            handle: reader,
            expectedSize: expectedSize,
            path: "tvbox_store_v2.json"
        )) { error in
            XCTAssertTrue(error.localizedDescription.contains("变大"), error.localizedDescription)
        }
    }
}
