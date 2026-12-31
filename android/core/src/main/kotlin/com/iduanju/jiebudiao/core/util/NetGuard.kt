package com.iduanju.jiebudiao.core.util

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Plugin / 采集站 network guard (iOS NetGuard): no IP literals, nothing resolving to loopback/private ranges. */
object NetGuard {
    @Volatile var resolverOverride: ((String) -> List<String>)? = null
    private val cache = RecentMap<String, Pair<Long, Boolean>>(512)

    fun isIPLiteral(host: String): Boolean {
        val h = host.trim('[', ']')
        if (Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(h)) return true
        return h.contains(':') && Regex("""^[0-9a-fA-F:.]+$""").matches(h)
    }

    fun isBlockedIP(ip: String): Boolean {
        val a = try { InetAddress.getByName(ip) } catch (_: Exception) { return true }
        return isBlockedIP(a)
    }

    private fun isBlockedIP(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress) return true
        if (a is Inet4Address) {
            val b = a.address.map { it.toInt() and 0xff }
            if (b[0] == 100 && b[1] in 64..127) return true // CGNAT
            if (b[0] == 0) return true
            if (b[0] == 198 && b[1] in 18..19) return true // 198.18.0.0/15 benchmarking
            if (b[0] == 192 && b[1] == 0 && (b[2] == 0 || b[2] == 2)) return true // 192.0.0.0/24 + 192.0.2.0/24 TEST-NET-1
            if (b[0] == 198 && b[1] == 51 && b[2] == 100) return true // 198.51.100.0/24 TEST-NET-2
            if (b[0] == 203 && b[1] == 0 && b[2] == 113) return true // 203.0.113.0/24 TEST-NET-3
            if (b[0] >= 240) return true // 240.0.0.0/4 reserved (incl. broadcast)
        }
        if (a is Inet6Address) { val b0 = a.address[0].toInt() and 0xfe; if (b0 == 0xfc) return true } // ULA
        return false
    }

    /**
     * Proxy Fake-IP (Clash / sing-box) synthetic IPv4: only 198.18.0.0/15,
     * including the IPv4-mapped IPv6 byte form ::ffff:198.18.x.x.
     * isBlockedIP still blocks this range on its own; the exemption below applies
     * only to addresses a non-literal hostname resolves to (see addressesBlocked).
     * Kept for existing callers that specifically mean the fake IPv4; new code
     * should use the unified isFakeExempt predicate.
     */
    fun isFakeIP(ip: String): Boolean {
        val a = try { InetAddress.getByName(ip) } catch (_: Exception) { return false }
        return isFakeIP(a)
    }

    fun isFakeIP(a: InetAddress): Boolean {
        val b = a.address
        return when {
            a is Inet4Address -> (b[0].toInt() and 0xff) == 198 && (b[1].toInt() and 0xff) in 18..19
            a is Inet6Address && b.size == 16 ->
                (0..9).all { b[it].toInt() == 0 } &&
                    (b[10].toInt() and 0xff) == 0xff && (b[11].toInt() and 0xff) == 0xff &&
                    (b[12].toInt() and 0xff) == 198 && (b[13].toInt() and 0xff) in 18..19
            else -> false
        }
    }

    // fc00::/18: the Fake-IPv6 companion range proxies synthesize for a hostname.
    // /18 fixes the first 18 bits: fc 00 plus the top two bits of the third byte,
    // so the range is fc00:: .. fc00:3fff:ffff:... and fc00:4000:: is outside it.
    // fd00::/8 and the rest of fc00::/7 are real ULA and stay blocked.
    private fun isFakeCompanionIPv6(a: InetAddress): Boolean =
        a is Inet6Address && a.address.size == 16 &&
            (a.address[0].toInt() and 0xff) == 0xfc &&
            (a.address[1].toInt() and 0xff) == 0 &&
            (a.address[2].toInt() and 0xc0) == 0

    /**
     * Unified fake-IP exemption for one resolved address: 198.18.0.0/15
     * (including ::ffff:198.18.x.x) or the fc00::/18 companion range.
     * Each address stands on its own — a companion no longer needs a fake IPv4
     * in the same batch (a proxy may return only the companion, or the
     * companion beside a real public address). This never exempts a literal
     * host: isBlockedIP stays strict and resolvesBlockedDetail checks literals
     * before any resolution.
     */
    fun isFakeExempt(ip: String): Boolean {
        val a = try { InetAddress.getByName(ip) } catch (_: Exception) { return false }
        return isFakeExempt(a)
    }

    fun isFakeExempt(a: InetAddress): Boolean = isFakeIP(a) || isFakeCompanionIPv6(a)

    /**
     * Outcome of [filterUsableAddresses]: [usable] is the address list a
     * connection layer may actually dial (fake-exempt and public addresses,
     * in resolution order, with blocked companions filtered out), and
     * [blockedDetail] is null when the batch is allowed, otherwise a string
     * carrying the host and every resolved address. A batch is blocked only
     * when it is non-empty and every address in it is blocked, so [usable]
     * is empty exactly then. An empty input batch is not blocked (usable
     * empty, detail null): a failed / empty resolution is the DNS layer's
     * own error, not evidence of a private address.
     */
    data class FilteredAddresses(val usable: List<InetAddress>, val blockedDetail: String?)

    private class Batch<T>(val usable: List<T>, val blocked: Boolean)

    /**
     * The one batch rule behind every set predicate below: filter, don't
     * reject the whole batch. Blocked non-exempt addresses (fd00::/8,
     * fc00:4000:: and beyond, 100.64.0.0/10, 192.168.0.0/16, loopback,
     * ...) are always dropped, and the fake-exempt (198.18.0.0/15 incl.
     * the ::ffff: mapped form, or the fc00::/18 companion) + public
     * addresses stay usable in resolution order — a resolver may return a
     * blocked companion beside a usable answer (seen on device:
     * [::1, 221.228.32.13]), and rejecting the batch broke otherwise-
     * working hosts while the blocked address itself was never dialable
     * once filtered. The batch is blocked only when it is non-empty and
     * usable is empty, i.e. every resolved address is blocked; an empty
     * batch is not blocked. Scheme-agnostic by design: Dns.lookup /
     * socket factories never see a scheme, and the fake ranges are
     * proxy-synthesized and cannot route to a real LAN.
     */
    private fun <T> evaluateBatch(
        addrs: Collection<T>,
        isExempt: (T) -> Boolean,
        isBlocked: (T) -> Boolean,
    ): Batch<T> {
        val usable = ArrayList<T>(addrs.size)
        for (a in addrs) {
            if (isExempt(a) || !isBlocked(a)) usable.add(a)
        }
        return Batch(usable, addrs.isNotEmpty() && usable.isEmpty())
    }

    /**
     * Shared filtering helper for the Dns / connection layers: given the
     * [host] and its resolved [addrs], returns the addresses that may be
     * dialed under the batch rule in [evaluateBatch] (blocked non-exempt
     * addresses are filtered out, never returned, whenever a fake-exempt
     * or public address remains usable), or an empty usable list plus a
     * detail carrying the host and all resolved addresses when every
     * address is blocked. Connection layers must dial
     * [FilteredAddresses.usable], not the raw resolution, whenever this
     * returns an allow.
     */
    fun filterUsableAddresses(host: String, addrs: Collection<InetAddress>): FilteredAddresses {
        // The fake exemption is only for addresses a hostname resolves to:
        // a literal fake/private or local host stays blocked here too, so a
        // Dns layer reusing this helper cannot bypass the literal check.
        hostBlockedDetail(host)?.let { return FilteredAddresses(emptyList(), it) }
        val batch = evaluateBatch(addrs, { isFakeExempt(it) }, { isBlockedIP(it) })
        return FilteredAddresses(
            batch.usable,
            if (batch.blocked) detail(host, addrs.map { it.hostAddress ?: "" }) else null,
        )
    }

    /**
     * Set predicate over one resolution batch, shared by resolvesToBlocked
     * and the connection layers; same batch rule as [filterUsableAddresses]:
     * blocked non-exempt companions are filtered whenever a fake-exempt or
     * public address remains usable, and the batch blocks only when it is
     * non-empty and every address is blocked.
     */
    fun addressesBlocked(addrs: Collection<String>): Boolean =
        evaluateBatch(addrs, { isFakeExempt(it) }, { isBlockedIP(it) }).blocked

    /** InetAddress form of addressesBlocked for connection layers (Dns / socket factories). */
    fun inetAddressesBlocked(addrs: Collection<InetAddress>): Boolean =
        evaluateBatch(addrs, { isFakeExempt(it) }, { isBlockedIP(it) }).blocked

    /**
     * Diagnostic form of addressesBlocked for callers that already hold a
     * resolution result (Dns / socket layers): null when allowed (including
     * a mixed batch whose blocked companions are merely filtered beside a
     * fake-exempt or public address), otherwise — only when every address
     * is blocked — a string carrying the host and every resolved address,
     * ready to splice into a log / exception message. Accepts String or
     * InetAddress elements (a single Collection<*> overload, since the two
     * typed overloads would clash after JVM erasure).
     */
    fun blockedDetail(host: String, addrs: Collection<*>): String? {
        hostBlockedDetail(host)?.let { return it }
        val strs = addrs.map { (it as? InetAddress)?.hostAddress ?: it?.toString() ?: "" }
        return if (addressesBlocked(strs)) detail(host, strs) else null
    }

    private fun detail(host: String, addrs: Collection<String>): String =
        "host=$host addrs=[${addrs.joinToString(", ")}]"

    /**
     * Host-level block decided without resolution, shared by every entry
     * point that receives a host: localhost / .local names and blocked IP
     * literals (fake-range literals included — the exemption never applies
     * to a literal host). Null for an ordinary hostname or a public literal.
     */
    private fun hostBlockedDetail(host: String): String? {
        val h = host.lowercase()
        if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local")) return detail(host, emptyList())
        if (isIPLiteral(h) && isBlockedIP(h.trim('[', ']'))) return detail(host, listOf(h.trim('[', ']')))
        return null
    }

    /**
     * Resolve [host] once and report why it is blocked: null when allowed,
     * otherwise a string carrying the host and all resolved addresses.
     * Local / literal hosts are decided without resolving (the fake-IP
     * exemption is only for addresses a hostname resolves to, so a fake-range
     * literal stays blocked); their detail lists the literal itself, or no
     * addresses for localhost / .local names.
     */
    fun resolvesBlockedDetail(host: String): String? {
        val h = host.lowercase()
        // Local invariant: a local name or blocked IP literal host is blocked
        // even if a caller forgot to check the host itself.
        hostBlockedDetail(h)?.let { return it }
        synchronized(cache) { cache[h]?.let { (t, v) -> if (!v && System.currentTimeMillis() - t < 300_000) return null } }
        val addrs = resolverOverride?.invoke(h) ?: try { InetAddress.getAllByName(h).map { it.hostAddress ?: "" } } catch (_: Exception) { emptyList() }
        val blocked = blockedDetail(h, addrs)
        // Cache only a pure-usable allow: no fake exemption (198.18 or
        // fc00::/18 companion) and no filtered-out blocked companion. A
        // mixed allow (fake + private, or public + blocked) must re-resolve
        // next time — if the proxy is switched off or the resolution turns
        // all-blocked, the next check must see it instead of staying
        // allowed until the cache expires. Blocked batches are never
        // cached either.
        if (blocked == null && addrs.isNotEmpty() &&
            addrs.all { !isFakeExempt(it) && !isBlockedIP(it) }) {
            synchronized(cache) { cache[h] = System.currentTimeMillis() to false }
        }
        return blocked
    }

    fun resolvesToBlocked(host: String): Boolean = resolvesBlockedDetail(host) != null
}
