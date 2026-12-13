import CryptoKit
import Darwin
import Foundation

/// A complete, bounded snapshot. No provider URLs or access grants are retained by the store.
struct PythonImport: Sendable {
    let fileName: String
    let title: String
    let json: Data
    private let copies: [String: Data]

    var scriptNames: Set<String> { Set(copies.keys) }

    private static let maxCount = 100
    private static let maxFile = 4 << 20
    // Leave at least half of AppBackup's 24 MiB TVBox payload for state and repo JSON.
    private static let maxTotal = 12 << 20
    private static let maxChildren = 10_000

    static func isReserved(_ name: String) -> Bool {
        name.range(of: #"\Atvbpy-[0-9a-f]{64}\.py\z"#, options: [.regularExpression, .caseInsensitive]) != nil
    }

    /// Called on a worker thread. Use the original URL for its security scope and stable identity,
    /// even when a file provider hands the coordinator a different URL for reading.
    static func scan(folder: URL? = nil, file: URL? = nil) throws -> PythonImport {
        guard let source = folder ?? file, folder == nil || file == nil else {
            throw TVBoxError("请选择一个 Python 文件夹或一个 .py 文件")
        }
        guard source.isFileURL, source.path.hasPrefix("/"), source.baseURL == nil else {
            throw TVBoxError("请选择本地文件或输入 Python 文件夹的绝对路径")
        }
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }

        let display = source.lastPathComponent
        if (try? source.resourceValues(forKeys: [.isSymbolicLinkKey]).isSymbolicLink) == true {
            throw TVBoxError("不能导入符号链接：\(display)")
        }
        let entries: [URL]
        if let folder {
            entries = try coordinated(folder, failure: "Python 文件夹不存在或不可读：\(display)") { dir in
                let info = try dir.resourceValues(forKeys: [.isDirectoryKey, .isSymbolicLinkKey])
                guard info.isDirectory == true, info.isSymbolicLink != true else { throw TVBoxError("请选择有效的 Python 文件夹") }
                var files: [URL] = []
                var enumerationError: Error?
                var children = FileManager.default.enumerator(
                    at: dir,
                    includingPropertiesForKeys: scriptKeys,
                    options: [.skipsSubdirectoryDescendants],
                    errorHandler: { _, error in enumerationError = error; return false }
                )
                guard children != nil else {
                    throw TVBoxError("Python 文件夹不存在或不可读：\(display)")
                }
                // DirectoryEnumerator closes its underlying directory handle when released.
                // Release it on both success and every throwing path below.
                defer { children = nil }
                var childCount = 0
                while let child = children?.nextObject() as? URL {
                    childCount += 1
                    guard childCount <= maxChildren else { throw TVBoxError("Python 文件夹直接子项最多 \(maxChildren) 个") }
                    guard isScriptName(child.lastPathComponent), try isVisibleFile(child) else { continue }
                    files.append(child)
                    if files.count > maxCount { throw TVBoxError("Python 脚本最多 \(maxCount) 个") }
                }
                if let enumerationError { throw enumerationError }
                guard !files.isEmpty else { throw TVBoxError("文件夹中没有可导入的 .py 脚本") }
                return files
            }
        } else {
            guard isScriptName(display) else { throw TVBoxError("请选择可见的 .py 脚本（不含 __init__.py）") }
            entries = [source]
        }

        let id = RepoRecord.id((folder == nil ? "file:" : "folder:") + source.standardizedFileURL.absoluteString)
        var names = Set<String>(), keys = Set<String>()
        var sites: [[String: Any]] = [], copies: [String: Data] = [:]
        var remaining = maxTotal
        for entry in entries.sorted(by: { $0.lastPathComponent.lowercased() < $1.lastPathComponent.lowercased() }) {
            let name = entry.lastPathComponent, key = id + "-" + String(Bytes.hex(Bytes.md5(name)).prefix(12))
            guard names.insert(name.lowercased()).inserted, keys.insert(key).inserted else { throw TVBoxError("Python 脚本重名：\(name)") }
            let data = try coordinated(entry, failure: "无法读取 Python 脚本：\(name)") { url in
                guard try isVisibleFile(url) else { throw TVBoxError("请选择可见的普通 .py 文件：\(name)") }
                return try read(url, remaining: remaining)
            }
            remaining -= data.count
            let copy = "tvbpy-\(Bytes.hex(Array(SHA256.hash(data: data)))).py"
            copies[copy] = data
            sites.append(["key": key, "name": String(name.dropLast(3)), "type": 3, "api": "clan://localhost/" + copy])
        }
        let json = try JSONSerialization.data(withJSONObject: ["sites": sites], options: [.sortedKeys, .withoutEscapingSlashes])
        return PythonImport(fileName: "python-\(id).json", title: "Python · \(display)", json: json, copies: copies)
    }

    private static let scriptKeys: [URLResourceKey] = [.isRegularFileKey, .isSymbolicLinkKey, .isHiddenKey]

    private static func isScriptName(_ name: String) -> Bool {
        let lower = name.lowercased()
        return lower.hasSuffix(".py") && !name.hasPrefix(".") && lower != "__init__.py" && !String(name.dropLast(3)).trimmed.isEmpty
    }

    private static func isVisibleFile(_ url: URL) throws -> Bool {
        let info = try url.resourceValues(forKeys: Set(scriptKeys))
        return info.isRegularFile == true && info.isHidden != true && info.isSymbolicLink != true
    }

    private static func coordinated<T>(_ url: URL, failure: String, _ body: (URL) throws -> T) throws -> T {
        var error: NSError?, result: Result<T, Error>?
        NSFileCoordinator(filePresenter: nil).coordinate(readingItemAt: url, options: [], error: &error) { local in
            result = Result { try body(local) }
        }
        guard error == nil, let result else { throw TVBoxError(failure) }
        do { return try result.get() }
        catch let e as TVBoxError { throw e }
        catch { throw TVBoxError(failure) }
    }

    /// Recheck the opened file and bound every read, even if the provider's cached size was stale.
    private static func read(_ url: URL, remaining: Int) throws -> Data {
        let fd = Darwin.open(url.path, O_RDONLY | O_NOFOLLOW | O_NONBLOCK)
        guard fd >= 0 else { throw TVBoxError("无法读取 Python 脚本：\(url.lastPathComponent)") }
        let handle = FileHandle(fileDescriptor: fd, closeOnDealloc: true)
        defer { try? handle.close() }
        var info = stat()
        guard fstat(fd, &info) == 0, (info.st_mode & mode_t(Darwin.S_IFMT)) == mode_t(Darwin.S_IFREG) else {
            throw TVBoxError("不是普通文件：\(url.lastPathComponent)")
        }
        let limit = min(maxFile, remaining)
        let tooLarge = TVBoxError(limit == maxFile ? "Python 脚本超过 4 MiB：\(url.lastPathComponent)" : "Python 脚本总大小超过 12 MiB")
        guard info.st_size <= limit else { throw tooLarge }
        let size = info.st_size
        var data = Data()
        while data.count < limit, let chunk = try handle.read(upToCount: min(64 << 10, limit - data.count)), !chunk.isEmpty {
            data.append(chunk)
        }
        guard fstat(fd, &info) == 0, info.st_size == size, data.count == size else { throw TVBoxError("Python 脚本读取不完整，请重试：\(url.lastPathComponent)") }
        guard !data.isEmpty else { throw TVBoxError("Python 脚本为空：\(url.lastPathComponent)") }
        return data
    }

    /// Publish complete files on the store's single disk writer. Existing copies may belong to
    /// other trusted configs, so verify their bytes and never replace them.
    func saveScripts(in localDir: URL) throws {
        let fm = FileManager.default
        do { try fm.createDirectory(at: localDir, withIntermediateDirectories: true) }
        catch { throw TVBoxError("无法创建本地 Python 脚本目录") }
        guard (try? localDir.resourceValues(forKeys: [.isSymbolicLinkKey]).isSymbolicLink) == false else {
            throw TVBoxError("本地 Python 脚本目录无效")
        }
        for (name, data) in copies {
            let target = localDir.appendingPathComponent(name)
            if fm.fileExists(atPath: target.path) {
                guard (try? Self.read(target, remaining: data.count)) == data else { throw TVBoxError("本地 Python 脚本内容不匹配：\(name)") }
                continue
            }
            let temp = localDir.appendingPathComponent(".\(UUID().uuidString).tmp")
            defer { try? fm.removeItem(at: temp) }
            do {
                try data.write(to: temp, options: [.withoutOverwriting, .completeFileProtectionUntilFirstUserAuthentication])
                try fm.moveItem(at: temp, to: target)
            } catch { throw TVBoxError("无法保存 Python 脚本：\(name)") }
        }
    }
}
