package com.danik.vpn.core

import org.amnezia.awg.config.Config
import org.amnezia.awg.config.InetAddresses
import org.amnezia.awg.config.InetNetwork
import java.net.Inet6Address
import java.net.InetAddress

/** Готовые параметры для VpnService.Builder и движка. */
class TunnelPlan(
    val engine: String,
    val addresses: List<InetNetwork>,
    val dns: List<InetAddress>,
    val routes: List<InetNetwork>,
    val mtu: Int,
)

fun planTunnel(config: Config, options: TunnelOptions): TunnelPlan {
    val addresses = config.`interface`.addresses.toList()
    val hasV6 = addresses.any { it.address is Inet6Address }
    val dns = when (options.dns) {
        Dns.Server -> config.`interface`.dnsServers.toList()
        else -> (options.dns.v4 + if (hasV6) options.dns.v6 else emptyList()).map { InetAddresses.parse(it) }
    }
    val allowed = config.peers.flatMap { it.allowedIps }
    val routes = if (!options.localNetwork) allowed else {
        val public = allowed.flatMap { network ->
            when {
                network.mask != 0 -> listOf(network)
                network.address is Inet6Address -> PUBLIC_V6
                else -> PUBLIC_V4
            }
        }
        // DNS сервера может жить в частной сети (10.2.0.1): он обязан остаться внутри туннеля
        public + dns.map { InetNetwork.parse(it.hostAddress!!) }
    }
    return TunnelPlan(
        engine = config.toAwgUserspaceString(),
        addresses = addresses,
        dns = dns,
        routes = routes.distinct(),
        mtu = config.`interface`.mtu.orElse(1280),
    )
}

/** Весь интернет без 10.0.0.0/8, 172.16.0.0/12 и 192.168.0.0/16. */
private val PUBLIC_V4 = listOf(
    "0.0.0.0/5", "8.0.0.0/7", "11.0.0.0/8", "12.0.0.0/6", "16.0.0.0/4", "32.0.0.0/3", "64.0.0.0/2",
    "128.0.0.0/3", "160.0.0.0/5", "168.0.0.0/6", "172.0.0.0/12", "172.32.0.0/11", "172.64.0.0/10",
    "172.128.0.0/9", "173.0.0.0/8", "174.0.0.0/7", "176.0.0.0/4", "192.0.0.0/9", "192.128.0.0/11",
    "192.160.0.0/13", "192.169.0.0/16", "192.170.0.0/15", "192.172.0.0/14", "192.176.0.0/12",
    "192.192.0.0/10", "193.0.0.0/8", "194.0.0.0/7", "196.0.0.0/6", "200.0.0.0/5", "208.0.0.0/4",
).map { InetNetwork.parse(it) }

private val PUBLIC_V6 = listOf(InetNetwork.parse("2000::/3"))
