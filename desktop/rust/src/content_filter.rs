//! 宿主内容过滤：对所有插件 / 采集站结果生效，插件无法关闭。与 Android/iOS `ContentFilter` 1:1。
//! 默认词表只是种子；用户在设置里维护的词表通过 [`update`] 推入（启动时、每次保存后）。

use once_cell::sync::Lazy;
use parking_lot::RwLock;
use regex::{Regex, RegexBuilder};

pub const DEFAULT_CJK: &[&str] = &["未成年", "幼女", "幼童", "幼儿", "幼児", "儿童", "兒童", "萝莉", "蘿莉", "ロリ", "ショタ", "正太", "小学生", "小學生",
    "中学生", "中學生", "初中", "女子中学", "女子小学", "童女", "炼铜", "煉銅", "女高中生", "高中生", "女子校生", "女子高生", "女子中学生", "学生妹", "學生妹", "JK制服"];
pub const DEFAULT_LATIN: &[&str] = &["loli", "lolis", "lolicon", "shota", "shotacon", "toddler", "toddlers", "underage", "under age", "preteen", "pre teen",
    "child", "children", "kid", "kids", "minor", "minors", "jailbait", "elementary school", "middle school", "junior high",
    "schoolgirl", "schoolgirls", "school girl", "school girls", "schoolboy", "school boy", "jk", "jc", "teen", "teens", "age regression",
    "high school girl", "highschool girl", "joshikousei", "joshi kousei", "jogakusei", "jogakuin", "joshikou", "joshi chuugakusei", "little girl", "little boy"];

pub fn default_cjk() -> Vec<String> { DEFAULT_CJK.iter().map(|s| s.to_string()).collect() }
pub fn default_latin() -> Vec<String> { DEFAULT_LATIN.iter().map(|s| s.to_string()).collect() }

struct Rules {
    cjk_lower: Vec<String>,
    /// 每个拉丁词一个正则；空表 = 不匹配任何内容。
    latin: Vec<Regex>,
}

impl Rules {
    fn new(cjk: &[String], latin: &[String]) -> Self {
        let cjk_lower = normalize(cjk).into_iter().map(|w| w.to_lowercase()).collect();
        let latin = normalize(latin)
            .iter()
            .filter_map(|w| {
                let pat = w.split_whitespace().map(regex::escape).collect::<Vec<_>>().join(r"\s+");
                RegexBuilder::new(&pat).case_insensitive(true).build().ok()
            })
            .collect();
        Rules { cjk_lower, latin }
    }

    fn is_blocked<S: AsRef<str>>(&self, texts: &[S]) -> bool {
        for t in texts {
            let t = t.as_ref();
            if t.is_empty() {
                continue;
            }
            let s = t.replace(['-', '_'], " ");
            let lower = s.to_lowercase();
            if self.cjk_lower.iter().any(|w| lower.contains(w.as_str())) {
                return true;
            }
            if self.latin.iter().any(|re| latin_hit(re, &s)) {
                return true;
            }
        }
        false
    }
}

static RULES: Lazy<RwLock<Rules>> = Lazy::new(|| RwLock::new(Rules::new(&default_cjk(), &default_latin())));

pub fn update(cjk: &[String], latin: &[String]) {
    *RULES.write() = Rules::new(cjk, latin);
}

fn is_word_char(c: Option<char>) -> bool {
    c.map_or(false, |c| c.is_ascii_alphanumeric())
}

/// 整词匹配：等价于 `(?<![a-z0-9])word(?![a-z0-9])`（Rust regex 无 lookbehind，手动检查边界）。
fn latin_hit(re: &Regex, s: &str) -> bool {
    let mut start = 0;
    while start <= s.len() {
        let Some(m) = re.find_at(s, start) else { return false };
        let before = s[..m.start()].chars().next_back();
        let after = s[m.end()..].chars().next();
        if !is_word_char(before) && !is_word_char(after) {
            return true;
        }
        // 从匹配起点的下一个字符继续，允许重叠
        start = m.start() + s[m.start()..].chars().next().map_or(1, |c| c.len_utf8());
    }
    false
}

pub fn is_blocked<S: AsRef<str>>(texts: &[S]) -> bool {
    RULES.read().is_blocked(texts)
}

/// 去首尾空白、去空项、忽略大小写去重，保留首次出现的写法与顺序。
pub fn normalize(words: &[String]) -> Vec<String> {
    let mut seen = std::collections::HashSet::new();
    let mut out = Vec::new();
    for w in words {
        let s = w.trim();
        if s.is_empty() || !seen.insert(s.to_lowercase()) {
            continue;
        }
        out.push(s.to_string());
    }
    out
}

/// 一行一个词；逗号 / 、 / | / ; 也可作分隔符。
pub fn parse(text: &str) -> Vec<String> {
    let parts: Vec<String> = text
        .split(['\n', ',', '，', '、', '|', ';', '；'])
        .map(|s| s.to_string())
        .collect();
    normalize(&parts)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn v(x: &[&str]) -> Vec<String> { x.iter().map(|s| s.to_string()).collect() }

    #[test]
    fn shipped_defaults_still_block_minors() {
        let rules = Rules::new(&default_cjk(), &default_latin());
        assert!(rules.is_blocked(&["Loli Collection"]));
        assert!(rules.is_blocked(&["萝莉"]));
        assert!(!rules.is_blocked(&["Secret Class"]));
    }

    #[test]
    fn user_words_apply_immediately_and_can_be_removed() {
        let mut rules = Rules::new(&v(&["自定义中文词"]), &v(&["customword"]));
        assert!(rules.is_blocked(&["这是自定义中文词标题"]));
        assert!(rules.is_blocked(&["a customword b"]));
        rules = Rules::new(&default_cjk(), &default_latin());
        assert!(!rules.is_blocked(&["这是自定义中文词标题"]));
        assert!(!rules.is_blocked(&["a customword b"]));
        assert!(rules.is_blocked(&["萝莉"]));
    }

    #[test]
    fn empty_lists_do_not_match_everything() {
        let rules = Rules::new(&[], &[]);
        assert!(!rules.is_blocked(&["任何标题 / Anything"]));
    }

    #[test]
    fn parse_accepts_lines_and_commas() {
        assert_eq!(parse("loli\n正太，joshi kousei\n\n"), v(&["loli", "正太", "joshi kousei"]));
        assert_eq!(parse("JK制服\njk\nJK制服"), v(&["JK制服", "jk"]));
    }

    #[test]
    fn latin_matches_whole_words_only() {
        let rules = Rules::new(&[], &v(&["jk"]));
        assert!(rules.is_blocked(&["JK 制服少女"]));
        assert!(!rules.is_blocked(&["jkl"]));
    }

    #[test]
    fn longer_word_not_shadowed_by_prefix() {
        let rules = Rules::new(&default_cjk(), &default_latin());
        assert!(rules.is_blocked(&["hot teens"]));
        assert!(rules.is_blocked(&["school-girl_story"]));
        assert!(!rules.is_blocked(&["canteen"]));
    }
}
