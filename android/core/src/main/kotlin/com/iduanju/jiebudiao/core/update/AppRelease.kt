package com.iduanju.jiebudiao.core.update

import com.iduanju.jiebudiao.core.util.NetGuard
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray

/** One Android build published as a GitHub release (legacy tag `v<x.y.z>-android` or unified tag `v<x.y.z>-release`, one .apk asset). */
data class AppRelease(
    val tag: String,
    val version: List<Int>,
    val name: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    /** Lower-case hex SHA-256 from the asset's `digest` ("sha256:…"), when GitHub provides it. */
    val sha256: String?,
    val htmlUrl: String,
    val publishedAt: String = "",
) {
    /** "1.5.4", or "1.5b15" for a beta version (see [parseVersion]'s -1 sentinel). */
    val versionName: String
        get() {
            val betaAt = version.indexOf(BETA_SENTINEL)
            return if (betaAt < 0) version.joinToString(".")
            else version.subList(0, betaAt).joinToString(".") + "b" + version.getOrElse(betaAt + 1) { 0 }
        }

    companion object {
        const val REPO = "U188/JieBuDiao"
        const val API = "https://api.github.com/repos/$REPO/releases?per_page=30"
        val MIRROR_PRESETS = listOf("https://gh-proxy.com/", "https://ghfast.top/")
        private val GITHUB_HOSTS = setOf(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "raw.githubusercontent.com",
        )

        /**
         * Normalizes a user-supplied GitHub mirror prefix (e.g. `https://gh-proxy.com/#` → `https://gh-proxy.com/`).
         * Returns null for blank input (direct GitHub); throws [IllegalArgumentException] for non-HTTPS/private/credentialed URLs.
         */
        fun normalizeMirrorPrefix(raw: String): String? {
            val cleaned = raw.trim().trimEnd('#').trim()
            if (cleaned.isEmpty()) return null
            val u = cleaned.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("更新加速镜像地址格式无效（需以 https:// 开头）")
            if (u.scheme != "https" || u.port != 443 ||
                u.encodedUsername.isNotEmpty() || u.encodedPassword.isNotEmpty() ||
                u.query != null || u.fragment != null ||
                u.host.isEmpty() || NetGuard.isIPLiteral(u.host)
            ) {
                throw IllegalArgumentException("更新加速镜像仅支持无凭证的公网 https:// 域名（443 端口）")
            }
            val base = u.toString()
            return if (base.endsWith("/")) base else "$base/"
        }

        /** Rewrites official GitHub URLs through a validated [mirrorPrefix]; non-GitHub URLs are left untouched. */
        fun applyMirror(targetUrl: String, mirrorPrefix: String?): String {
            val prefix = mirrorPrefix?.takeIf { it.isNotBlank() } ?: return targetUrl
            val u = targetUrl.toHttpUrlOrNull() ?: return targetUrl
            if (!u.isHttps || u.host.lowercase() !in GITHUB_HOSTS) return targetUrl
            val norm = if (prefix.endsWith("/")) prefix else "$prefix/"
            return norm + targetUrl
        }

        fun mirrorHost(mirrorPrefix: String?): String =
            mirrorPrefix?.toHttpUrlOrNull()?.host.orEmpty()

        /** Marks a beta suffix inside a parsed version: "v1.5b15" → [1, 5, -1, 15]. */
        const val BETA_SENTINEL = -1

        private val VERSION_RE = Regex("""^v?(\d+(?:\.\d+)*)(?:b(\d+))?""")

        /** True for beta tags like "v1.5b15-novel-ui" (numeric version immediately followed by b<digits>). */
        fun isBetaTag(tag: String): Boolean =
            VERSION_RE.find(tag.trim())?.groupValues?.get(2)?.isNotEmpty() == true

        /**
         * "v1.5.4-android" / "1.5.4-android" / "1.5.4" → [1, 5, 4]; "v1.5b15-novel-ui" → [1, 5, -1, 15];
         * null if there is no leading numeric version. The -1 sentinel makes a beta sort below the
         * release of the same base version (compare pads missing components with 0) while b16 > b15,
         * so successive betas no longer compare equal.
         */
        fun parseVersion(s: String): List<Int>? {
            val m = VERSION_RE.find(s.trim()) ?: return null
            val base = m.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
            val beta = m.groupValues[2].takeIf { it.isNotEmpty() } ?: return base
            return base + BETA_SENTINEL + (beta.toIntOrNull() ?: return null)
        }

        fun compare(a: List<Int>, b: List<Int>): Int {
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (d != 0) return d
            }
            return 0
        }

        /** True only when automatic update checks are enabled and the throttle window has elapsed. */
        fun shouldAutoCheck(
            autoCheckEnabled: Boolean,
            lastCheckMs: Long,
            nowMs: Long,
            intervalMs: Long,
        ): Boolean = autoCheckEnabled && (nowMs - lastCheckMs >= intervalMs)

        /**
         * All stable releases with a parseable version tag that carry an .apk (legacy `*-android`
         * or unified `*-release` tags), sorted by version descending, from the GitHub releases list
         * JSON. Drafts, prereleases, and beta tags (`v1.5b15-…`) are excluded: the in-app update
         * check and version list are the stable channel only, so a beta build is never offered to
         * all users — including beta releases published before the workflow started marking them
         * prerelease, which is why the tag itself is also checked.
         */
        fun allAndroid(json: String): List<AppRelease> {
            val arr = JSONArray(json)
            val out = mutableListOf<AppRelease>()
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val tag = r.optString("tag_name")
                if (r.optBoolean("draft") || r.optBoolean("prerelease") || isBetaTag(tag) || tag.isBlank()) continue
                val ver = parseVersion(tag) ?: continue
                val assets = r.optJSONArray("assets") ?: continue
                val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: continue
                out += AppRelease(
                    tag = tag, version = ver,
                    name = r.optString("name").ifBlank { tag },
                    notes = r.optString("body"),
                    apkUrl = apk.optString("browser_download_url"),
                    apkName = apk.optString("name"),
                    apkSize = apk.optLong("size"),
                    sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
                    htmlUrl = r.optString("html_url"),
                    publishedAt = r.optString("published_at"),
                )
            }
            return out.sortedWith { a, b -> compare(b.version, a.version) }
        }

        /** Newest non-draft release that carries an .apk (supports both unified releases and legacy `*-android` tags). */
        fun newestAndroid(json: String): AppRelease? = allAndroid(json).firstOrNull()

        /** Strips markdown noise (headings, bold, code fences, the 校验 block) so the notes read cleanly in a dialog. */
        fun plainNotes(md: String): String = md.substringBefore("### 校验").lines()
            .filterNot { it.trim().startsWith("```") }
            .joinToString("\n") { it.replace(Regex("^#+\\s*"), "").replace("**", "").replace(Regex("^>\\s?"), "") }
            .replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
