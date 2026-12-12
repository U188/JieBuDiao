use super::helpers::{opt_str_field, str_field, str_vec};
use super::CoreEngine;
use crate::maccms_tvbox::{cms_site_key, normalize_maccms_api};
use crate::models::{
    AppSettings, HomeFolderConfig, InstalledPlugin, MacCmsSite, MediaItem, PluginArchive, PluginManifest,
    PluginSubscription, PluginType,
};
use crate::plugin_runtime::{cookie_header_for_url, load_plugin_cookies};
use crate::proxy::{cover_pipeline_required, ProxyTicket};
use crate::security::{is_blocked_private_host, plugin_directory_name, validate_manifest};
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::path::PathBuf;
use url::Url;

// ---------- 顶栏自动组（manifest homeGroup） ----------

fn home_group_registry(key: &str, declared: Option<&str>) -> (String, String) {
    match key {
        "uhd" => ("4K".into(), "film".into()),
        "live" => ("直播".into(), "live".into()),
        "shortdrama" => ("短剧".into(), "bolt".into()),
        "comic" => ("漫画".into(), "folder".into()),
        "video" => ("影视".into(), "film".into()),
        "cms" => ("采集站".into(), "server".into()),
        _ => (
            declared.map(str::to_string).unwrap_or_else(|| key.to_string()),
            "folder".into(),
        ),
    }
}

fn remove_from_auto_folder(settings: &mut AppSettings, plugin_id: &str, key: &str) {
    if let Some(pos) = settings
        .home_folders
        .iter()
        .position(|f| f.group_key.as_deref() == Some(key))
    {
        let folder = &mut settings.home_folders[pos];
        folder.source_keys.retain(|k| k != plugin_id);
        if folder.source_keys.is_empty() {
            let gone = settings.home_folders.remove(pos);
            let tok = format!("folder:{}", gone.id);
            settings.home_source_order.retain(|t| t != &tok);
        }
    }
}

/// 安装/更新后把插件放入其声明的顶栏自动组；无声明时仅在改组时做迁出。不做每启动纠偏，
/// 因此用户手动移出、改名、排序都不会被下一次安装逻辑覆盖。
pub(crate) fn apply_home_group_on_install(
    settings: &mut AppSettings,
    prev: Option<&PluginManifest>,
    new_manifest: &PluginManifest,
    plugin_id: &str,
) {
    let old_key = prev.and_then(|m| m.home_group_key());
    let new_decl = new_manifest.home_group_decl();
    let new_key = new_decl.as_ref().map(|(k, _)| k.clone());
    if prev.is_some() && old_key == new_key {
        return;
    }
    if let Some(old) = &old_key {
        if Some(old) != new_key.as_ref() {
            remove_from_auto_folder(settings, plugin_id, old);
        }
    }
    let Some((key, label)) = new_decl else { return };
    if settings.dismissed_home_groups.iter().any(|k| k == &key) {
        return;
    }
    // 已在任意（手工）文件夹中时不抢：用户归属优先于自动组。
    if settings
        .home_folders
        .iter()
        .any(|f| f.source_keys.iter().any(|k| k == plugin_id))
    {
        return;
    }
    if let Some(folder) = settings
        .home_folders
        .iter_mut()
        .find(|f| f.group_key.as_deref() == Some(key.as_str()))
    {
        if !folder.source_keys.iter().any(|k| k == plugin_id) {
            folder.source_keys.push(plugin_id.to_string());
        }
    } else {
        let (name, icon) = home_group_registry(&key, label.as_deref());
        let fid = format!("f_grp_{key}");
        settings.home_folders.push(HomeFolderConfig {
            id: fid.clone(),
            name,
            icon,
            source_keys: vec![plugin_id.to_string()],
            last_active_key: Some(plugin_id.to_string()),
            locked: false,
            group_key: Some(key.clone()),
        });
        let tok = format!("folder:{fid}");
        if !settings.home_source_order.iter().any(|t| t == &tok) {
            settings.home_source_order.push(tok);
        }
    }
    settings.hidden_home_sources.retain(|k| k != plugin_id);
}

pub(crate) fn leave_home_groups_on_uninstall(settings: &mut AppSettings, plugin_id: &str) {
    let mut removed_tokens: Vec<String> = Vec::new();
    let mut i = 0;
    while i < settings.home_folders.len() {
        let (empty, fid) = {
            let f = &mut settings.home_folders[i];
            f.source_keys.retain(|k| k != plugin_id);
            (f.source_keys.is_empty(), f.id.clone())
        };
        if empty {
            settings.home_folders.remove(i);
            removed_tokens.push(format!("folder:{fid}"));
        } else {
            i += 1;
        }
    }
    if !removed_tokens.is_empty() {
        settings
            .home_source_order
            .retain(|t| !removed_tokens.iter().any(|r| r == t));
    }
}

impl CoreEngine {
    // ==================== Image Proxy Helper ====================

    pub(super) fn plugin_dir_path(&self, plugin_id: &str) -> PathBuf {
        self.plugins_dir.join(plugin_directory_name(plugin_id))
    }

    pub(crate) fn proxy_image_if_needed(
        &self,
        plugin: &InstalledPlugin,
        raw_url: &str,
        headers_val: Option<&Value>,
        transform_val: Option<&Value>,
    ) -> String {
        let u = raw_url.trim();
        if u.is_empty() || (!u.starts_with("http://") && !u.starts_with("https://")) {
            return u.to_string();
        }
        let mut headers = HashMap::new();
        if let Some(obj) = headers_val.and_then(|v| v.as_object()) {
            for (k, v) in obj {
                if let Some(vs) = v.as_str() {
                    headers.insert(k.clone(), vs.to_string());
                }
            }
        }
        let transform = transform_val.filter(|v| v.is_object()).cloned();
        let dir = self.plugin_dir_path(&plugin.id);
        let cookies = load_plugin_cookies(&dir);
        if !cookies.is_empty() {
            if let Ok(parsed) = Url::parse(u) {
                let share = plugin.manifest.permissions.cookie_share.as_deref().unwrap_or(&[]);
                if let Some(ck) = cookie_header_for_url(&cookies, &parsed, share) {
                    headers.entry("Cookie".to_string()).or_insert(ck);
                }
            }
        }
        // Anti-hotlink protection on Music / Comic CDNs rejects default Dart UA without browser UA/Referer.
        let lower_u = u.to_ascii_lowercase();
        let needs_anti_hotlink = plugin.manifest.kind == PluginType::Music
            || plugin.manifest.kind == PluginType::Comic
            || lower_u.contains("music.126.net")
            || lower_u.contains(".126.net/")
            || lower_u.contains("y.gtimg.cn")
            || lower_u.contains("kugou.com")
            || lower_u.contains("kgimg.com");
        if needs_anti_hotlink {
            if !headers.keys().any(|k| k.eq_ignore_ascii_case("user-agent")) {
                // Use Chromium desktop UA instead of Safari UA so dynamic CDNs never negotiate HEIC.
                headers.insert(
                    "User-Agent".to_string(),
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36".to_string(),
                );
            }
            if lower_u.contains("126.net") {
                headers
                    .entry("Referer".to_string())
                    .or_insert_with(|| "https://music.163.com/".to_string());
            } else if lower_u.contains("gtimg.cn") || lower_u.contains("qq.com") {
                headers
                    .entry("Referer".to_string())
                    .or_insert_with(|| "https://y.qq.com/".to_string());
            } else if lower_u.contains("kugou") || lower_u.contains("kgimg") {
                headers
                    .entry("Referer".to_string())
                    .or_insert_with(|| "https://www.kugou.com/".to_string());
            }
        }
        let needs_cover_crypto = cover_pipeline_required(&lower_u);
        let force_proxy = crate::net_proxy::should_proxy_external_media();
        if headers.is_empty() && transform.is_none() && !needs_cover_crypto && !force_proxy {
            return u.to_string();
        }
        self.proxy.register_image(ProxyTicket {
            url: u.to_string(),
            headers,
            format: "image".into(),
            image_transform: transform,
            ..Default::default()
        })
    }

    pub(crate) fn proxy_plain_external_image_if_needed(&self, raw_url: &str) -> String {
        let u = raw_url.trim();
        if u.is_empty()
            || (!u.starts_with("http://") && !u.starts_with("https://"))
            || u.starts_with("http://127.0.0.1:")
            || u.starts_with("http://localhost:")
        {
            return u.to_string();
        }
        if !cover_pipeline_required(u) && !crate::net_proxy::should_proxy_external_media() {
            return u.to_string();
        }
        self.proxy.register_image(ProxyTicket {
            url: u.to_string(),
            format: "image".into(),
            ..Default::default()
        })
    }

    pub(super) fn decorate_history_covers(
        &self,
        plugins: &[InstalledPlugin],
        rows: &[crate::models::WatchProgress],
    ) -> Vec<crate::models::WatchProgress> {
        rows.iter()
            .map(|r| {
                let mut next = r.clone();
                if !next.cover.is_empty() && !next.cover.starts_with("http://127.0.0.1:") {
                    if let Some(pl) = plugins.iter().find(|p| p.id == next.plugin_id) {
                        next.cover = self.proxy_image_if_needed(pl, &next.cover, None, None);
                    } else {
                        next.cover = self.proxy_plain_external_image_if_needed(&next.cover);
                    }
                }
                next
            })
            .collect()
    }

    pub(super) fn decorate_favorite_covers(
        &self,
        plugins: &[InstalledPlugin],
        rows: &[crate::models::FavoriteMedia],
    ) -> Vec<crate::models::FavoriteMedia> {
        rows.iter()
            .map(|r| {
                let mut next = r.clone();
                if !next.cover.is_empty() && !next.cover.starts_with("http://127.0.0.1:") {
                    if let Some(pl) = plugins.iter().find(|p| p.id == next.plugin_id) {
                        next.cover = self.proxy_image_if_needed(pl, &next.cover, None, None);
                    } else {
                        next.cover = self.proxy_plain_external_image_if_needed(&next.cover);
                    }
                }
                next
            })
            .collect()
    }

    pub(super) fn normalize_media_items(
        &self,
        val: Option<&Value>,
        plugin: &InstalledPlugin,
    ) -> Vec<MediaItem> {
        let mut out = Vec::new();
        let mut seen = HashSet::new();
        if let Some(arr) = val.and_then(|v| v.as_array()) {
            for x in arr {
                let id = str_field(x.get("id"));
                let title = str_field(x.get("title"));
                if id.is_empty() || title.is_empty() {
                    continue;
                }
                {
                    let mut texts = vec![title.clone(), str_field(x.get("subtitle")), str_field(x.get("remarks"))];
                    texts.extend(str_vec(x.get("tags")));
                    if crate::content_filter::is_blocked(&texts) {
                        continue;
                    }
                }
                if !seen.insert(id.clone()) {
                    continue;
                }
                let raw_cover = str_field(x.get("cover"));
                let cover = self.proxy_image_if_needed(
                    plugin,
                    &raw_cover,
                    x.get("coverHeaders"),
                    x.get("coverTransform"),
                );
                let remarks = str_field(x.get("remarks"));
                let subtitle = opt_str_field(x.get("subtitle")).or_else(|| {
                    if !remarks.is_empty() {
                        Some(remarks.clone())
                    } else {
                        None
                    }
                });
                let score = match x.get("score") {
                    Some(Value::String(s)) if !s.trim().is_empty() => Some(s.trim().to_string()),
                    Some(Value::Number(n)) => Some(n.to_string()),
                    _ => None,
                };
                out.push(MediaItem {
                    id,
                    plugin_id: plugin.id.clone(),
                    title,
                    cover,
                    remarks,
                    subtitle,
                    score,
                    year: opt_str_field(x.get("year")),
                    rank: x.get("rank").and_then(|v| v.as_i64()).map(|n| n as i32),
                    play_count: opt_str_field(x.get("playCount").or_else(|| x.get("hotText"))),
                    episode_count: x
                        .get("episodeCount")
                        .or_else(|| x.get("totalEps"))
                        .and_then(|v| v.as_i64())
                        .map(|n| n as i32),
                    is_new: x.get("isNew").and_then(|v| v.as_bool()).unwrap_or(false),
                    orientation: opt_str_field(x.get("orientation")),
                    tags: str_vec(x.get("tags")),
                    actors: str_vec(x.get("actors")),
                    badges: str_vec(x.get("badges")),
                    kind: Some(plugin.manifest.kind.clone()),
                });
            }
        }
        out
    }

    // ==================== Plugin Install / Subscription ====================

    pub(super) fn install_plugin_archive_text(
        &self,
        text: &str,
        origin_url: Option<String>,
    ) -> Result<Value, (String, String)> {
        let archive: PluginArchive = serde_json::from_str(text)
            .map_err(|e| ("E_PARSE".into(), format!("无效的 .idjplugin JSON：{}", e)))?;
        let errs = validate_manifest(&archive.manifest, &archive.files);
        if !errs.is_empty() {
            return Err(("E_MANIFEST".into(), errs.join("；")));
        }
        let id = archive.manifest.id.clone();
        let mut s = self.store.write();
        let prev = s.state.plugins.iter().find(|p| p.id == id).cloned();
        let prev_enabled = prev.as_ref().map(|p| p.enabled).unwrap_or(true);
        let prev_settings = prev.as_ref().map(|p| p.settings.clone()).unwrap_or_default();
        let prev_extra_domains = prev.as_ref().map(|p| p.extra_domains.clone()).unwrap_or_default();
        let prev_origin = prev.as_ref().and_then(|p| p.origin_url.clone());
        s.write_plugin_files(&id, text, &archive.files)
            .map_err(|e| ("E_IO".into(), e))?;
        let installed = InstalledPlugin {
            id: id.clone(),
            manifest: archive.manifest,
            enabled: prev_enabled,
            origin_url: origin_url.or(prev_origin),
            settings: prev_settings,
            extra_domains: prev_extra_domains,
            cached_categories: Vec::new(),
            installed_at_ms: chrono::Utc::now().timestamp_millis(),
            last_latency_ms: None,
            last_error: None,
        };
        s.state.plugins.retain(|p| p.id != id);
        s.state.plugins.push(installed.clone());
        let prev_manifest = prev.as_ref().map(|p| p.manifest.clone());
        apply_home_group_on_install(
            &mut s.state.settings,
            prev_manifest.as_ref(),
            &installed.manifest,
            &id,
        );
        s.save().map_err(|e| ("E_INTERNAL".into(), e))?;
        self.push_log(
            &id,
            "OK",
            &format!(
                "安装插件 {} v{}",
                installed.manifest.name, installed.manifest.version
            ),
        );
        Ok(json!({ "installed": [installed] }))
    }

    pub(super) async fn install_from_url(&self, url_str: &str) -> Result<Value, (String, String)> {
        let parsed =
            Url::parse(url_str).map_err(|_| ("E_PARSE".into(), "请输入有效的 HTTP/HTTPS 链接".into()))?;
        let allow_insecure = self.store.read().state.settings.allow_insecure_plugin_urls;
        if !allow_insecure && is_blocked_private_host(parsed.host_str().unwrap_or("")) {
            return Err(("E_PERMISSION".into(), "禁止从本机或内网地址导入插件".into()));
        }
        let client = crate::net_proxy::apply_proxy_policy(
            reqwest::Client::builder()
                .connect_timeout(std::time::Duration::from_secs(10))
                .timeout(std::time::Duration::from_secs(25)),
        )
        .build()
        .map_err(|e| ("E_INTERNAL".into(), e.to_string()))?;
        let text = client
            .get(parsed.clone())
            .send()
            .await
            .map_err(|e| ("E_NETWORK".into(), e.to_string()))?
            .text()
            .await
            .map_err(|e| ("E_NETWORK".into(), e.to_string()))?;

        let val: Value = serde_json::from_str(&text)
            .map_err(|e| ("E_PARSE".into(), format!("远端内容不是有效 JSON：{}", e)))?;

        // Case 1: Single `.idjplugin` archive
        if val.get("manifest").is_some() && val.get("files").is_some() {
            return self.install_plugin_archive_text(&text, Some(url_str.to_string()));
        }
        // Case 2: Single `manifest.json`
        if val.get("schema").is_some() && val.get("entry").is_some() {
            let manifest: PluginManifest =
                serde_json::from_value(val).map_err(|e| ("E_MANIFEST".into(), e.to_string()))?;
            let entry_url = parsed
                .join(&manifest.entry)
                .map_err(|e| ("E_PARSE".into(), e.to_string()))?;
            let script = client
                .get(entry_url)
                .send()
                .await
                .map_err(|e| ("E_NETWORK".into(), e.to_string()))?
                .text()
                .await
                .map_err(|e| ("E_NETWORK".into(), e.to_string()))?;
            let mut files = HashMap::new();
            files.insert(manifest.entry.clone(), script);
            let archive = PluginArchive { manifest, files };
            let arch_text =
                serde_json::to_string(&archive).map_err(|e| ("E_INTERNAL".into(), e.to_string()))?;
            return self.install_plugin_archive_text(&arch_text, Some(url_str.to_string()));
        }
        // Case 3: Subscription JSON `{ name, plugins: [...], cms: [...] }`
        if val.get("plugins").and_then(|v| v.as_array()).is_some()
            || val.get("cms").and_then(|v| v.as_array()).is_some()
        {
            let sub_name = val
                .get("name")
                .and_then(|v| v.as_str())
                .unwrap_or("插件订阅")
                .to_string();
            let mut installed_list = Vec::new();
            if let Some(plugins_arr) = val.get("plugins").and_then(|v| v.as_array()) {
                for entry in plugins_arr {
                    let murl = entry
                        .get("manifest")
                        .or_else(|| entry.get("url"))
                        .and_then(|v| v.as_str())
                        .unwrap_or("");
                    if murl.is_empty() {
                        continue;
                    }
                    if let Ok(full_u) = parsed.join(murl) {
                        if let Ok(res) = Box::pin(self.install_from_url(full_u.as_str())).await {
                            if let Some(arr) = res.get("installed").and_then(|v| v.as_array()) {
                                installed_list.extend(arr.clone());
                            }
                        }
                    }
                }
            }
            let mut cms_added = 0usize;
            if let Some(cms_arr) = val.get("cms").and_then(|v| v.as_array()) {
                let mut s = self.store.write();
                let allow_insecure = s.state.settings.allow_insecure_plugin_urls;
                for c in cms_arr {
                    let api = normalize_maccms_api(&str_field(c.get("api")));
                    let Ok(u) = Url::parse(&api) else { continue };
                    if !allow_insecure && is_blocked_private_host(u.host_str().unwrap_or("")) {
                        continue;
                    }
                    let raw_key = str_field(c.get("key"));
                    let key = if raw_key.is_empty() {
                        cms_site_key(&api)
                    } else {
                        raw_key
                    };
                    if s.state
                        .maccms_sites
                        .iter()
                        .any(|x| x.key == key || normalize_maccms_api(&x.api) == api)
                    {
                        continue;
                    }
                    let name = str_field(c.get("name"));
                    s.state.maccms_sites.push(MacCmsSite {
                        key,
                        name: if name.is_empty() {
                            u.host_str().unwrap_or("采集站").to_string()
                        } else {
                            name
                        },
                        api,
                        adult: c.get("adult").and_then(|v| v.as_bool()).unwrap_or(false),
                        enabled: true,
                        origin: Some(sub_name.clone()),
                    });
                    cms_added += 1;
                }
                let _ = s.save();
            }
            {
                let mut s = self.store.write();
                s.state.subscriptions.retain(|x| x.url != url_str);
                s.state.subscriptions.push(PluginSubscription {
                    url: url_str.to_string(),
                    name: sub_name,
                    updated_at_ms: chrono::Utc::now().timestamp_millis(),
                    plugin_count: installed_list.len(),
                    cms_count: cms_added,
                });
                let _ = s.save();
            }
            return Ok(json!({ "installed": installed_list, "cmsAdded": cms_added }));
        }
        Err(("E_PARSE".into(), "无法识别的插件或订阅格式".into()))
    }

    pub(crate) fn load_plugin_bundle(
        &self,
        pid: &str,
    ) -> Result<(InstalledPlugin, String, PathBuf), (String, String)> {
        let s = self.store.read();
        let pl = s
            .state
            .plugins
            .iter()
            .find(|x| x.id == pid)
            .cloned()
            .ok_or(("E_NOT_FOUND".into(), format!("插件 {} 不存在", pid)))?;
        let script = s.read_plugin_entry(&pl).map_err(|e| ("E_IO".into(), e))?;
        let dir = s.plugin_dir(&pl.id);
        Ok((pl, script, dir))
    }
}

#[cfg(test)]
mod home_group_apply_tests {
    use super::*;

    fn manifest(group: Option<Value>) -> PluginManifest {
        let mut v = serde_json::json!({
            "schema": 1, "id": "com.example.x", "name": "X", "version": "1.0.0",
            "author": {"name": "t"}, "type": "live", "adult": false,
            "minAppVersion": "1.0", "entry": "main.js",
            "permissions": {"http": ["example.com"]},
            "capabilities": ["play"],
        });
        if let Some(g) = group {
            v["homeGroup"] = g;
        }
        serde_json::from_value(v).unwrap()
    }

    #[test]
    fn fresh_install_creates_deterministic_group_and_uninstall_cleans() {
        let mut settings = AppSettings::default();
        settings.hidden_home_sources = vec!["p1".into()];
        let m = manifest(Some(json!({"key": "live", "label": "直播"})));
        apply_home_group_on_install(&mut settings, None, &m, "p1");
        assert_eq!(settings.home_folders.len(), 1);
        let f = &settings.home_folders[0];
        assert_eq!(f.id, "f_grp_live");
        assert_eq!(f.name, "直播");
        assert_eq!(f.group_key.as_deref(), Some("live"));
        assert_eq!(f.source_keys, vec!["p1".to_string()]);
        assert!(settings.home_source_order.contains(&"folder:f_grp_live".to_string()));
        assert!(settings.hidden_home_sources.is_empty());
        // 第二个同组插件进入同一组。
        apply_home_group_on_install(&mut settings, None, &m, "p2");
        assert_eq!(settings.home_folders.len(), 1);
        assert_eq!(settings.home_folders[0].source_keys.len(), 2);
        // 卸载清理：组变空被删除、order token 清理。
        leave_home_groups_on_uninstall(&mut settings, "p1");
        assert_eq!(settings.home_folders[0].source_keys, vec!["p2".to_string()]);
        leave_home_groups_on_uninstall(&mut settings, "p2");
        assert!(settings.home_folders.is_empty());
        assert!(settings.home_source_order.iter().all(|t| t != "folder:f_grp_live"));
    }

    #[test]
    fn dismissed_and_manual_folder_win_over_auto_group() {
        let mut settings = AppSettings::default();
        settings.dismissed_home_groups = vec!["live".into()];
        let m = manifest(Some(json!("live")));
        apply_home_group_on_install(&mut settings, None, &m, "p1");
        assert!(settings.home_folders.is_empty());
        settings.dismissed_home_groups.clear();
        settings.home_folders.push(HomeFolderConfig {
            id: "f_manual".into(),
            name: "我的".into(),
            icon: "folder".into(),
            source_keys: vec!["p1".into()],
            last_active_key: Some("p1".into()),
            locked: false,
            group_key: None,
        });
        apply_home_group_on_install(&mut settings, None, &m, "p1");
        assert_eq!(settings.home_folders.len(), 1);
        assert_eq!(settings.home_folders[0].id, "f_manual");
    }

    #[test]
    fn update_changing_group_migrates_and_same_key_is_noop() {
        let mut settings = AppSettings::default();
        let v1 = manifest(Some(json!("live")));
        apply_home_group_on_install(&mut settings, None, &v1, "p1");
        // 同 key 更新：用户手动移出后不应被拉回。
        settings.home_folders[0].source_keys.clear();
        apply_home_group_on_install(&mut settings, Some(&v1), &v1, "p1");
        assert!(settings.home_folders[0].source_keys.is_empty());
        // 改组：从旧自动组迁到新组。
        let v2 = manifest(Some(json!({"key": "uhd", "label": "4K"})));
        settings.home_folders[0].source_keys.push("p1".into());
        apply_home_group_on_install(&mut settings, Some(&v1), &v2, "p1");
        assert!(settings
            .home_folders
            .iter()
            .any(|f| f.group_key.as_deref() == Some("uhd") && f.source_keys == vec!["p1".to_string()]));
        assert!(settings
            .home_folders
            .iter()
            .all(|f| f.group_key.as_deref() != Some("live")));
        // 无声明插件：不建组。
        let plain = manifest(None);
        apply_home_group_on_install(&mut settings, None, &plain, "p9");
        assert!(settings.home_folders.iter().all(|f| !f.source_keys.iter().any(|k| k == "p9")));
    }
}
