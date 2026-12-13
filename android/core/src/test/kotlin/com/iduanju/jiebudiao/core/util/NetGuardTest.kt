package com.iduanju.jiebudiao.core.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/**
 * Fake-IP exemption (198.18.0.0/15 and the fc00::/18 companion, unified in
 * isFakeExempt): a hostname resolving to proxy-synthesized fake addresses is
 * allowed, each exempt address standing on its own, while the literal /
 * endpoint checks via isBlockedIP keep blocking both ranges. Batch rule:
 * with a fake-exempt address in the batch, real private companions are
 * filtered out instead of blocking the batch; without one, a public +
 * private mix and a private-only batch still block.
 */
class NetGuardTest {
    private var seq = 0

    @After
    fun cleanup() {
        NetGuard.resolverOverride = null
    }

    // Unique hostname per case so the 5-minute allow cache cannot cross-contaminate.
    private fun resolves(vararg addrs: String): Boolean {
        NetGuard.resolverOverride = { addrs.toList() }
        return NetGuard.resolvesToBlocked("case${seq++}.example.com")
    }

    @Test
    fun fakeOnlyResolutionAllowed() {
        assertFalse(resolves("198.18.0.1"))
        assertFalse(resolves("198.19.255.254"))
        assertFalse(resolves("::ffff:198.18.0.1"))
        assertFalse(resolves("198.18.0.1", "8.8.8.8"))
    }

    @Test
    fun fakeCompanionIPv6AllowedOnItsOwn() {
        assertFalse(resolves("198.18.0.1", "fc00::1"))
        // fc00::/18 upper edge: third byte 0x3f is still inside the range.
        assertFalse(resolves("198.18.0.1", "fc00:3fff::1"))
        // Companion alone in the batch, or beside a real public address: allowed.
        assertFalse(resolves("fc00::1"))
        assertFalse(resolves("fc00:3fff::1"))
        assertFalse(resolves("fc00::1", "8.8.8.8"))
        // Just outside fc00::/18 / real ULA, alone (no fake in batch): blocked.
        assertTrue(resolves("fc00:4000::1"))
        assertTrue(resolves("fd00::1"))
        // Beside a fake IPv4 the same real-ULA addresses are filtered, not
        // batch-blocking: fc00:4000:: flips the third byte's top bits,
        // fc01::/fc10:: set the second byte — all outside fc00::/18, all
        // dropped while the fake stays usable (see filterUsableAddresses).
        assertFalse(resolves("198.18.0.1", "fd00::1"))
        assertFalse(resolves("198.18.0.1", "fc00:4000::1"))
        assertFalse(resolves("198.18.0.1", "fc01::1"))
        assertFalse(resolves("198.18.0.1", "fc10::1"))
        assertFalse(resolves("198.18.0.1", "fc3f:ffff::1"))
    }

    @Test
    fun fakeBatchFiltersRealPrivateAddresses() {
        // A fake-exempt address in the batch proves proxy synthesis: real
        // private companions are filtered, the batch is allowed.
        assertFalse(resolves("198.18.0.1", "192.168.1.1"))
        assertFalse(resolves("198.18.0.1", "127.0.0.1"))
        assertFalse(resolves("198.18.0.1", "100.64.0.1"))
        assertFalse(resolves("198.18.0.1", "fd00::1"))
        assertFalse(resolves("::ffff:198.18.0.1", "192.168.1.1"))
        assertFalse(resolves("fc00::1", "192.168.1.1"))
        assertFalse(resolves("fc00::1", "127.0.0.1"))
        assertFalse(resolves("fc00::1", "100.64.0.1"))
        assertFalse(resolves("fc00::1", "fd00::1"))
        assertFalse(resolves("198.18.0.1", "8.8.8.8", "192.168.1.1"))
        // No fake in the batch: public + private still blocks whole-batch
        // (DNS-rebinding guard), and private-only has nothing usable.
        assertTrue(resolves("8.8.8.8", "192.168.1.1"))
        assertTrue(resolves("8.8.8.8", "127.0.0.1"))
        assertTrue(resolves("8.8.8.8", "100.64.0.1"))
        assertTrue(resolves("8.8.8.8", "fd00::1"))
        assertTrue(resolves("8.8.8.8", "fc00:4000::1"))
        assertTrue(resolves("10.0.0.1"))
        assertTrue(resolves("192.168.1.1", "fd00::1"))
        assertTrue(resolves("100.64.0.1"))
    }

    @Test
    fun literalAndLocalHostsBlocked() {
        // Even a resolver that would answer public cannot exempt a literal host.
        NetGuard.resolverOverride = { listOf("8.8.8.8") }
        assertTrue(NetGuard.resolvesToBlocked("198.18.0.1"))
        assertTrue(NetGuard.resolvesToBlocked("fc00::1"))
        assertTrue(NetGuard.resolvesToBlocked("[fc00::1]"))
        assertTrue(NetGuard.resolvesToBlocked("192.168.1.1"))
        assertTrue(NetGuard.resolvesToBlocked("localhost"))
        assertTrue(NetGuard.resolvesToBlocked("foo.localhost"))
        assertTrue(NetGuard.resolvesToBlocked("printer.local"))
    }

    @Test
    fun publicAndEmptyResolutionAllowed() {
        assertFalse(resolves("8.8.8.8"))
        assertFalse(resolves("8.8.8.8", "1.1.1.1"))
        assertFalse(resolves())
    }

    @Test
    fun isBlockedIPStillBlocksFakeRange() {
        // Endpoint / literal consumers (PluginManifest, DomainAuthHost, Bridge)
        // rely on isBlockedIP itself staying strict.
        assertTrue(NetGuard.isBlockedIP("198.18.0.1"))
        assertTrue(NetGuard.isBlockedIP("198.19.255.254"))
        assertTrue(NetGuard.isFakeIP("198.18.0.1"))
        assertTrue(NetGuard.isFakeIP("198.19.255.254"))
        assertTrue(NetGuard.isFakeIP("::ffff:198.18.0.1"))
        assertFalse(NetGuard.isFakeIP("198.17.0.1"))
        assertFalse(NetGuard.isFakeIP("198.20.0.1"))
        assertFalse(NetGuard.isFakeIP("8.8.8.8"))
        assertFalse(NetGuard.isFakeIP("fc00::1"))
        // Unified predicate: both fake ranges, exact fc00::/18 boundary.
        assertTrue(NetGuard.isBlockedIP("fc00::1"))
        assertTrue(NetGuard.isFakeExempt("198.18.0.1"))
        assertTrue(NetGuard.isFakeExempt("198.19.255.254"))
        assertTrue(NetGuard.isFakeExempt("::ffff:198.18.0.1"))
        assertTrue(NetGuard.isFakeExempt("fc00::1"))
        assertTrue(NetGuard.isFakeExempt("fc00:3fff::1"))
        assertTrue(NetGuard.isFakeExempt("fc00:3fff:ffff:ffff:ffff:ffff:ffff:ffff"))
        assertFalse(NetGuard.isFakeExempt("fc00:4000::1"))
        assertFalse(NetGuard.isFakeExempt("fd00::1"))
        assertFalse(NetGuard.isFakeExempt("198.17.0.1"))
        assertFalse(NetGuard.isFakeExempt("198.20.0.1"))
        assertFalse(NetGuard.isFakeExempt("192.168.1.1"))
        assertFalse(NetGuard.isFakeExempt("8.8.8.8"))
        assertTrue(NetGuard.isFakeExempt(InetAddress.getByName("fc00::1")))
        assertFalse(NetGuard.isFakeExempt(InetAddress.getByName("fd00::1")))
    }

    @Test
    fun addressesBlockedSetPredicate() {
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.19.255.254")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "fc00::1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "8.8.8.8")))
        assertFalse(NetGuard.addressesBlocked(listOf("8.8.8.8")))
        assertFalse(NetGuard.addressesBlocked(emptyList()))
        // Fake in batch: blocked non-exempt companions are filtered.
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "fd00::1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "192.168.1.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "127.0.0.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "100.64.0.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("::ffff:198.18.0.1", "192.168.1.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("fc00::1", "192.168.1.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "fc00:4000::1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "fc01::1")))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "fc10::1")))
        // No fake: public + private mix and private-only stay blocked.
        assertTrue(NetGuard.addressesBlocked(listOf("8.8.8.8", "192.168.1.1")))
        assertTrue(NetGuard.addressesBlocked(listOf("8.8.8.8", "fd00::1")))
        assertTrue(NetGuard.addressesBlocked(listOf("8.8.8.8", "100.64.0.1")))
        assertTrue(NetGuard.addressesBlocked(listOf("10.0.0.1")))
        assertFalse(NetGuard.addressesBlocked(listOf("fc00::1")))
        assertFalse(NetGuard.addressesBlocked(listOf("fc00:3fff::1")))
        assertFalse(NetGuard.addressesBlocked(listOf("fc00::1", "8.8.8.8")))
        assertTrue(NetGuard.addressesBlocked(listOf("fc00:4000::1")))
        assertTrue(NetGuard.addressesBlocked(listOf("fd00::1")))
        assertFalse(NetGuard.inetAddressesBlocked(listOf(InetAddress.getByName("fc00::1"))))
        assertFalse(NetGuard.inetAddressesBlocked(listOf(InetAddress.getByName("fc00::1"), InetAddress.getByName("8.8.8.8"))))
        assertFalse(NetGuard.inetAddressesBlocked(listOf(InetAddress.getByName("fc00::1"), InetAddress.getByName("192.168.1.1"))))
        assertFalse(NetGuard.inetAddressesBlocked(listOf(InetAddress.getByName("198.18.0.1"), InetAddress.getByName("fd00::1"))))
        assertTrue(NetGuard.inetAddressesBlocked(listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("192.168.1.1"))))
        assertTrue(NetGuard.inetAddressesBlocked(listOf(InetAddress.getByName("fd00::1"))))
        assertFalse(NetGuard.addressesBlocked(listOf("198.18.0.1", "fc00:3fff::1")))
    }

    @Test
    fun fakeExemptionNotCachedButPublicAllowIs() {
        var answer = listOf("198.18.0.1")
        NetGuard.resolverOverride = { answer }
        val fakeHost = "cache-fake-${seq++}.example.com"
        assertFalse(NetGuard.resolvesToBlocked(fakeHost))
        answer = listOf("10.0.0.1") // proxy switched off: must re-resolve, not hit cache
        assertTrue(NetGuard.resolvesToBlocked(fakeHost))

        answer = listOf("fc00::1")
        val companionHost = "cache-companion-${seq++}.example.com"
        assertFalse(NetGuard.resolvesToBlocked(companionHost))
        answer = listOf("10.0.0.1") // proxy switched off: companion allow must not be cached either
        assertTrue(NetGuard.resolvesToBlocked(companionHost))

        // A filtered fake + private allow relied on the exemption too: not cached.
        answer = listOf("198.18.0.1", "192.168.1.1")
        val filteredHost = "cache-filtered-${seq++}.example.com"
        assertFalse(NetGuard.resolvesToBlocked(filteredHost))
        answer = listOf("10.0.0.1") // proxy switched off: must re-resolve, not hit cache
        assertTrue(NetGuard.resolvesToBlocked(filteredHost))

        // A blocked batch is not cached either: once it resolves public, allowed.
        answer = listOf("8.8.8.8", "192.168.1.1")
        val blockedHost = "cache-blocked-${seq++}.example.com"
        assertTrue(NetGuard.resolvesToBlocked(blockedHost))
        answer = listOf("8.8.8.8")
        assertFalse(NetGuard.resolvesToBlocked(blockedHost))

        answer = listOf("8.8.8.8")
        val publicHost = "cache-public-${seq++}.example.com"
        assertFalse(NetGuard.resolvesToBlocked(publicHost))
        answer = listOf("10.0.0.1")
        assertFalse(NetGuard.resolvesToBlocked(publicHost)) // pure-public allow stays cached
    }

    @Test
    fun blockedDetailDiagnostics() {
        // Allowed: null, for both entry points and both element types —
        // including a fake batch whose private companion is only filtered.
        assertNull(NetGuard.blockedDetail("ok.example.com", listOf("fc00::1", "8.8.8.8")))
        assertNull(NetGuard.blockedDetail("ok.example.com", listOf("fc00::1", "192.168.1.1")))
        assertNull(NetGuard.blockedDetail("ok.example.com", listOf(InetAddress.getByName("198.18.0.1"))))
        assertNull(NetGuard.blockedDetail("ok.example.com", listOf(InetAddress.getByName("198.18.0.1"), InetAddress.getByName("fd00::1"))))
        // Blocked (no fake): detail carries the host and every resolved address.
        val d = NetGuard.blockedDetail("bad.example.com", listOf("8.8.8.8", "192.168.1.1"))
        assertTrue(d != null && d.contains("bad.example.com") && d.contains("8.8.8.8") && d.contains("192.168.1.1"))
        val di = NetGuard.blockedDetail("bad.example.com", listOf(InetAddress.getByName("10.0.0.1")))
        assertTrue(di != null && di.contains("bad.example.com") && di.contains("10.0.0.1"))

        // resolvesBlockedDetail resolves exactly once; allowed -> null.
        var calls = 0
        NetGuard.resolverOverride = { calls++; listOf("8.8.8.8", "192.168.1.1") }
        val host = "detail-${seq++}.example.com"
        val rd = NetGuard.resolvesBlockedDetail(host)
        assertTrue(rd != null && rd.contains(host) && rd.contains("8.8.8.8") && rd.contains("192.168.1.1"))
        assertTrue(calls == 1)
        // Filtered fake + private batch: allowed, still exactly one resolve.
        NetGuard.resolverOverride = { calls++; listOf("fc00::1", "192.168.1.1") }
        assertNull(NetGuard.resolvesBlockedDetail("detail-filtered-${seq++}.example.com"))
        assertTrue(calls == 2)
        NetGuard.resolverOverride = { calls++; listOf("fc00::1") }
        assertNull(NetGuard.resolvesBlockedDetail("detail-ok-${seq++}.example.com"))
        assertTrue(calls == 3)
        // Literal fake-range hosts stay blocked in the detail form too.
        assertTrue(NetGuard.resolvesBlockedDetail("fc00::1")!!.contains("fc00::1"))
        assertTrue(NetGuard.resolvesBlockedDetail("198.18.0.1")!!.contains("198.18.0.1"))
    }

    @Test
    fun filterUsableAddressesHelper() {
        fun usableHosts(host: String, vararg addrs: String): Pair<List<InetAddress>, String?> {
            val r = NetGuard.filterUsableAddresses(host, addrs.map { InetAddress.getByName(it) })
            return r.usable to r.blockedDetail
        }
        fun addr(ip: String): InetAddress = InetAddress.getByName(ip)

        // Fake batch: private companions (fd00::/8, CGNAT, RFC1918, loopback,
        // fc00:4000::) are dropped; fake + public stay, in resolution order.
        val (usable, detail) = usableHosts(
            "mix.example.com",
            "fd00::1", "198.18.0.1", "100.64.0.1", "8.8.8.8", "192.168.1.1", "127.0.0.1", "fc00:4000::1",
        )
        assertEquals(listOf(addr("198.18.0.1"), addr("8.8.8.8")), usable)
        assertNull(detail)
        // Companion alone proves the proxy too; its private companion drops.
        val (companionUsable, companionDetail) = usableHosts("mix.example.com", "fc00::1", "fd00::1", "192.168.1.1")
        assertEquals(listOf(addr("fc00::1")), companionUsable)
        assertNull(companionDetail)
        // Pure public / pure fake batches pass through untouched.
        assertEquals(listOf(addr("8.8.8.8"), addr("1.1.1.1")), usableHosts("ok.example.com", "8.8.8.8", "1.1.1.1").first)
        assertEquals(listOf(addr("198.18.0.1")), usableHosts("ok.example.com", "198.18.0.1").first)

        // No fake, public + private: blocked whole-batch, usable empty (the
        // public address must not leak past the block), detail has host + all.
        val (rebindUsable, rebindDetail) = usableHosts("rebind.example.com", "8.8.8.8", "192.168.1.1")
        assertEquals(emptyList<InetAddress>(), rebindUsable)
        assertTrue(rebindDetail != null && rebindDetail.contains("rebind.example.com") &&
            rebindDetail.contains("8.8.8.8") && rebindDetail.contains("192.168.1.1"))
        // Private-only: nothing usable, blocked with host + all addresses.
        val (privateUsable, privateDetail) = usableHosts("lan.example.com", "192.168.1.1", "fd00::1")
        assertEquals(emptyList<InetAddress>(), privateUsable)
        assertTrue(privateDetail != null && privateDetail.contains("lan.example.com") &&
            privateDetail.contains("192.168.1.1") && privateDetail.contains(addr("fd00::1").hostAddress ?: ""))
        // Empty resolution is not a private-address block (DNS layer's error).
        val (emptyUsable, emptyDetail) = usableHosts("none.example.com")
        assertEquals(emptyList<InetAddress>(), emptyUsable)
        assertNull(emptyDetail)
        // Literal fake/private and local hosts stay blocked through the
        // helper and blockedDetail too, whatever the batch contains.
        val (literalUsable, literalDetail) = usableHosts("198.18.0.1", "198.18.0.1")
        assertEquals(emptyList<InetAddress>(), literalUsable)
        assertTrue(literalDetail != null && literalDetail.contains("198.18.0.1"))
        assertTrue(usableHosts("fc00::1", "fc00::1").second != null)
        assertTrue(usableHosts("printer.local", "8.8.8.8").second != null)
        assertTrue(NetGuard.blockedDetail("198.18.0.1", listOf("198.18.0.1")) != null)
        assertTrue(NetGuard.blockedDetail("localhost", listOf("8.8.8.8")) != null)
    }
}
