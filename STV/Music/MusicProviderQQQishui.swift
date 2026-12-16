import Foundation
import CryptoKit
import CommonCrypto
import Security

extension MusicProviderHub {
    // MARK: - QQ Music Serverless Native Phone SMS / QQ QR / WeChat QR Login & Vkey Playback

    enum QQSMSResult: Equatable {
        case sent
        case captchaRequired(securityURL: String?)
        case failed(String)
    }

    enum QQPhoneLoginResult: Equatable {
        case authorized(cookie: String, nickname: String?, avatarURL: String?)
        case failed(String)
    }

    enum QQQRKind: String, CaseIterable {
        case qq = "QQ 扫码"
        case wechat = "微信扫码"
    }

    struct QQQRSession {
        let kind: QQQRKind
        let identifier: String
        let imageData: Data
    }

    enum QQQRPoll {
        case waiting
        case scanned
        case expired
        case refused
        case authorized(cookie: String, nickname: String?, avatarURL: String?)
        case failed(String)
    }

    static func qqHash33(_ s: String, seed: Int = 0) -> Int {
        var h: UInt64 = UInt64(seed) & 0x7fff_ffff
        for scalar in s.unicodeScalars {
            h = ((h &<< 5) &+ h &+ UInt64(scalar.value)) & 0x7fff_ffff
        }
        return Int(h)
    }

    static func qqZZCSign(_ payload: String) -> String {
        let digestBytes = Array(Insecure.SHA1.hash(data: Data(payload.utf8)))
        let hex = digestBytes.map { String(format: "%02X", $0) }.joined()
        let chars = Array(hex)
        let part1Idx = [23, 14, 6, 36, 16, 7, 19]
        let part2Idx = [16, 1, 32, 12, 19, 27, 8, 5]
        let scramble: [UInt8] = [89, 39, 179, 150, 218, 82, 58, 252, 177, 52, 186, 123, 120, 64, 242, 133, 143, 161, 121, 179]
        let p1 = String(part1Idx.map { chars[$0] })
        let p2 = String(part2Idx.map { chars[$0] })
        var xored = [UInt8](repeating: 0, count: 20)
        for i in 0..<20 {
            xored[i] = scramble[i] ^ digestBytes[i]
        }
        let b64 = Data(xored).base64EncodedString()
            .replacingOccurrences(of: "/", with: "")
            .replacingOccurrences(of: "+", with: "")
            .replacingOccurrences(of: "=", with: "")
        return "zzc\(p1)\(b64)\(p2)".lowercased()
    }

    static func parseQQCookie(_ cookie: String) -> (uin: String, musickey: String, loginType: Int) {
        var map: [String: String] = [:]
        for seg in cookie.components(separatedBy: ";") {
            let t = seg.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let eq = t.firstIndex(of: "=") else { continue }
            let k = String(t[..<eq]).trimmingCharacters(in: .whitespaces)
            let v = String(t[t.index(after: eq)...]).trimmingCharacters(in: .whitespaces)
            if !k.isEmpty, !v.isEmpty { map[k] = v }
        }
        let rawUin = map["qqmusic_uin"] ?? map["musicid"] ?? map["uin"] ?? ""
        let uin = rawUin.filter(\.isNumber)
        let musickey = map["musickey"] ?? map["qm_keyst"] ?? map["qqmusic_key"] ?? ""
        let lt: Int
        if let rawLt = map["tmeLoginType"], let parsed = Int(rawLt) {
            lt = parsed
        } else if musickey.hasPrefix("W_X") {
            lt = 1
        } else if !musickey.isEmpty {
            lt = 2
        } else {
            lt = 0
        }
        return (uin, musickey, lt)
    }

    static let qqQimeiPubKeyB64 = "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDEIxgwoutfwoJxcGQeedgP7FG9qaIuS0qzfR8gWkrkTZKM2iWHn2ajQpBRZjMSoSf6+KJGvar2ORhBfpDXyVtZCKpqLQ+FLkpncClKVIrBwv6PHyUvuCb0rIarmgDnzkfQAqVufEtR64iazGDKatvJ9y6B9NMbHddGSAUmRTCrHQIDAQAB"

    func ensureQQQimei() async -> String {
        if let hit = cachedQimei36, !hit.isEmpty { return hit }
        let defaults = UserDefaults.standard
        let saved = defaults.string(forKey: "stv.music.qq.qimei36") ?? ""
        let savedAt = defaults.double(forKey: "stv.music.qq.qimei36.ts")
        if !saved.isEmpty, Date().timeIntervalSince1970 - savedAt < 86400 {
            cachedQimei36 = saved
            return saved
        }
        guard let secKey = Self.makeSecPublicKey(fromSPKIBase64: Self.qqQimeiPubKeyB64) else { return "" }
        let aid = String(Self.stableMusicDeviceId().prefix(16))
        let cryptKey = String(Self.md5Hex(UUID().uuidString).prefix(16))
        let nonce = String(Self.md5Hex("\(UUID().uuidString)-n").prefix(16))
        guard let ozData = Self.aesCBCCrypt(data: Data(aid.utf8), key: Data("lvcwmSYVr2Axv1gn".utf8), iv: Data("Zs0ntDqG2jyhKN0c".utf8), encrypt: true),
              let ooData = Self.aesCBCCrypt(data: Data("Pixel 8".utf8), key: Data("lvcwmSYVr2Axv1gn".utf8), iv: Data("Zs0ntDqG2jyhKN0c".utf8), encrypt: true) else { return "" }
        let reserved: [String: Any] = [
            "harmony": "0", "clone": "0", "containe": "",
            "oz": ozData.base64EncodedString(), "oo": ooData.base64EncodedString(),
            "kelong": "0", "ip": "192.168.1.25", "uptimes": "2026-11-28 04:00:00",
            "multiUser": "0", "bod": "shiba", "brd": "Google", "dv": "shiba",
            "firstLevel": "34", "manufact": "Google", "name": "shiba", "host": "abfarm",
            "kernel": "Linux", "pre": "0", "av": "20.9.0.8", "ch": ""
        ]
        guard let resData = try? JSONSerialization.data(withJSONObject: reserved, options: [.withoutEscapingSlashes]),
              let resStr = String(data: resData, encoding: .utf8) else { return "" }
        let payload: [String: Any] = [
            "androidId": aid, "platformId": 1, "appKey": "0AND0HD6FE4HY80F",
            "appVersion": "20.9.0.8", "beaconIdSrc": "k1:2026-11-01123456.123456789;k3:0000000000000000;",
            "brand": "Google", "channelId": "10003505", "cid": "", "imei": "861234567890123",
            "imsi": "", "mac": "", "model": "Pixel 8", "networkType": "wifi", "oaid": "",
            "osVersion": "Android 14,level 34", "qimei": "", "qimei36": "", "sdkVersion": "1.2.13.6",
            "targetSdkVersion": "30", "audit": "", "userId": "{}", "packageId": "com.tencent.qqmusic",
            "deviceType": "Phone", "sdkName": "", "reserved": resStr
        ]
        var rsaErr: Unmanaged<CFError>?
        guard let payloadData = try? JSONSerialization.data(withJSONObject: payload, options: [.withoutEscapingSlashes]),
              let rsaCT = SecKeyCreateEncryptedData(secKey, .rsaEncryptionPKCS1, Data(cryptKey.utf8) as CFData, &rsaErr) as Data?,
              let paramsCT = Self.aesCBCCrypt(data: payloadData, key: Data(cryptKey.utf8), iv: Data(cryptKey.utf8), encrypt: true) else { return "" }
        let keyB64 = rsaCT.base64EncodedString()
        let paramsB64 = paramsCT.base64EncodedString()
        let ts = Int(Date().timeIntervalSince1970)
        let extra = "{\"appKey\":\"0AND0HD6FE4HY80F\"}"
        let reqSign = Self.md5Hex("\(keyB64)\(paramsB64)\(ts * 1000)\(nonce)ZdJqM15EeO2zWc08\(extra)")
        let hdrSign = Self.md5Hex("qimei_qq_androidpzAuCmaFAaFaHrdakPjLIEqKrGnSOOvH\(ts)")
        let qBody: [String: Any] = [
            "app": 0, "os": 1,
            "qimeiParams": [
                "key": keyB64, "params": paramsB64, "time": "\(ts)",
                "nonce": nonce, "sign": reqSign, "extra": extra
            ]
        ]
        guard let qBodyData = try? JSONSerialization.data(withJSONObject: qBody, options: [.withoutEscapingSlashes]),
              let url = URL(string: "https://api.tencentmusic.com/tme/trpc/proxy") else { return "" }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.httpBody = qBodyData
        req.setValue("api.tencentmusic.com", forHTTPHeaderField: "Host")
        req.setValue("GetQimei", forHTTPHeaderField: "method")
        req.setValue("trpc.tme_datasvr.qimeiproxy.QimeiProxy", forHTTPHeaderField: "service")
        req.setValue("qimei_qq_android", forHTTPHeaderField: "appid")
        req.setValue(hdrSign, forHTTPHeaderField: "sign")
        req.setValue("QQMusic", forHTTPHeaderField: "user-agent")
        req.setValue("\(ts)", forHTTPHeaderField: "timestamp")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        guard let (data, resp) = try? await session.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let innerStr = root["data"] as? String,
              let innerObj = (try? JSONSerialization.jsonObject(with: Data(innerStr.utf8))) as? [String: Any],
              let d = innerObj["data"] as? [String: Any],
              let q36 = d["q36"] as? String, !q36.isEmpty else { return "" }
        cachedQimei36 = q36
        defaults.set(q36, forKey: "stv.music.qq.qimei36")
        defaults.set(Date().timeIntervalSince1970, forKey: "stv.music.qq.qimei36.ts")
        return q36
    }

    func postQQMusicCGI(
        module: String,
        method: String,
        param: [String: Any],
        commExtra: [String: Any] = [:],
        cookie: String? = nil
    ) async -> (code: Int, data: [String: Any])? {
        let guid = Self.stableMusicDeviceId()
        let q36 = await ensureQQQimei()
        var comm: [String: Any] = [
            "ct": "11",
            "cv": "20090008",
            "v": "20090008",
            "chid": "10003505",
            "tmeAppID": "qqmusic",
            "OpenUDID": guid,
            "udid": guid,
            "os_ver": "14",
            "phonetype": "iPhone"
        ]
        if !q36.isEmpty { comm["QIMEI36"] = q36 }
        if let cookie, !cookie.isEmpty {
            let parsed = Self.parseQQCookie(cookie)
            if !parsed.uin.isEmpty { comm["qq"] = parsed.uin }
            if !parsed.musickey.isEmpty { comm["authst"] = parsed.musickey }
            if parsed.loginType > 0 { comm["tmeLoginType"] = "\(parsed.loginType)" }
        }
        for (k, v) in commExtra {
            comm[k] = "\(v)"
        }
        let bodyObj: [String: Any] = [
            "comm": comm,
            "req_0": [
                "module": module,
                "method": method,
                "param": param
            ]
        ]
        guard let bodyData = try? JSONSerialization.data(withJSONObject: bodyObj, options: [.withoutEscapingSlashes]),
              let bodyText = String(data: bodyData, encoding: .utf8) else { return nil }
        let sig = Self.qqZZCSign(bodyText)
        guard let url = URL(string: "https://u.y.qq.com/cgi-bin/musics.fcg?sign=\(sig)") else { return nil }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.httpBody = bodyData
        req.setValue("QQMusic 20090008(android 14)", forHTTPHeaderField: "User-Agent")
        req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        req.setValue("https://y.qq.com/", forHTTPHeaderField: "Referer")
        if let cookie, !cookie.isEmpty {
            req.setValue(cookie, forHTTPHeaderField: "Cookie")
        }
        guard let (data, resp) = try? await session.data(for: req),
              (resp as? HTTPURLResponse)?.statusCode == 200,
              let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let req0 = root["req_0"] as? [String: Any] else { return nil }
        let code = req0["code"] as? Int ?? -1
        let d = req0["data"] as? [String: Any] ?? [:]
        return (code, d)
    }

    static func buildQQCookie(from data: [String: Any], defaultLoginType: Int) -> String? {
        let strId = (data["str_musicid"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let numId = data["musicid"].map { String(describing: $0) } ?? ""
        let musicid = (strId?.isEmpty == false && strId != "0") ? strId! : (numId != "0" ? numId : "")
        let musickey = (data["musickey"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard !musicid.isEmpty, !musickey.isEmpty else { return nil }
        let loginType = (data["loginType"] as? Int).flatMap { $0 > 0 ? $0 : nil }
            ?? (musickey.hasPrefix("W_X") ? 1 : defaultLoginType)
        var parts = [
            "uin=\(musicid)",
            "qqmusic_uin=\(musicid)",
            "qm_keyst=\(musickey)",
            "qqmusic_key=\(musickey)",
            "musickey=\(musickey)",
            "tmeLoginType=\(loginType)"
        ]
        if let openid = data["openid"] as? String, !openid.isEmpty { parts.append("openid=\(openid)") }
        if let unionid = data["unionid"] as? String, !unionid.isEmpty { parts.append("unionid=\(unionid)") }
        if let euin = data["encryptUin"] as? String, !euin.isEmpty { parts.append("euin=\(euin)") }
        if let rk = data["refresh_key"] as? String, !rk.isEmpty { parts.append("refresh_key=\(rk)") }
        if let rt = data["refresh_token"] as? String, !rt.isEmpty { parts.append("refresh_token=\(rt)") }
        return parts.joined(separator: "; ")
    }

    static func qqLoginErrorMessage(code: Int, data: [String: Any]) -> String {
        switch code {
        case 20271: return "验证码错误，请核对后重试"
        case 20272, 20274: return "该手机号尚未绑定 QQ 音乐账号，请先使用 QQ / 微信扫码登录"
        case 20277, 20278, 20450: return "账号受限或已封禁"
        case 20279: return "登录设备数量已达上限"
        case 104604, 100001: return "操作过于频繁，请稍后再试"
        case 1000, 104400, 104401: return "验证码已过期或参数无效，请重新获取"
        default:
            let tip = (data["errTip"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            if !tip.isEmpty { return tip }
            let msg = (data["errMsg"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return msg.isEmpty ? "登录失败（状态码 \(code)）" : msg
        }
    }

    func sendQQSMSCode(phone: String, countryCode: String = "86") async -> QQSMSResult {
        let norm = Self.normalizePhone(phone, countryCode: countryCode)
        guard norm.phone.count >= 6 else { return .failed("请输入有效的手机号") }
        guard let res = await postQQMusicCGI(
            module: "music.login.LoginServer",
            method: "SendPhoneAuthCode",
            param: ["tmeAppid": "qqmusic", "areaCode": norm.ctcode, "phoneNo": norm.phone],
            commExtra: ["tmeLoginMethod": "3"]
        ) else {
            return .failed("无法直连 QQ 音乐短信接口，请检查网络或改用扫码登录")
        }
        switch res.code {
        case 0:
            return .sent
        case 20276:
            let sec = (res.data["securityURL"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
            return .captchaRequired(securityURL: sec?.isEmpty == false ? sec : nil)
        case 100001:
            return .failed("发送过于频繁，请稍后再试")
        default:
            return .failed(Self.qqLoginErrorMessage(code: res.code, data: res.data))
        }
    }

    func loginQQByPhone(phone: String, countryCode: String = "86", authCode: String) async -> QQPhoneLoginResult {
        let norm = Self.normalizePhone(phone, countryCode: countryCode)
        let codeStr = authCode.trimmingCharacters(in: .whitespacesAndNewlines)
        guard norm.phone.count >= 6 else { return .failed("请输入有效的手机号") }
        guard !codeStr.isEmpty else { return .failed("请输入短信验证码") }
        guard let res = await postQQMusicCGI(
            module: "music.login.LoginServer",
            method: "Login",
            param: ["code": codeStr, "loginMode": 1, "phoneNo": norm.phone],
            commExtra: ["tmeLoginMethod": "3", "tmeLoginType": "0"]
        ) else {
            return .failed("无法直连 QQ 音乐登录接口，请检查网络后重试")
        }
        guard res.code == 0 else {
            return .failed(Self.qqLoginErrorMessage(code: res.code, data: res.data))
        }
        guard let cookie = Self.buildQQCookie(from: res.data, defaultLoginType: 0) else {
            return .failed("登录成功但未收到凭证，请改用 QQ / 微信扫码登录")
        }
        let acc = await fetchQQAccount(cookie: cookie)
        return .authorized(cookie: cookie, nickname: acc?.nickname, avatarURL: acc?.avatarURL)
    }

    func createQQQR(kind: QQQRKind) async -> QQQRSession? {
        switch kind {
        case .qq:
            let t = String(Double.random(in: 0.01...0.99))
            guard let url = URL(string: "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4&t=\(t)&daid=383&pt_3rd_aid=100497308") else { return nil }
            var req = URLRequest(url: url)
            req.setValue(ua, forHTTPHeaderField: "User-Agent")
            req.setValue("https://xui.ptlogin2.qq.com/", forHTTPHeaderField: "Referer")
            guard let (data, resp) = try? await session.data(for: req),
                  let http = resp as? HTTPURLResponse,
                  http.statusCode == 200,
                  !data.isEmpty else { return nil }
            var hdrs: [String: String] = [:]
            for (k, v) in http.allHeaderFields {
                if let ks = k as? String, let vs = v as? String { hdrs[ks] = vs }
            }
            let cookies = HTTPCookie.cookies(withResponseHeaderFields: hdrs, for: url)
            guard let qrsig = cookies.first(where: { $0.name == "qrsig" })?.value, !qrsig.isEmpty else { return nil }
            return QQQRSession(kind: .qq, identifier: qrsig, imageData: data)

        case .wechat:
            let redirect = Self.urlValueEnc("https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/")
            let href = Self.urlValueEnc("https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect")
            guard let pageURL = URL(string: "https://open.weixin.qq.com/connect/qrconnect?appid=wx48db31d50e334801&redirect_uri=\(redirect)&response_type=code&scope=snsapi_login&state=STATE&href=\(href)") else { return nil }
            var req = URLRequest(url: pageURL)
            req.setValue(ua, forHTTPHeaderField: "User-Agent")
            guard let (htmlData, resp) = try? await session.data(for: req),
                  (resp as? HTTPURLResponse)?.statusCode == 200,
                  let html = String(data: htmlData, encoding: .utf8),
                  let uuidRange = html.range(of: #"uuid=([^"&']+)"#, options: .regularExpression) else { return nil }
            let uuid = String(html[uuidRange]).replacingOccurrences(of: "uuid=", with: "")
            guard !uuid.isEmpty, let imgURL = URL(string: "https://open.weixin.qq.com/connect/qrcode/\(uuid)") else { return nil }
            var imgReq = URLRequest(url: imgURL)
            imgReq.setValue(ua, forHTTPHeaderField: "User-Agent")
            imgReq.setValue("https://open.weixin.qq.com/connect/qrconnect", forHTTPHeaderField: "Referer")
            guard let (imgData, imgResp) = try? await session.data(for: imgReq),
                  (imgResp as? HTTPURLResponse)?.statusCode == 200,
                  !imgData.isEmpty else { return nil }
            return QQQRSession(kind: .wechat, identifier: uuid, imageData: imgData)
        }
    }

    func pollQQQR(session qr: QQQRSession) async -> QQQRPoll {
        switch qr.kind {
        case .qq:
            let token = Self.qqHash33(qr.identifier)
            let nowMs = Int(Date().timeIntervalSince1970 * 1000)
            let urlStr = "https://ssl.ptlogin2.qq.com/ptqrlogin?u1=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump&ptqrtoken=\(token)&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052&action=0-0-\(nowMs)&js_ver=20102616&js_type=1&pt_uistyle=40&aid=716027609&daid=383&pt_3rd_aid=100497308&has_onekey=1"
            guard let url = URL(string: urlStr) else { return .failed("请求地址无效") }
            var req = URLRequest(url: url)
            req.setValue(ua, forHTTPHeaderField: "User-Agent")
            req.setValue("https://xui.ptlogin2.qq.com/", forHTTPHeaderField: "Referer")
            req.setValue("qrsig=\(qr.identifier)", forHTTPHeaderField: "Cookie")
            guard let (data, resp) = try? await self.session.data(for: req),
                  (resp as? HTTPURLResponse)?.statusCode == 200,
                  let text = String(data: data, encoding: .utf8) else {
                return .failed("网络波动，等待重试…")
            }
            let args = Self.extractPTUIArgs(from: text)
            guard let codeStr = args.first, let code = Int(codeStr) else {
                return .failed("二维码状态解析失败")
            }
            switch code {
            case 66: return .waiting
            case 67: return .scanned
            case 65: return .expired
            case 68: return .refused
            case 0:
                guard args.count >= 3 else { return .failed("缺少 QQ 授权跳转参数") }
                let jump = args[2]
                let uin = Self.queryParam(named: "uin", in: jump)
                let sigx = Self.queryParam(named: "ptsigx", in: jump)
                guard let uin, let sigx else { return .failed("无法解析 QQ 授权票据") }
                return await authorizeQQQR(uin: uin, sigx: sigx)
            default:
                return .failed(args.count > 4 ? args[4] : "等待扫码…")
            }

        case .wechat:
            let nowMs = Int(Date().timeIntervalSince1970 * 1000)
            guard let url = URL(string: "https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid=\(Self.urlValueEnc(qr.identifier))&_=\(nowMs)") else {
                return .failed("请求地址无效")
            }
            var req = URLRequest(url: url)
            req.setValue(ua, forHTTPHeaderField: "User-Agent")
            req.setValue("https://open.weixin.qq.com/", forHTTPHeaderField: "Referer")
            do {
                let (data, resp) = try await MusicDirectNet.longPollSession.data(for: req)
                guard (resp as? HTTPURLResponse)?.statusCode == 200,
                      let text = String(data: data, encoding: .utf8) else {
                    return .waiting
                }
                guard let errRange = text.range(of: #"wx_errcode=(\d+)"#, options: .regularExpression) else {
                    return .waiting
                }
                let codeStr = String(text[errRange]).replacingOccurrences(of: "wx_errcode=", with: "")
                guard let code = Int(codeStr) else { return .waiting }
                switch code {
                case 408: return .waiting
                case 404: return .scanned
                case 402: return .expired
                case 403: return .refused
                case 405:
                    guard let codeRange = text.range(of: #"wx_code='([^']+)'"#, options: .regularExpression) else {
                        return .failed("未获取到微信授权 code")
                    }
                    let wxCode = String(text[codeRange])
                        .replacingOccurrences(of: "wx_code='", with: "")
                        .replacingOccurrences(of: "'", with: "")
                    return await authorizeWeChatQR(code: wxCode)
                default:
                    return .waiting
                }
            } catch {
                return .waiting
            }
        }
    }

    func authorizeQQQR(uin: String, sigx: String) async -> QQQRPoll {
        let checkURLStr = "https://ssl.ptlogin2.graph.qq.com/check_sig?uin=\(Self.urlValueEnc(uin))&pttype=1&service=ptqrlogin&nodirect=0&ptsigx=\(Self.urlValueEnc(sigx))&s_url=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump&ptlang=2052&ptredirect=100&aid=716027609&daid=383&j_later=0&low_login_hour=0&regmaster=0&pt_login_type=3&pt_aid=0&pt_aaid=16&pt_light=0&pt_3rd_aid=100497308"
        guard let checkURL = URL(string: checkURLStr) else { return .failed("授权地址无效") }
        var checkReq = URLRequest(url: checkURL)
        checkReq.setValue(ua, forHTTPHeaderField: "User-Agent")
        checkReq.setValue("https://xui.ptlogin2.qq.com/", forHTTPHeaderField: "Referer")
        guard let (_, checkResp) = try? await session.data(for: checkReq, delegate: MusicNoRedirectDelegate()),
              let checkHTTP = checkResp as? HTTPURLResponse else {
            return .failed("QQ 授权校验失败，请重试")
        }
        var hdrs: [String: String] = [:]
        for (k, v) in checkHTTP.allHeaderFields {
            if let ks = k as? String, let vs = v as? String { hdrs[ks] = vs }
        }
        let cookies = HTTPCookie.cookies(withResponseHeaderFields: hdrs, for: checkURL)
        guard let pSkey = cookies.first(where: { $0.name == "p_skey" })?.value, !pSkey.isEmpty else {
            return .failed("获取 p_skey 失败，请重试或改用桌面网页登录")
        }
        let cookieHeader = cookies.map { "\($0.name)=\($0.value)" }.joined(separator: "; ")

        guard let authURL = URL(string: "https://graph.qq.com/oauth2.0/authorize") else { return .failed("OAuth 地址无效") }
        let formFields: [(String, String)] = [
            ("response_type", "code"),
            ("client_id", "100497308"),
            ("redirect_uri", "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/"),
            ("scope", "get_user_info,get_app_friends"),
            ("state", "state"),
            ("switch", ""),
            ("from_ptlogin", "1"),
            ("src", "1"),
            ("update_auth", "1"),
            ("openapi", "1010_1030"),
            ("g_tk", "\(Self.qqHash33(pSkey, seed: 5381))"),
            ("auth_time", "\(Int(Date().timeIntervalSince1970 * 1000))"),
            ("ui", UUID().uuidString)
        ]
        let formBody = formFields.map { "\($0.0)=\(Self.urlValueEnc($0.1))" }.joined(separator: "&")
        var authReq = URLRequest(url: authURL)
        authReq.httpMethod = "POST"
        authReq.httpBody = Data(formBody.utf8)
        authReq.setValue(ua, forHTTPHeaderField: "User-Agent")
        authReq.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        authReq.setValue(cookieHeader, forHTTPHeaderField: "Cookie")
        guard let (_, authResp) = try? await session.data(for: authReq, delegate: MusicNoRedirectDelegate()),
              let authHTTP = authResp as? HTTPURLResponse,
              let loc = authHTTP.value(forHTTPHeaderField: "Location"),
              let code = Self.queryParam(named: "code", in: loc) else {
            return .failed("QQ 授权未返回 code，请重试或改用桌面网页登录")
        }

        guard let res = await postQQMusicCGI(
            module: "QQConnectLogin.LoginServer",
            method: "QQLogin",
            param: ["code": code],
            commExtra: ["tmeLoginType": "2"]
        ) else {
            return .failed("换取 QQ 音乐凭证失败，请重试")
        }
        guard res.code == 0 else {
            return .failed(Self.qqLoginErrorMessage(code: res.code, data: res.data))
        }
        guard let cookie = Self.buildQQCookie(from: res.data, defaultLoginType: 2) else {
            return .failed("未收到 QQ 音乐凭证")
        }
        let acc = await fetchQQAccount(cookie: cookie)
        return .authorized(cookie: cookie, nickname: acc?.nickname, avatarURL: acc?.avatarURL)
    }

    func authorizeWeChatQR(code: String) async -> QQQRPoll {
        guard let res = await postQQMusicCGI(
            module: "music.login.LoginServer",
            method: "Login",
            param: ["code": code, "strAppid": "wx48db31d50e334801"],
            commExtra: ["tmeLoginType": "1"]
        ) else {
            return .failed("换取微信登录凭证失败，请重试")
        }
        guard res.code == 0 else {
            return .failed(Self.qqLoginErrorMessage(code: res.code, data: res.data))
        }
        guard let cookie = Self.buildQQCookie(from: res.data, defaultLoginType: 1) else {
            return .failed("未收到 QQ 音乐凭证")
        }
        let acc = await fetchQQAccount(cookie: cookie)
        return .authorized(cookie: cookie, nickname: acc?.nickname, avatarURL: acc?.avatarURL)
    }

    func fetchQQAccount(cookie: String) async -> (nickname: String, avatarURL: String)? {
        let parsed = Self.parseQQCookie(cookie)
        if let res = await postQQMusicCGI(
            module: "music.UserInfo.userInfoServer",
            method: "GetLoginUserInfo",
            param: [:],
            cookie: cookie
        ), res.code == 0 {
            let info = (res.data["userInfo"] as? [String: Any]) ?? res.data
            let nick = ((info["nick"] as? String) ?? (info["nickname"] as? String) ?? (res.data["nick"] as? String) ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let head = (info["headurl"] as? String) ?? (info["headpic"] as? String) ?? (res.data["headurl"] as? String) ?? ""
            if !nick.isEmpty {
                return (nick, Self.httpsURL(head))
            }
        }
        if !parsed.uin.isEmpty {
            return ("QQ音乐 \(parsed.uin)", "")
        }
        return nil
    }

    func refreshQQCookie(_ cookie: String) async -> String? {
        var map: [String: String] = [:]
        for seg in cookie.components(separatedBy: ";") {
            let t = seg.trimmingCharacters(in: .whitespacesAndNewlines)
            guard let eq = t.firstIndex(of: "=") else { continue }
            let k = String(t[..<eq]).trimmingCharacters(in: .whitespaces)
            let v = String(t[t.index(after: eq)...]).trimmingCharacters(in: .whitespaces)
            if !k.isEmpty, !v.isEmpty { map[k] = v }
        }
        let parsed = Self.parseQQCookie(cookie)
        let rk = map["refresh_key"] ?? ""
        let rt = map["refresh_token"] ?? ""
        let openid = map["openid"] ?? ""
        guard !parsed.uin.isEmpty, !parsed.musickey.isEmpty, (!rk.isEmpty || !rt.isEmpty) else { return nil }
        let param: [String: Any] = [
            "openid": openid,
            "refresh_token": rt,
            "str_musicid": parsed.uin,
            "musicid": Int(parsed.uin) ?? 0,
            "musickey": parsed.musickey,
            "unionid": map["unionid"] ?? "",
            "refresh_key": rk,
            "loginMode": 2
        ]
        guard let res = await postQQMusicCGI(
            module: "music.login.LoginServer",
            method: "Login",
            param: param,
            commExtra: ["tmeLoginType": "\(parsed.loginType)"],
            cookie: cookie
        ), res.code == 0,
           let refreshed = Self.buildQQCookie(from: res.data, defaultLoginType: parsed.loginType) else {
            return nil
        }
        await MainActor.run {
            let store = MusicStore.shared
            if let pref = store.sourcePrefs.first(where: { $0.kind == .qq }) {
                store.setSourceAccount(pref.id, cookie: refreshed, nickname: pref.accountNickname, avatarURL: pref.accountAvatarURL)
            }
        }
        return refreshed
    }

    func resolveQQStream(
        songMid: String,
        cookie: String,
        allowRefresh: Bool = true,
        preferredQuality: MusicAudioQuality = .hires
    ) async -> ResolvedAudio? {
        let parsed = Self.parseQQCookie(cookie)
        guard !parsed.uin.isEmpty, !parsed.musickey.isEmpty, !songMid.isEmpty else { return nil }
        let specs: [(prefix: String, ext: String, label: String)] = switch preferredQuality {
        case .hires, .lossless:
            [("F000", ".flac", "FLAC 无损"), ("M800", ".mp3", "MP3 320k"), ("M500", ".mp3", "MP3 128k"), ("C400", ".m4a", "AAC 96k")]
        case .exhigh:
            [("M800", ".mp3", "MP3 320k"), ("M500", ".mp3", "MP3 128k"), ("C400", ".m4a", "AAC 96k")]
        case .standard:
            [("M500", ".mp3", "MP3 128k"), ("C400", ".m4a", "AAC 96k")]
        }
        for spec in specs {
            let filename = "\(spec.prefix)\(songMid)\(songMid)\(spec.ext)"
            guard let res = await postQQMusicCGI(
                module: "music.vkey.GetVkey",
                method: "UrlGetVkey",
                param: [
                    "uin": parsed.uin,
                    "filename": [filename],
                    "guid": Self.stableMusicDeviceId(),
                    "songmid": [songMid],
                    "songtype": [0],
                    "ctx": 0
                ],
                cookie: cookie
            ) else { continue }
            if allowRefresh, [1000, 104400, 104401].contains(res.code) {
                if let refreshed = await refreshQQCookie(cookie) {
                    return await resolveQQStream(songMid: songMid, cookie: refreshed, allowRefresh: false, preferredQuality: preferredQuality)
                }
                return nil
            }
            guard res.code == 0,
                  let infoList = res.data["midurlinfo"] as? [[String: Any]],
                  let first = infoList.first,
                  let purl = first["purl"] as? String, !purl.isEmpty else { continue }
            let sipList = (res.data["sip"] as? [String])?.filter { !$0.isEmpty } ?? []
            let hostBase = Self.httpsURL(sipList.first ?? "https://ws.stream.qqmusic.qq.com/")
            let fullStr = purl.hasPrefix("http") ? Self.httpsURL(purl) : (hostBase.hasSuffix("/") ? "\(hostBase)\(purl)" : "\(hostBase)/\(purl)")
            guard let streamURL = URL(string: fullStr) else { continue }
            return ResolvedAudio(
                url: streamURL,
                headers: ["Referer": "https://y.qq.com/"],
                qualityLabel: spec.label,
                entitlement: .full,
                actualSource: .qq,
                isCached: false
            )
        }
        return nil
    }

    static func extractPTUIArgs(from text: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: #"'((?:\\.|[^'])*)'"#) else { return [] }
        let ns = text as NSString
        return regex.matches(in: text, range: NSRange(location: 0, length: ns.length)).compactMap { m in
            guard m.numberOfRanges > 1 else { return nil }
            return ns.substring(with: m.range(at: 1))
        }
    }

    static func queryParam(named name: String, in rawURL: String) -> String? {
        if let comps = URLComponents(string: rawURL),
           let val = comps.queryItems?.first(where: { $0.name == name })?.value,
           !val.isEmpty {
            return val
        }
        let pattern = "(?:\\?|&)\(NSRegularExpression.escapedPattern(for: name))=([^&]+)"
        guard let regex = try? NSRegularExpression(pattern: pattern),
              let match = regex.firstMatch(in: rawURL, range: NSRange(location: 0, length: (rawURL as NSString).length)),
              match.numberOfRanges > 1 else { return nil }
        return (rawURL as NSString).substring(with: match.range(at: 1))
    }

}
