import Foundation
import Darwin

/// Per-plugin cookie jar. Never shared with `HTTPCookieStorage.shared`, other plugins, WebKit's default store,
/// TDLib or any built-in source. Persisted under the plugin's own directory.
final class PluginCookieJar: @unchecked Sendable {
    private let lock = NSLock()
    private var cookies: [HTTPCookie] = []
    private let file: URL?
    let persistSessionCookies: Bool

    init(file: URL?, persistSessionCookies: Bool = false) {
        self.file = file
        self.persistSessionCookies = persistSessionCookies
        if let file, let d = try? Data(contentsOf: file),
           let arr = try? PropertyListSerialization.propertyList(from: d, format: nil) as? [[String: Any]] {
            cookies = arr.compactMap { HTTPCookie(properties: Dictionary(uniqueKeysWithValues: $0.map { (HTTPCookiePropertyKey($0.key), $0.value) })) }
        }
    }

    func cookies(for url: URL, shareRules: [PluginManifest.Permissions.CookieShareRule] = []) -> [HTTPCookie] {
        guard let host = url.host?.lowercased() else { return [] }
        let path = url.path.isEmpty ? "/" : url.path
        let now = Date()
        lock.lock(); defer { lock.unlock() }
        var matched = cookies.filter { c in
            if let e = c.expiresDate, e < now { return false }
            if c.isSecure && url.scheme != "https" { return false }
            let d = c.domain.lowercased()
            let domainOK = d.hasPrefix(".") ? (host == String(d.dropFirst()) || host.hasSuffix(d)) : host == d
            return domainOK && path.hasPrefix(c.path.isEmpty ? "/" : c.path)
        }
        guard !shareRules.isEmpty, url.scheme?.lowercased() == "https" else { return matched }
        var seen = Set(matched.map(\.name))
        for rule in shareRules {
            let targetMatch = rule.to.contains { DomainRule($0)?.matches(host) == true }
            guard targetMatch, let fromRule = DomainRule(rule.from) else { continue }
            let allowedNames = Set(rule.names)
            let fromHost = rule.from.lowercased().replacingOccurrences(of: "*.", with: "")
            for c in cookies {
                if let e = c.expiresDate, e < now { continue }
                guard allowedNames.contains(c.name), !seen.contains(c.name) else { continue }
                let rawDomain = c.domain.lowercased()
                let cookieHost = rawDomain.trimmingCharacters(in: CharacterSet(charactersIn: "."))
                let parentMatch = rawDomain.hasPrefix(".") && !cookieHost.isEmpty && (fromHost == cookieHost || fromHost.hasSuffix(".\(cookieHost)"))
                if fromRule.matches(cookieHost) || parentMatch {
                    matched.append(c)
                    seen.insert(c.name)
                }
            }
        }
        return matched
    }

    func store(_ headers: [AnyHashable: Any], for url: URL) {
        var fields: [String: String] = [:]
        for (k, v) in headers { if let k = k as? String { fields[k] = "\(v)" } }
        let new = HTTPCookie.cookies(withResponseHeaderFields: fields, for: url)
        guard !new.isEmpty else { return }
        add(new)
    }

    func add(_ new: [HTTPCookie]) {
        lock.lock()
        for c in new {
            cookies.removeAll { $0.name == c.name && $0.domain.lowercased() == c.domain.lowercased() && $0.path == c.path }
            if c.expiresDate.map({ $0 > Date() }) ?? true { cookies.append(c) }
        }
        if cookies.count > 300 { cookies.removeFirst(cookies.count - 300) }
        lock.unlock()
        persist()
    }

    var all: [HTTPCookie] { lock.lock(); defer { lock.unlock() }; return cookies }
    func clear() { lock.lock(); cookies = []; lock.unlock(); persist() }

    func replaceAll(_ replacement: [HTTPCookie]) {
        lock.lock()
        cookies = replacement
        lock.unlock()
        persist()
    }

    /// Portable JSON snapshot for cross-device backup/restore.
    func exportJSONData() -> Data? {
        let now = Date()
        lock.lock()
        let arr: [[String: Any]] = cookies.compactMap { c in
            if let e = c.expiresDate, e <= now { return nil }
            var item: [String: Any] = [
                "name": c.name,
                "value": c.value,
                "domain": c.domain,
                "path": c.path.isEmpty ? "/" : c.path,
                "secure": c.isSecure,
            ]
            if let e = c.expiresDate { item["expiresMs"] = Int64((e.timeIntervalSince1970 * 1000.0).rounded()) }
            return item
        }
        lock.unlock()
        guard !arr.isEmpty else { return nil }
        return try? JSONSerialization.data(withJSONObject: arr)
    }

    func importJSONData(_ data: Data) {
        guard let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return }
        let now = Date()
        lock.lock()
        let existing = cookies
        lock.unlock()
        var changed = false
        var imported: [HTTPCookie] = []
        for item in arr {
            guard let name = item["name"] as? String, !name.isEmpty,
                  let value = item["value"] as? String,
                  let domain = item["domain"] as? String, !domain.isEmpty else { continue }
            let exp: Date? = (item["expiresMs"] as? NSNumber).map { Date(timeIntervalSince1970: $0.doubleValue / 1000.0) }
            if let exp, exp <= now { continue }
            let path = (item["path"] as? String)?.isEmpty == false ? (item["path"] as! String) : "/"
            let secure = (item["secure"] as? Bool) == true
            let normDomain = domain.trimmingCharacters(in: CharacterSet(charactersIn: ".")).lowercased()
            let alreadyPresent = existing.contains { c in
                c.name == name
                    && c.value == value
                    && c.domain.trimmingCharacters(in: CharacterSet(charactersIn: ".")).lowercased() == normDomain
                    && (c.path.isEmpty ? "/" : c.path) == path
                    && c.isSecure == secure
                    && (c.expiresDate == nil || c.expiresDate! > now)
            }
            if !alreadyPresent { changed = true }
            var props: [HTTPCookiePropertyKey: Any] = [
                .name: name,
                .value: value,
                .domain: domain,
                .path: path,
                .expires: exp ?? Date(timeIntervalSinceNow: 30 * 24 * 3600),
            ]
            if secure { props[.secure] = "TRUE" }
            if let hc = HTTPCookie(properties: props) { imported.append(hc) }
        }
        if changed && !imported.isEmpty { add(imported) }
    }

    private func persist() {
        guard let file else { return }
        lock.lock()
        let arr = cookies.filter { persistSessionCookies || !$0.isSessionOnly }.compactMap { c -> [String: Any]? in
            guard let p = c.properties else { return nil }
            return Dictionary(uniqueKeysWithValues: p.map { ($0.key.rawValue, $0.value) })
        }
        lock.unlock()
        if let d = try? PropertyListSerialization.data(fromPropertyList: arr, format: .binary, options: 0) {
            try? d.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        }
    }
}

/// Shared address classification for restricted first-party, TVBox and legacy-media callers.
/// Installed plugin requests intentionally do not apply these checks; their endpoint declarations
/// are informational and HTTP(S) access may include private/LAN destinations.
enum NetGuard {
    static func isBlockedIP(_ s: String) -> Bool {
        var v4 = in_addr()
        if inet_pton(AF_INET, s, &v4) == 1 {
            let b = withUnsafeBytes(of: v4.s_addr) { Array($0) }   // network order
            switch (b[0], b[1]) {
            case (0, _), (10, _), (127, _): return true
            case (169, 254), (192, 168): return true
            case (172, 16...31): return true
            case (100, 64...127): return true                      // CGNAT
            case (224...255, _): return true                       // multicast / reserved / broadcast
            default: return false
            }
        }
        var v6 = in6_addr()
        if inet_pton(AF_INET6, s, &v6) == 1 {
            let b = withUnsafeBytes(of: v6) { Array($0) }
            if b.allSatisfy({ $0 == 0 }) { return true }                                  // ::
            if b[0..<15].allSatisfy({ $0 == 0 }) && b[15] == 1 { return true }           // ::1
            if b[0] & 0xfe == 0xfc { return true }                                        // fc00::/7
            if b[0] == 0xfe && b[1] & 0xc0 == 0x80 { return true }                        // fe80::/10
            if b[0] == 0xff { return true }                                               // multicast
            if b[0..<10].allSatisfy({ $0 == 0 }) && b[10] == 0xff && b[11] == 0xff {     // v4-mapped
                return isBlockedIP("\(b[12]).\(b[13]).\(b[14]).\(b[15])")
            }
            return false
        }
        return false
    }

    static func isIPLiteral(_ host: String) -> Bool {
        var a = in_addr(), b = in6_addr()
        let h = host.trimmingCharacters(in: CharacterSet(charactersIn: "[]"))
        return inet_pton(AF_INET, h, &a) == 1 || inet_pton(AF_INET6, h, &b) == 1
    }

    private static let cacheLock = NSLock()
    nonisolated(unsafe) private static var cache: [String: (Date, Bool)] = [:]
    /// Test hook: host → addresses.
    nonisolated(unsafe) static var resolverOverride: ((String) -> [String])?

    private static func isIPv6ULA(_ s: String) -> Bool {
        var v6 = in6_addr()
        guard inet_pton(AF_INET6, s, &v6) == 1 else { return false }
        let b0 = withUnsafeBytes(of: v6) { $0[0] }
        return (b0 & 0xfe) == 0xfc
    }

    /// True when any address the host resolves to is in a blocked range. Blocking call (plugin thread).
    static func resolvesToBlocked(_ host: String) -> Bool {
        let h = host.lowercased()
        if h == "localhost" || h.hasSuffix(".localhost") || h.hasSuffix(".local") { return true }
        cacheLock.lock()
        if let (t, v) = cache[h], !v, Date().timeIntervalSince(t) < 300 { cacheLock.unlock(); return false }
        cacheLock.unlock()
        let addrs = resolverOverride?(h) ?? resolve(h)
        let hasAllowed = addrs.contains { !isBlockedIP($0) }
        // Proxy Fake-IP (Clash / sing-box) often returns a 198.18.x.x IPv4 paired with an fc00::/18 IPv6;
        // do not block the whole host for the companion Fake-IPv6 when an allowed address is present.
        let blocked = addrs.contains { isBlockedIP($0) && !(hasAllowed && isIPv6ULA($0)) }
        if !blocked && !addrs.isEmpty {
            cacheLock.lock(); cache[h] = (Date(), false); cacheLock.unlock()
        }
        return blocked
    }

    static func resolve(_ host: String) -> [String] {
        var hints = addrinfo(ai_flags: 0, ai_family: AF_UNSPEC, ai_socktype: SOCK_STREAM, ai_protocol: 0, ai_addrlen: 0, ai_canonname: nil, ai_addr: nil, ai_next: nil)
        var res: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, nil, &hints, &res) == 0, let first = res else { return [] }
        defer { freeaddrinfo(first) }
        var out: [String] = []
        var p: UnsafeMutablePointer<addrinfo>? = first
        while let a = p {
            var buf = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(a.pointee.ai_addr, a.pointee.ai_addrlen, &buf, socklen_t(buf.count), nil, 0, NI_NUMERICHOST) == 0 {
                out.append(String(cString: buf))
            }
            p = a.pointee.ai_next
        }
        return out
    }
}

/// Test / UI-test hook that answers plugin requests offline.
enum PluginFixtures {
    struct Reply { var status = 200; var headers: [String: String] = [:]; var body: Data }
    nonisolated(unsafe) static var responder: ((URLRequest) -> Reply?)?
}

/// The only network path a plugin has. Parseable HTTP(S) URLs are not address-filtered: installed
/// plugins may use arbitrary hosts, ports, credentials, IPs, and private/LAN addresses.
final class PluginNet: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    struct Response { var status: Int; var url: URL; var headers: [String: String]; var body: Data }

    let pluginID: String
    let jar: PluginCookieJar
    // Used only by the separate legacy-media bridge. Installed-plugin instances set unrestrictedAddresses.
    private let policy: () -> DomainPolicy
    private let shareRules: () -> [PluginManifest.Permissions.CookieShareRule]
    private let unrestrictedAddresses: Bool
    private let log: (String) -> Void
    private var session: URLSession!
    private var directSession: URLSession!
    private let lock = NSLock()
    private var cancelled = false
    private var redirectInfo: [Int: (follow: Bool, blocked: String?, hops: Int, extraCookies: [String: String])] = [:]
    private var window: [Date] = []
    static let maxBody = 20 * 1024 * 1024
    /// Unit tests: URLProtocol stubs (exercise the real redirect / cookie path).
    nonisolated(unsafe) static var testProtocolClasses: [AnyClass]?
    static let perMinute = 360

    init(
        pluginID: String,
        jar: PluginCookieJar,
        policy: @escaping () -> DomainPolicy,
        shareRules: @escaping () -> [PluginManifest.Permissions.CookieShareRule] = { [] },
        unrestrictedAddresses: Bool = false,
        log: @escaping (String) -> Void
    ) {
        self.pluginID = pluginID
        self.jar = jar
        self.policy = policy
        self.shareRules = shareRules
        self.unrestrictedAddresses = unrestrictedAddresses
        self.log = log
        super.init()
        func makeConfig(direct: Bool) -> URLSessionConfiguration {
            let c = URLSessionConfiguration.ephemeral
            c.httpCookieStorage = nil
            c.httpShouldSetCookies = false
            c.httpCookieAcceptPolicy = .never
            c.urlCache = nil
            c.requestCachePolicy = .reloadIgnoringLocalCacheData
            c.timeoutIntervalForRequest = 20
            c.timeoutIntervalForResource = 60
            c.httpMaximumConnectionsPerHost = 4
            if direct {
                c.connectionProxyDictionary = [
                    "HTTPEnable": 0, "HTTPSEnable": 0, "SOCKSEnable": 0,
                    "HTTPProxy": "", "HTTPSProxy": "", "SOCKSProxy": "",
                ]
            }
            if let extra = Self.testProtocolClasses { c.protocolClasses = extra + (c.protocolClasses ?? []) }
            return c
        }
        session = URLSession(configuration: makeConfig(direct: false), delegate: self, delegateQueue: nil)
        directSession = URLSession(configuration: makeConfig(direct: true), delegate: self, delegateQueue: nil)
    }

    deinit {
        cancel()
    }
    /// Owning transient media route ended: stop in-flight network and release URLSession's delegate retain.
    func cancel() {
        lock.lock()
        let already = cancelled
        cancelled = true
        if !already {
            session?.invalidateAndCancel()
            directSession?.invalidateAndCancel()
        }
        lock.unlock()
    }

    /// Validates URL syntax only. Address authorization and public-network checks are intentionally absent.
    func check(_ url: URL, allowPrompt: Bool = true) throws {
        guard let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http" else {
            throw PluginError.runtime(code: "E_PERMISSION", message: "只允许 http/https：\(url.absoluteString.prefix(80))")
        }
        guard let host = url.host?.lowercased(), !host.isEmpty else { throw PluginError.runtime(code: "E_PERMISSION", message: "地址没有域名") }
        guard !unrestrictedAddresses else { return }
        if NetGuard.isIPLiteral(host) { throw PluginError.runtime(code: "E_PERMISSION", message: "不允许直接访问 IP：\(host)") }
        if url.port != nil && url.port != 443 && url.port != 80 { throw PluginError.runtime(code: "E_PERMISSION", message: "不允许非标准端口：\(host):\(url.port!)") }
        if !policy().allows(host) { throw PluginError.runtime(code: "E_PERMISSION", message: "域名未授权：\(host)") }
        if PluginFixtures.responder == nil, NetGuard.resolvesToBlocked(host) {
            throw PluginError.runtime(code: "E_PERMISSION", message: "\(host) 解析到本机/内网地址，已拦截")
        }
    }

    static func isValidPluginURL(_ url: URL) -> Bool {
        guard let scheme = url.scheme?.lowercased(), scheme == "http" || scheme == "https",
              let host = url.host, !host.isEmpty else { return false }
        return true
    }

    func allowed(_ url: URL) -> Bool { (try? check(url, allowPrompt: false)) != nil }

    static let forbiddenHeaders: Set<String> = ["cookie", "cookie2", "host", "proxy-authorization", "connection",
                                                "content-length", "transfer-encoding", "te", "upgrade", "proxy-connection", "keep-alive",
                                                "accept-encoding"]

    /// Synchronous on purpose: runs on the plugin's own thread while the script waits.
    func perform(_ req0: URLRequest, follow: Bool = true, timeout: TimeInterval = 20, direct: Bool = false, extraCookies: [String: String] = [:]) throws -> Response {
        guard let url = req0.url else { throw PluginError.runtime(code: "E_PERMISSION", message: "地址无效") }
        do { try check(url) } catch { log("✕ 拦截 \(url.host ?? "?") · \(error.localizedDescription)"); throw error }
        try rateLimit()
        var req = req0
        req.timeoutInterval = min(max(timeout, 1), 60)
        for (k, _) in req.allHTTPHeaderFields ?? [:] where Self.forbiddenHeaders.contains(k.lowercased()) { req.setValue(nil, forHTTPHeaderField: k) }
        applyCookies(&req, extraCookies: extraCookies)
        let start = Date()
        if let fx = PluginFixtures.responder {
            guard let r = fx(req) else { throw PluginError.runtime(code: "E_NETWORK", message: "fixture missing \(url.absoluteString)") }
            jar.store(r.headers, for: url)
            log("\(r.status) \(req.httpMethod ?? "GET") \(url.host ?? "")\(url.path) · fixture")
            return Response(status: r.status, url: url, headers: r.headers, body: r.body)
        }
        let sem = DispatchSemaphore(value: 0)
        var result: Result<(Data, HTTPURLResponse), Error> = .failure(PluginError.runtime(code: "E_NETWORK", message: "no response"))
        let task: URLSessionDataTask = try {
            lock.lock()
            defer { lock.unlock() }
            if cancelled { throw PluginError.runtime(code: "E_NETWORK", message: "请求已取消") }
            let activeSession = direct ? directSession! : session!
            let t = activeSession.dataTask(with: req) { d, r, e in
                if let e { result = .failure(e) }
                else if let h = r as? HTTPURLResponse { result = .success((d ?? Data(), h)) }
                sem.signal()
            }
            redirectInfo[t.taskIdentifier] = (follow, nil, 0, extraCookies)
            return t
        }()
        task.resume()
        sem.wait()
        lock.lock(); let info = redirectInfo.removeValue(forKey: task.taskIdentifier); lock.unlock()
        switch result {
        case .failure(let e):
            let ns = e as NSError
            let code = ns.code == NSURLErrorTimedOut ? "E_TIMEOUT" : "E_NETWORK"
            log("✕ \(req.httpMethod ?? "GET") \(url.host ?? "")\(url.path) · \(ns.localizedDescription)")
            throw PluginError.runtime(code: code, message: "\(url.host ?? "")：\(ns.localizedDescription)")
        case .success(let (data, http)):
            let final = http.url ?? url
            jar.store(http.allHeaderFields, for: final)
            if data.count > Self.maxBody { throw PluginError.runtime(code: "E_NETWORK", message: "响应超过 20MB") }
            var headers: [String: String] = [:]
            for (k, v) in http.allHeaderFields { if let k = k as? String { headers[k.lowercased()] = "\(v)" } }
            log("\(http.statusCode) \(req.httpMethod ?? "GET") \(final.host ?? "")\(final.path) · \(data.count)B · \(Int(Date().timeIntervalSince(start) * 1000))ms")
            return Response(status: http.statusCode, url: final, headers: headers, body: data)
        }
    }

    private func applyCookies(_ req: inout URLRequest, extraCookies: [String: String] = [:]) {
        guard let u = req.url else { return }
        let cs = jar.cookies(for: u, shareRules: shareRules())
        req.setValue(nil, forHTTPHeaderField: "Cookie")
        var parts: [String] = []
        var seen = Set<String>()
        for c in cs where !c.name.isEmpty {
            parts.append("\(c.name)=\(c.value)")
            seen.insert(c.name)
        }
        if !extraCookies.isEmpty {
            for k in extraCookies.keys.sorted() where !seen.contains(k) {
                if let v = extraCookies[k] {
                    parts.append("\(k)=\(v)")
                    seen.insert(k)
                }
            }
        }
        if !parts.isEmpty {
            req.setValue(parts.joined(separator: "; "), forHTTPHeaderField: "Cookie")
        }
    }

    private func rateLimit() throws {
        let deadline = Date().addingTimeInterval(PluginFixtures.responder == nil ? 15.0 : 0.0)
        while true {
            var waitSec: TimeInterval = 0
            lock.lock()
            if cancelled {
                lock.unlock()
                throw PluginError.runtime(code: "E_NETWORK", message: "请求已取消")
            }
            let now = Date()
            window.removeAll { now.timeIntervalSince($0) > 60 }
            if window.count < Self.perMinute {
                window.append(now)
                lock.unlock()
                return
            }
            let oldest = window[0]
            waitSec = max(0.05, 60.0 - now.timeIntervalSince(oldest))
            lock.unlock()

            if Date().addingTimeInterval(min(waitSec, 0.25)) > deadline {
                throw PluginError.runtime(code: "E_RATE_LIMIT", message: "每分钟最多 \(Self.perMinute) 次请求")
            }
            Thread.sleep(forTimeInterval: min(waitSec, 0.25))
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        if let from = response.url { jar.store(response.allHeaderFields, for: from) }
        lock.lock()
        var info = redirectInfo[task.taskIdentifier] ?? (true, nil, 0, [:])
        info.hops += 1
        lock.unlock()
        guard info.follow, info.hops <= 10 else { completionHandler(nil); return }
        guard let next = request.url else { completionHandler(nil); return }
        if Self.isValidPluginURL(next) {
            var r = request
            let sameOrigin = response.url.map { Self.sameOrigin($0, next) } ?? false
            if !sameOrigin {
                // Never forward caller-supplied authorization across origins. Rebuild Cookie from
                // the plugin jar for the new URL; shareRules still applies explicitly if configured.
                r.setValue(nil, forHTTPHeaderField: "Authorization")
                r.setValue(nil, forHTTPHeaderField: "Proxy-Authorization")
                r.setValue(nil, forHTTPHeaderField: "Cookie")
            }
            applyCookies(&r, extraCookies: sameOrigin ? info.extraCookies : [:])
            lock.lock(); redirectInfo[task.taskIdentifier] = info; lock.unlock()
            completionHandler(r)
        } else { completionHandler(nil) }
    }

    static func sameOrigin(_ lhs: URL, _ rhs: URL) -> Bool {
        lhs.scheme?.lowercased() == rhs.scheme?.lowercased() &&
        lhs.host?.lowercased() == rhs.host?.lowercased() &&
        (lhs.port ?? (lhs.scheme?.lowercased() == "https" ? 443 : 80)) ==
        (rhs.port ?? (rhs.scheme?.lowercased() == "https" ? 443 : 80))
    }
}
