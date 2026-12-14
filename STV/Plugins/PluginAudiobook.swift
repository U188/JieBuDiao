import Foundation

struct PluginAudiobookItem: Hashable, Identifiable {
    var id: String
    var pluginID: String
    var title: String
    var author: String = ""
    var narrator: String = ""
    var cover: String = ""
    var desc: String = ""
    var chapterCount: Int = 0
}

struct PluginAudiobookChapter: Hashable, Identifiable {
    var id: String
    var title: String
    var durationMs: Int64 = 0
    var isVip: Bool = false
}

struct PluginAudiobookAudio: Hashable {
    var url: String
    var headers: [String: String]
    var format: String
}

struct PluginAudiobookProgress: Codable, Hashable {
    var key: String
    var chapterID: String
    var positionMs: Int64
    var durationMs: Int64
    var updatedAtMs: Int64
    var completed: Bool
}

struct PluginAudiobookLibraryState: Codable, Hashable {
    var history: [PluginAudiobookProgress] = []
    var favorites: [String: Int64] = [:]
    var listened: [String: [String: Int64]] = [:]
    var deleted: [String: Int64] = [:]
    var deletedFavorites: [String: Int64]? = nil
    var clearedAt: Int64 = 0

    mutating func merge(_ other: PluginAudiobookLibraryState) {
        let cutoff = max(clearedAt, other.clearedAt)
        let deleted = self.deleted.merging(other.deleted) { max($0, $1) }
        let rows = (history + other.history).reduce(into: [String: PluginAudiobookProgress]()) { out, row in
            guard row.updatedAtMs > max(cutoff, deleted[row.key] ?? 0) else { return }
            if row.updatedAtMs >= (out[row.key]?.updatedAtMs ?? 0) { out[row.key] = row }
        }
        var heard = listened
        for (book, chapters) in other.listened {
            for (chapter, timestamp) in chapters { heard[book, default: [:]][chapter] = max(heard[book, default: [:]][chapter] ?? 0, timestamp) }
        }
        history = rows.values.sorted { $0.updatedAtMs > $1.updatedAtMs }.prefix(100).map { $0 }
        let favoriteDeletes = (deletedFavorites ?? [:]).merging(other.deletedFavorites ?? [:]) { max($0, $1) }
        var favoriteRows = favorites.merging(other.favorites) { max($0, $1) }
        favoriteRows = favoriteRows.filter { key, timestamp in timestamp > max(cutoff, favoriteDeletes[key] ?? 0) }
        favorites = favoriteRows
        deletedFavorites = favoriteDeletes.isEmpty ? nil : favoriteDeletes
        listened = heard
        self.deleted = deleted
        clearedAt = cutoff
    }
}

struct JSAudiobookProvider: Sendable {
    let pluginID: String

    private func call(_ fn: String, _ arg: [String: Any], timeout: Double = 25) async throws -> [String: Any] {
        let raw = try await PluginRuntime.call(pluginID, fn, arg, timeout: timeout)
        guard let object = raw as? [String: Any] else {
            throw PluginError.runtime(code: "E_PARSE", message: "插件 \(fn) 没有返回对象")
        }
        return object
    }

    private func book(_ raw: [String: Any]) -> PluginAudiobookItem? {
        let id = PluginOut.s(raw["id"], max: 4096)
        let title = PluginOut.s(raw["title"], max: 300)
        let author = PluginOut.s(raw["author"], max: 200)
        let narrator = PluginOut.s(raw["narrator"], max: 200)
        guard !id.isEmpty, !title.isEmpty, !ContentFilter.isBlocked([title, author, narrator]) else { return nil }
        let coverURL = PluginOut.url(raw["cover"])
        return PluginAudiobookItem(
            id: id,
            pluginID: pluginID,
            title: title,
            author: author,
            narrator: narrator,
            cover: coverURL.isEmpty ? "" : PluginMedia.ref(plugin: pluginID, url: coverURL, headers: PluginOut.headers(raw["coverHeaders"])),
            desc: PluginOut.s(raw["desc"] ?? raw["intro"], max: 4000),
            chapterCount: max(0, PluginNovelOut.int(raw["chapterCount"]) ?? 0)
        )
    }

    private func books(_ value: Any?) -> [PluginAudiobookItem] {
        var seen = Set<String>()
        return (((value as? [[String: Any]]) ?? []).prefix(200)).compactMap { row in
            guard let item = book(row), seen.insert(item.id).inserted else { return nil }
            return item
        }
    }

    private func chapters(_ value: Any?) -> [PluginAudiobookChapter] {
        var seen = Set<String>()
        return (((value as? [[String: Any]]) ?? []).prefix(5000)).compactMap { row in
            let id = PluginOut.s(row["id"], max: 4096)
            let title = PluginOut.s(row["title"], max: 300)
            guard !id.isEmpty, !title.isEmpty, seen.insert(id).inserted else { return nil }
            return PluginAudiobookChapter(id: id, title: title, durationMs: Int64(max(0, PluginNovelOut.int(row["durationMs"]) ?? 0)), isVip: row["isVip"] as? Bool ?? false)
        }
    }

    func home() async throws -> (items: [PluginAudiobookItem], categories: [[String: Any]]) {
        let raw = try await call("home", [:], timeout: 20)
        return (books(raw["items"]), (raw["categories"] as? [[String: Any]]) ?? [])
    }

    func category(id: String, page: Int, cursor: String? = nil) async throws -> (items: [PluginAudiobookItem], hasMore: Bool, nextCursor: String?) {
        var arg: [String: Any] = ["id": id, "page": max(1, page)]
        if let cursor, !cursor.isEmpty { arg["cursor"] = cursor }
        let raw = try await call("category", arg)
        let items = books(raw["items"])
        let next = PluginOut.s(raw["nextCursor"], max: 4096)
        return (items, raw["hasMore"] as? Bool == true && !items.isEmpty, next.isEmpty ? nil : next)
    }

    func search(_ keyword: String, page: Int) async throws -> (items: [PluginAudiobookItem], hasMore: Bool) {
        let q = keyword.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { return ([], false) }
        let raw = try await call("search", ["keyword": q, "page": max(1, page)])
        let items = books(raw["items"])
        return (items, raw["hasMore"] as? Bool == true && !items.isEmpty)
    }

    func detail(id: String) async throws -> (book: PluginAudiobookItem, chapters: [PluginAudiobookChapter]) {
        let raw = try await call("detail", ["id": id])
        guard let item = book(raw) else { throw PluginError.runtime(code: "E_PARSE", message: "插件没有返回有效书籍") }
        return (item, chapters(raw["chapters"]))
    }

    func chapters(bookID: String, page: Int, cursor: String? = nil) async throws -> (chapters: [PluginAudiobookChapter], hasMore: Bool, nextCursor: String?) {
        var arg: [String: Any] = ["id": bookID, "page": max(1, page)]
        if let cursor, !cursor.isEmpty { arg["cursor"] = cursor }
        let raw = try await call("chapters", arg, timeout: 30)
        let rows = chapters(raw["chapters"])
        let next = PluginOut.s(raw["nextCursor"], max: 4096)
        return (rows, raw["hasMore"] as? Bool == true && !rows.isEmpty, next.isEmpty ? nil : next)
    }

    func play(bookID: String, chapterID: String) async throws -> PluginAudiobookAudio {
        let raw = try await call("play", ["bookId": bookID, "chapterId": chapterID], timeout: 30)
        let url = PluginOut.url(raw["url"])
        guard let parsed = URL(string: url), PluginNet.isValidPluginURL(parsed) else {
            throw PluginError.runtime(code: "E_PERMISSION", message: "听书音频地址无效")
        }
        return PluginAudiobookAudio(url: url, headers: PluginOut.headers(raw["headers"]), format: PluginOut.s(raw["format"], max: 30))
    }
}

@MainActor
final class PluginAudiobookStore: ObservableObject {
    static let shared = PluginAudiobookStore()
    @Published private(set) var state: PluginAudiobookLibraryState
    private let key = "stv.audiobook.library"

    private init() {
        if let data = UserDefaults.standard.data(forKey: key),
           let decoded = try? JSONDecoder().decode(PluginAudiobookLibraryState.self, from: data) {
            state = decoded
        } else {
            state = PluginAudiobookLibraryState()
        }
    }

    private func save() {
        if let data = try? JSONEncoder().encode(state) { UserDefaults.standard.set(data, forKey: key) }
    }

    func merge(_ incoming: PluginAudiobookLibraryState) {
        state.merge(incoming)
        save()
    }

    func saveProgress(key: String, chapterID: String, positionMs: Int64, durationMs: Int64, completed: Bool) {
        let now = max(Int64(Date().timeIntervalSince1970 * 1000), (state.history.map(\.updatedAtMs).max() ?? 0) + 1)
        state.history.removeAll { $0.key == key }
        state.history.append(.init(key: key, chapterID: chapterID, positionMs: max(0, positionMs), durationMs: max(0, durationMs), updatedAtMs: now, completed: completed))
        state.history.sort { $0.updatedAtMs > $1.updatedAtMs }
        state.history = Array(state.history.prefix(100))
        save()
    }

    func markListened(bookKey: String, chapterID: String) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        state.listened[bookKey, default: [:]][chapterID] = max(state.listened[bookKey, default: [:]][chapterID] ?? 0, now)
        save()
    }

    func toggleFavorite(bookKey: String) {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        if state.favorites[bookKey] != nil {
            let removedAt = max(now, (state.favorites[bookKey] ?? 0) + 1)
            state.favorites.removeValue(forKey: bookKey)
            state.deletedFavorites = (state.deletedFavorites ?? [:]).merging([bookKey: removedAt]) { max($0, $1) }
        } else {
            state.favorites[bookKey] = max(now, (state.deletedFavorites?[bookKey] ?? 0) + 1)
        }
        save()
    }
}
