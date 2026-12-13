package com.iduanju.jiebudiao.tvbox

import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.tvbox.TVBoxEngine
import com.iduanju.jiebudiao.core.tvbox.TVBoxNet
import com.iduanju.jiebudiao.core.tvbox.TVBoxUrl
import com.iduanju.jiebudiao.core.util.NetGuard
import coil.intercept.Interceptor
import coil.request.ImageResult
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns

/** TVBox pictures carry their request headers in the address (`…@Referer=…@User-Agent=…`): works on every screen of the app. */
object TVBoxPictureInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val raw = chain.request.data as? String ?: return chain.proceed(chain.request)
        if (!raw.startsWith("//") && !raw.contains("@Referer=", true) && !raw.contains("@User-Agent=", true) && !raw.contains("@Headers=", true) && !raw.contains("@Cookie=", true)) return chain.proceed(chain.request)
        val p = TVBoxUrl.picture(raw)
        val request = chain.request.newBuilder().data(p.url).apply { p.headers.forEach { (k, v) -> runCatching { setHeader(k, v) } } }.build()
        return chain.proceed(request)
    }
}

class LanRefused(host: String, addrs: Collection<*> = emptyList<Any>()) : UnknownHostException(
    // Always carry the host and every resolved address (NetGuard.blockedDetail
    // drops the addresses for .local names, which would hide the resolution).
    TVBoxEngine.LAN_REFUSED + "（host=$host addrs=[${addrs.joinToString(", ") { (it as? InetAddress)?.hostAddress ?: it.toString() }}]）"
)

/**
 * Address policy of a client: private ranges only with [lan], loopback is only ever the app's own proxy.
 * [proxyAware] clients dial through the system proxy, so their Dns guard exempts only proxy
 * resolution (see [TVBoxNet.isSystemProxyHost]); direct clients keep the strict guard with no
 * exemption, so a target literal that happens to equal the proxy address stays blocked there.
 */
open class TVBoxAddressGuard(private val lan: () -> Boolean, private val proxyAware: Boolean = false) : okhttp3.Interceptor, Dns {
    /**
     * Single-address form of the same NetGuard batch rule [lookup] applies to a
     * whole resolution: without [lan] an address is allowed exactly when the
     * shared helper would keep it (fake-exempt only as a hostname resolution,
     * never as a literal host), so the interceptor and the Dns path cannot drift.
     */
    private fun allowed(host: String, a: InetAddress) =
        !a.isLoopbackAddress && (lan() || NetGuard.filterUsableAddresses(host, listOf(a)).usable.isNotEmpty())

    override fun lookup(hostname: String): List<InetAddress> {
        val all = Dns.SYSTEM.lookup(hostname)
        if (hostname == "localhost") return all
        // Rescue only a batch the guard would refuse, and only when it is the
        // system proxy being resolved: with a 127.0.0.1:7890-style proxy the
        // literal proxy host otherwise dies in filterUsableAddresses'
        // hostBlockedDetail while a localhost proxy sails through. Target
        // hosts are still rejected in intercept() (literal / loopback /
        // .local / .lan), so the proxy's name cannot be borrowed as a target.
        fun refused(): List<InetAddress> =
            if (proxyAware && all.isNotEmpty() && TVBoxNet.isSystemProxyHost(hostname)) all
            else throw LanRefused(hostname, all)
        if (lan()) return all.filter { allowed(hostname, it) }.ifEmpty { refused() }
        // Shared NetGuard filtering: a fake-exempt address in the batch proves a
        // proxy synthesized part of it, so blocked companions are dropped and the
        // fake + public addresses stay usable instead of refusing the whole
        // batch. Only a batch with nothing usable, a no-fake public + private
        // mix, or a private-only batch is refused — with host + all addresses.
        return NetGuard.filterUsableAddresses(hostname, all).usable.ifEmpty { refused() }
    }

    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val u = chain.request().url
        val h = u.host
        val loop = h == "localhost" || h.startsWith("127.") || h == "::1"
        if (loop && u.port != IdjApp.instance.tvbox.engine.runningPort) throw IOException("不允许访问本机端口")
        // LAN names as targets stay refused without the LAN permission even
        // when the same name is the system proxy host the Dns guard exempted.
        if (!lan() && (h.endsWith(".local") || h.endsWith(".lan"))) throw LanRefused(h, listOf(h))
        if (!loop && NetGuard.isIPLiteral(h) && !allowed(h, InetAddress.getByName(h))) throw LanRefused(h, listOf(h))
        return chain.proceed(chain.request())
    }
}

/** Pictures: a source may not make the app probe the user's network. They open up together with the TVBox LAN permission (or a config that lives there). The Coil client dials through the system proxy, hence proxy-aware. */
object TVBoxPictureGuard : TVBoxAddressGuard({ IdjApp.instance.tvbox.let { s -> s.state.allowLan || s.repos.any { TVBoxNet.isPrivateAddress(it.record.base) } } }, proxyAware = true)

/** Streams, playlists, subtitles and comments of configs without the LAN permission, on the direct (NO_PROXY) client. */
object TVBoxMediaGuard : TVBoxAddressGuard({ false })

/** Same media policy on the system-proxy client: only proxy resolution is exempted. */
object TVBoxMediaProxyGuard : TVBoxAddressGuard({ false }, proxyAware = true)
