use super::helpers::str_field;
use super::CoreEngine;
use crate::models::{FavoriteMedia, PluginAccountProfile, WatchProgress};
use crate::plugin_runtime::{clear_plugin_cookies, import_raw_cookies, invoke_idj1, load_plugin_cookies};
use serde_json::{json, Value};

impl CoreEngine {
    // ==================== Generic Plugin Accounts & QR Auth ====================

    pub(super) async fn run_auth_qr_start(&self, pid: &str) -> Result<Value, (String, String)> {
        let (plugin, script, dir) = self.load_plugin_bundle(pid)?;
        let raw = invoke_idj1(
            plugin,
            script,
            dir,
            "authQrStart".into(),
            json!({}),
            self.log_sink(),
        )
        .await?;
        let token = str_field(raw.get("token"));
        let mut qr_img = str_field(raw.get("qrImage"));
        if let Some(idx) = qr_img.find("base64,") {
            qr_img = qr_img[idx + 7..].trim().to_string();
        }
        let qr_url = str_field(raw.get("qrUrl"));
        let expires_in = raw
            .get("expiresIn")
            .and_then(|v| v.as_i64())
            .unwrap_or(180)
            .max(30);
        let extra = raw.get("extra").cloned().unwrap_or(json!({}));
        Ok(json!({
            "pluginId": pid,
            "token": token,
            "qrImageBase64": if qr_img.is_empty() { Value::Null } else { json!(qr_img) },
            "qrUrl": if qr_url.is_empty() { Value::Null } else { json!(qr_url) },
            "expiresIn": expires_in,
            "extra": extra
        }))
    }

    pub(super) async fn run_auth_qr_poll(
        &self,
        pid: &str,
        token: &str,
        extra: Value,
    ) -> Result<Value, (String, String)> {
        let (plugin, script, dir) = self.load_plugin_bundle(pid)?;
        let raw = invoke_idj1(
            plugin,
            script,
            dir,
            "authQrPoll".into(),
            json!({ "token": token, "extra": extra }),
            self.log_sink(),
        )
        .await?;
        let status = str_field(raw.get("status")).to_ascii_lowercase();
        let message = str_field(raw.get("message"));
        let mut profile: Value = Value::Null;
        if status == "confirmed" {
            if let Ok(p) = self.run_account_profile(pid, true).await {
                if p.get("loggedIn").and_then(Value::as_bool) == Some(true) {
                    profile = p;
                }
            }
            if profile.is_null() {
                return Ok(json!({ "status": "failed", "message": "扫码已确认，但插件未确认有效账号身份", "profile": Value::Null }));
            }
        }
        Ok(json!({
            "status": if status.is_empty() { "failed" } else { status.as_str() },
            "message": message,
            "profile": profile
        }))
    }

    pub(super) async fn run_account_profile(&self, pid: &str, fresh: bool) -> Result<Value, (String, String)> {
        let (plugin, script, dir) = match self.load_plugin_bundle(pid) {
            Ok(bundle) => bundle,
            Err(error) => {
                if fresh {
                    clear_plugin_cookies(&self.store.read().plugin_dir(pid));
                    let mut s = self.store.write();
                    s.state.account_profiles.remove(pid);
                    if let Some(pl) = s.state.plugins.iter_mut().find(|p| p.id == pid) {
                        pl.cached_categories.clear();
                    }
                    let _ = s.save();
                }
                return Err(error);
            }
        };
        // Login confirmation/import may request a destructive fresh verification;
        // ordinary background refreshes must keep the last verified identity if
        // the network or plugin temporarily fails.
        let existing = {
            let mut s = self.store.write();
            let existing = s.state.account_profiles.get(pid).cloned();
            if fresh {
                s.state.account_profiles.remove(pid);
                if let Some(pl) = s.state.plugins.iter_mut().find(|p| p.id == pid) { pl.cached_categories.clear(); }
                let _ = s.save();
            }
            existing
        };
        if !plugin.manifest.capabilities.iter().any(|c| c == "accountProfile") {
            if fresh {
                clear_plugin_cookies(&self.store.read().plugin_dir(pid));
                let mut s = self.store.write();
                s.state.account_profiles.remove(pid);
                let _ = s.save();
            }
            return Ok(json!({ "loggedIn": false, "profile": Value::Null }));
        }
        let cookie_count = load_plugin_cookies(&dir).len();
        let raw_result = invoke_idj1(
            plugin.clone(),
            script,
            dir,
            "accountProfile".into(),
            json!({ "fresh": fresh }),
            self.log_sink(),
        )
        .await;
        let raw = match raw_result {
            Ok(raw) => raw,
            Err(error) => {
                if fresh {
                    clear_plugin_cookies(&self.store.read().plugin_dir(pid));
                }
                return Err(error);
            }
        };
        let Some(logged_in) = raw.get("loggedIn").and_then(|v| v.as_bool()) else {
            if !fresh {
                if let Some(existing) = existing {
                    return Ok(json!({ "loggedIn": true, "profile": existing }));
                }
            } else {
                clear_plugin_cookies(&self.store.read().plugin_dir(pid));
            }
            return Ok(json!({ "loggedIn": false, "profile": Value::Null }));
        };
        let nick_raw = str_field(raw.get("nickname").or_else(|| raw.get("name")));
        let identity = str_field(raw.get("id").or_else(|| raw.get("uid")).or_else(|| raw.get("userId")));
        if logged_in && (!nick_raw.is_empty() || !identity.is_empty()) {
            if !fresh {
                if let Some(previous) = existing.as_ref() {
                    let has_stable_new_identity = !identity.is_empty();
                    let same_legacy_identity = identity.is_empty()
                        && previous.id.is_empty()
                        && !nick_raw.is_empty()
                        && nick_raw == previous.nickname;
                    if !has_stable_new_identity && !same_legacy_identity {
                        return Ok(json!({ "loggedIn": true, "profile": previous }));
                    }
                }
            }
            let nick = if nick_raw.is_empty() { identity.clone() } else { nick_raw };
            let existing = existing.filter(|p| p.id == identity && (!identity.is_empty() || p.nickname == nick));
            let av_raw = str_field(
                raw.get("avatar")
                    .or_else(|| raw.get("avatarUrl"))
                    .or_else(|| raw.get("avatarURL"))
                    .or_else(|| raw.get("pic")),
            );
            let avatar_url = self.proxy_image_if_needed(&plugin, &av_raw, None, None);
            let subtitle = str_field(
                raw.get("subtitle")
                    .or_else(|| raw.get("signature"))
                    .or_else(|| raw.get("bio"))
                    .or_else(|| raw.get("desc")),
            );
            let vip_label = str_field(
                raw.get("vipLabel")
                    .or_else(|| raw.get("badge"))
                    .or_else(|| raw.get("vip")),
            );
            let level = raw.get("level").and_then(|v| v.as_i64()).map(|n| n as i32);
            let playlist_count = raw
                .get("playlistCount")
                .and_then(|v| v.as_u64())
                .map(|n| n as usize)
                .or_else(|| existing.as_ref().and_then(|e| e.playlist_count));
            let prof = PluginAccountProfile {
                id: str_field(
                    raw.get("id")
                        .or_else(|| raw.get("uid"))
                        .or_else(|| raw.get("userId")),
                ),
                nickname: nick,
                avatar_url,
                subtitle,
                vip_label,
                level,
                playlist_count,
                cookie_count,
                last_synced_at_ms: existing.as_ref().and_then(|e| e.last_synced_at_ms),
                last_sync_note: existing
                    .as_ref()
                    .map(|e| e.last_sync_note.clone())
                    .unwrap_or_default(),
            };
            {
                let mut s = self.store.write();
                s.state.account_profiles.insert(pid.to_string(), prof.clone());
                // 登录态改变后插件可能返回不同的分类树（如“官方关注”），清掉旧缓存避免登录后仍看不到新分类。
                if let Some(pl) = s.state.plugins.iter_mut().find(|p| p.id == pid) { pl.cached_categories.clear(); }
                let _ = s.save();
            }
            return Ok(json!({ "loggedIn": true, "profile": prof }));
        }
        if logged_in {
            // A positive but incomplete response cannot verify a new identity,
            // but it also cannot invalidate an already verified session.
            if !fresh {
                if let Some(existing) = existing {
                    return Ok(json!({ "loggedIn": true, "profile": existing }));
                }
            } else {
                clear_plugin_cookies(&self.store.read().plugin_dir(pid));
            }
            return Ok(json!({ "loggedIn": false, "profile": Value::Null }));
        }
        {
            clear_plugin_cookies(&self.store.read().plugin_dir(pid));
            let mut s = self.store.write();
            s.state.account_profiles.remove(pid);
            if let Some(pl) = s.state.plugins.iter_mut().find(|p| p.id == pid) { pl.cached_categories.clear(); }
            let _ = s.save();
        }
        Ok(json!({ "loggedIn": false, "profile": Value::Null }))
    }

    pub(super) async fn run_import_cookies(
        &self,
        pid: &str,
        url: &str,
        cookies: &str,
    ) -> Result<Value, (String, String)> {
        let (plugin, _script, dir) = self.load_plugin_bundle(pid)?;
        if !plugin.manifest.permissions.login.unwrap_or(false) {
            return Ok(json!({
                "ok": false,
                "imported": 0,
                "loggedIn": false,
                "message": "插件未声明登录权限，不能导入登录 Cookie"
            }));
        }
        let cookie_domains = if plugin.manifest.cookie_domains.is_empty() {
            &plugin.manifest.permissions.http
        } else {
            &plugin.manifest.cookie_domains
        };
        let target_url = if !url.trim().is_empty() {
            url.trim().to_string()
        } else if let Some(ref lu) = plugin.manifest.login_url {
            lu.clone()
        } else if let Some(dom) = cookie_domains.first() {
            format!("https://{}/", dom.trim_start_matches("*."))
        } else {
            String::new()
        };
        if !plugin.manifest.capabilities.iter().any(|c| c == "accountProfile") {
            return Ok(json!({
                "ok": false,
                "imported": 0,
                "loggedIn": false,
                "message": "插件未实现 accountProfile，不能确认登录身份；Cookie 未导入"
            }));
        }
        let imported = import_raw_cookies(&dir, &target_url, cookies, cookie_domains)
            .map_err(|e| ("E_PARSE".into(), e))?;
        {
            let mut s = self.store.write();
            if let Some(pl) = s.state.plugins.iter_mut().find(|p| p.id == pid) {
                pl.cached_categories.clear();
            }
            let _ = s.save();
        }
        self.push_log(pid, "OK", &format!("已手动导入 {} 条登录 Cookie", imported));

        // Verify login status via plugin's `accountProfile` if supported
        let prof_res = self.run_account_profile(pid, true).await?;
        if prof_res.get("loggedIn").and_then(|v| v.as_bool()) == Some(true) {
            return Ok(json!({ "ok": true, "imported": imported, "loggedIn": true,
                "profile": prof_res.get("profile").cloned().unwrap_or(Value::Null) }));
        }
        Ok(json!({
            "ok": true,
            "imported": imported,
            "loggedIn": false,
            "message": "Cookie 已写入，但插件未确认有效账号身份"
        }))
    }

    pub(super) async fn run_account_sync(&self, pid: &str) -> Result<Value, (String, String)> {
        fn parse_usize_field(v: Option<&Value>) -> Option<usize> {
            match v? {
                Value::Number(n) => n
                    .as_u64()
                    .or_else(|| n.as_i64().filter(|&x| x >= 0).map(|x| x as u64))
                    .or_else(|| {
                        n.as_f64()
                            .filter(|x| x.is_finite() && *x >= 0.0)
                            .map(|x| x as u64)
                    })
                    .map(|x| x as usize),
                Value::String(s) => s.trim().parse::<usize>().ok(),
                _ => None,
            }
        }
        fn parse_f64_field(v: Option<&Value>) -> Option<f64> {
            match v? {
                Value::Number(n) => n.as_f64().filter(|x| x.is_finite()),
                Value::String(s) => s.trim().parse::<f64>().ok().filter(|x| x.is_finite()),
                _ => None,
            }
        }
        fn parse_i64_field(v: Option<&Value>) -> Option<i64> {
            match v? {
                Value::Number(n) => n
                    .as_i64()
                    .or_else(|| n.as_u64().map(|x| x as i64))
                    .or_else(|| n.as_f64().filter(|x| x.is_finite()).map(|x| x as i64)),
                Value::String(s) => s.trim().parse::<i64>().ok(),
                _ => None,
            }
        }
        let (plugin, script, dir) = self.load_plugin_bundle(pid)?;
        let mut synced_hist = 0usize;
        let mut synced_fav = 0usize;

        if plugin.manifest.capabilities.iter().any(|c| c == "accountHistory") {
            if let Ok(raw) = invoke_idj1(
                plugin.clone(),
                script.clone(),
                dir.clone(),
                "accountHistory".into(),
                json!({ "page": 1 }),
                self.log_sink(),
            )
            .await
            {
                if let Some(arr) = raw.get("items").and_then(|v| v.as_array()) {
                    // Build entries and proxy image URLs BEFORE acquiring `self.store.write()`
                    // to avoid lock contention or re-entrant lock ordering hazards.
                    let total = arr.len().min(200);
                    let mut incoming_entries: Vec<(String, WatchProgress)> = Vec::new();
                    for (idx, it) in arr.iter().take(200).enumerate() {
                        let sid_raw = str_field(it.get("seriesId").or_else(|| it.get("id")));
                        let title = str_field(it.get("title"));
                        if sid_raw.is_empty() {
                            continue;
                        }
                        let full_sid = format!("{}:{}", pid, sid_raw);
                        let cover =
                            self.proxy_image_if_needed(&plugin, &str_field(it.get("cover")), None, None);
                        let ep = parse_usize_field(
                            it.get("episodeNumber")
                                .or_else(|| it.get("episode"))
                                .or_else(|| it.get("ep")),
                        )
                        .unwrap_or(1)
                        .max(1);
                        let sec = (parse_f64_field(it.get("positionMs")).unwrap_or(0.0) / 1000.0).max(0.0);
                        let dur = (parse_f64_field(it.get("durationMs")).unwrap_or(0.0) / 1000.0).max(0.0);
                        let raw_upd = parse_i64_field(it.get("updatedAtMs")).unwrap_or(0);
                        let upd = if raw_upd > 1_000_000_000_000 {
                            raw_upd
                        } else if raw_upd > 1_000_000_000 {
                            raw_upd * 1000
                        } else if raw_upd > 0 {
                            raw_upd
                        } else {
                            (total.min(999).saturating_sub(idx)).max(1) as i64
                        };
                        let entry = WatchProgress {
                            sid: full_sid,
                            plugin_id: pid.to_string(),
                            title: if title.is_empty() { sid_raw.clone() } else { title },
                            cover,
                            ep_index: ep.saturating_sub(1),
                            ep,
                            sec,
                            dur,
                            updated_at_ms: upd,
                            ep_title: Some(format!("第{}集", ep)),
                            ep_group: None,
                        };
                        incoming_entries.push((sid_raw, entry));
                    }
                    let mut s = self.store.write();
                    for (sid_raw, mut entry) in incoming_entries {
                        if let Some(ex) = s.state.history.iter_mut().find(|h| h.sid == entry.sid) {
                            let incoming_title_placeholder =
                                entry.title.trim().is_empty() || entry.title.trim() == sid_raw;
                            let existing_title_placeholder =
                                ex.title.trim().is_empty() || ex.title.trim() == sid_raw;
                            let incoming_wins = if (1..=999).contains(&ex.updated_at_ms)
                                && (1..=999).contains(&entry.updated_at_ms)
                            {
                                true
                            } else {
                                entry.updated_at_ms >= ex.updated_at_ms
                            };
                            if incoming_wins {
                                if incoming_title_placeholder && !existing_title_placeholder {
                                    entry.title = ex.title.clone();
                                }
                                if entry.cover.trim().is_empty() && !ex.cover.trim().is_empty() {
                                    entry.cover = ex.cover.clone();
                                }
                                *ex = entry;
                            } else {
                                if existing_title_placeholder && !incoming_title_placeholder {
                                    ex.title = entry.title;
                                }
                                if ex.cover.trim().is_empty() && !entry.cover.trim().is_empty() {
                                    ex.cover = entry.cover;
                                }
                            }
                        } else {
                            s.state.history.push(entry);
                        }
                        synced_hist += 1;
                    }
                    s.state
                        .history
                        .sort_by(|a, b| b.updated_at_ms.cmp(&a.updated_at_ms));
                    s.state.history.truncate(200);
                    let _ = s.save();
                }
            }
        }

        if plugin
            .manifest
            .capabilities
            .iter()
            .any(|c| c == "accountFavorites")
        {
            if let Ok(raw) = invoke_idj1(
                plugin.clone(),
                script,
                dir,
                "accountFavorites".into(),
                json!({ "page": 1 }),
                self.log_sink(),
            )
            .await
            {
                if let Some(arr) = raw.get("items").and_then(|v| v.as_array()) {
                    let fav_total = arr.len().min(200);
                    let mut incoming_favs: Vec<FavoriteMedia> = Vec::new();
                    for (idx, it) in arr.iter().take(200).enumerate() {
                        let sid_raw = str_field(it.get("id").or_else(|| it.get("seriesId")));
                        let title = str_field(it.get("title"));
                        if sid_raw.is_empty() || title.is_empty() {
                            continue;
                        }
                        let full_sid = format!("{}:{}", pid, sid_raw);
                        let cover =
                            self.proxy_image_if_needed(&plugin, &str_field(it.get("cover")), None, None);
                        let raw_upd = it.get("updatedAtMs").and_then(|v| v.as_i64()).unwrap_or(0);
                        let upd = if raw_upd > 1_000_000_000_000 {
                            raw_upd
                        } else if raw_upd > 1_000_000_000 {
                            raw_upd * 1000
                        } else if raw_upd > 0 {
                            raw_upd
                        } else {
                            (fav_total.min(999).saturating_sub(idx)).max(1) as i64
                        };
                        incoming_favs.push(FavoriteMedia {
                            sid: full_sid,
                            plugin_id: pid.to_string(),
                            title,
                            cover,
                            updated_at_ms: upd,
                        });
                    }
                    let mut s = self.store.write();
                    for fav in incoming_favs.into_iter().rev() {
                        if let Some(ex) = s.state.favorites.iter_mut().find(|f| f.sid == fav.sid) {
                            if ex.cover.trim().is_empty() && !fav.cover.trim().is_empty() {
                                ex.cover = fav.cover;
                            }
                        } else {
                            s.state.favorites.insert(0, fav);
                        }
                        synced_fav += 1;
                    }
                    let _ = s.save();
                }
            }
        }
        let mut synced_playlists = 0usize;
        if plugin
            .manifest
            .capabilities
            .iter()
            .any(|c| c == "accountPlaylists")
        {
            if let Ok((_, script_p, dir_p)) = self.load_plugin_bundle(pid) {
                if let Ok(raw) = invoke_idj1(
                    plugin.clone(),
                    script_p,
                    dir_p,
                    "accountPlaylists".into(),
                    json!({}),
                    self.log_sink(),
                )
                .await
                {
                    let arr = raw
                        .get("items")
                        .and_then(|v| v.as_array())
                        .or_else(|| raw.as_array());
                    if let Some(list) = arr {
                        synced_playlists = list.len();
                    }
                }
            }
        }
        let now_ms = chrono::Utc::now().timestamp_millis();
        let mut note_parts: Vec<String> = Vec::new();
        if synced_hist > 0 {
            note_parts.push(format!("历史 {} 条", synced_hist));
        }
        if synced_fav > 0 {
            note_parts.push(format!("收藏 {} 条", synced_fav));
        }
        if synced_playlists > 0 {
            note_parts.push(format!("云歌单 {} 个", synced_playlists));
        }
        let note = if note_parts.is_empty() {
            "云端数据已是最新".to_string()
        } else {
            format!("已同步 {}", note_parts.join(" · "))
        };
        {
            let mut s = self.store.write();
            if let Some(prof) = s.state.account_profiles.get_mut(pid) {
                prof.last_synced_at_ms = Some(now_ms);
                prof.last_sync_note = note.clone();
                if synced_playlists > 0 {
                    prof.playlist_count = Some(synced_playlists);
                }
            }
            let _ = s.save();
        }
        Ok(json!({
            "historySynced": synced_hist,
            "favoritesSynced": synced_fav,
            "playlistsSynced": synced_playlists,
            "note": note
        }))
    }

    pub(super) async fn run_account_report_progress(
        &self,
        pid: &str,
        arg: Value,
    ) -> Result<Value, (String, String)> {
        if !self.store.read().state.account_profiles.contains_key(pid) {
            return Ok(json!({ "skipped": true }));
        }
        let (plugin, script, dir) = self.load_plugin_bundle(pid)?;
        if !plugin
            .manifest
            .capabilities
            .iter()
            .any(|c| c == "accountReportProgress")
        {
            return Ok(json!({ "skipped": true }));
        }
        let ep_num = arg
            .get("episodeNumber")
            .and_then(|v| v.as_u64().or_else(|| v.as_str().and_then(|s| s.parse().ok())))
            .unwrap_or(0);
        let sink = self.log_sink();
        match invoke_idj1(
            plugin,
            script,
            dir,
            "accountReportProgress".into(),
            arg,
            sink.clone(),
        )
        .await
        {
            Ok(val) => {
                let ok = val.get("ok").and_then(|v| v.as_bool()).unwrap_or(false);
                let msg = str_field(val.get("message"));
                let note = if ok {
                    if msg.is_empty() && ep_num > 0 {
                        format!("已同步第 {} 集", ep_num)
                    } else {
                        msg.clone()
                    }
                } else if !msg.is_empty() {
                    format!("同步未生效（{}）", msg)
                } else {
                    String::new()
                };
                if !ok {
                    (sink)(
                        pid,
                        "WARN",
                        &format!(
                            "上报播放进度未生效：{}",
                            if msg.is_empty() { "ok=false" } else { msg.as_str() }
                        ),
                    );
                }
                if !note.is_empty() {
                    let now_ms = chrono::Utc::now().timestamp_millis();
                    let mut s = self.store.write();
                    if let Some(prof) = s.state.account_profiles.get_mut(pid) {
                        prof.last_sync_note = note.clone();
                        if ok {
                            prof.last_synced_at_ms = Some(now_ms);
                        }
                    }
                    let _ = s.save();
                }
                Ok(json!({ "ok": ok, "message": msg, "note": note }))
            }
            Err((code, err)) => {
                (sink)(pid, "WARN", &format!("上报播放进度失败：{} {}", code, err));
                Ok(json!({ "ok": false, "code": code, "message": err }))
            }
        }
    }

    pub(super) async fn run_account_set_favorite(
        &self,
        pid: &str,
        arg: Value,
    ) -> Result<Value, (String, String)> {
        if !self.store.read().state.account_profiles.contains_key(pid) {
            return Ok(json!({ "skipped": true }));
        }
        let (plugin, script, dir) = self.load_plugin_bundle(pid)?;
        if !plugin
            .manifest
            .capabilities
            .iter()
            .any(|c| c == "accountSetFavorite")
        {
            return Ok(json!({ "skipped": true }));
        }
        let _ = invoke_idj1(
            plugin,
            script,
            dir,
            "accountSetFavorite".into(),
            arg,
            self.log_sink(),
        )
        .await;
        Ok(json!({ "ok": true }))
    }

    pub(super) async fn run_account_logout(&self, pid: &str) -> Result<Value, (String, String)> {
        let plugin_dir = self.store.read().plugin_dir(pid);
        if let Ok((plugin, script, dir)) = self.load_plugin_bundle(pid) {
            if plugin.manifest.capabilities.iter().any(|c| c == "accountLogout") {
                let _ = invoke_idj1(
                    plugin,
                    script,
                    dir.clone(),
                    "accountLogout".into(),
                    json!({}),
                    self.log_sink(),
                )
                .await;
            }
            clear_plugin_cookies(&dir);
        } else {
            // Cookie cleanup must still happen if the installed bundle is missing
            // or malformed; otherwise restoring the same plugin ID revives its jar.
            clear_plugin_cookies(&plugin_dir);
        }
        let mut s = self.store.write();
        s.state.account_profiles.remove(pid);
        if let Some(pl) = s.state.plugins.iter_mut().find(|p| p.id == pid) {
            pl.cached_categories.clear();
        }
        s.save().map_err(|e| ("E_INTERNAL".into(), e))?;
        Ok(json!(true))
    }
}
