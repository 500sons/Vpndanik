package com.danik.vpn

import com.danik.vpn.core.Dns
import com.danik.vpn.core.TunnelOptions
import com.danik.vpn.core.Vault
import com.danik.vpn.core.planTunnel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.net.InetAddress

class BundleTest {
    private val servers = Vault.open(
        File("src/main/assets/servers.bin").readBytes(),
        Vault.key(BuildConfig.VAULT_A, BuildConfig.VAULT_B),
    )

    @Test
    fun `набор открывается и каждый сервер разбирается движком`() {
        assertEquals(listOf("global", "us"), servers.map { it.id })
        servers.forEach { server ->
            val plan = planTunnel(server.config(), TunnelOptions())
            assertTrue(plan.engine.contains("private_key="))
            assertTrue(plan.engine.contains("\ni1=<b 0x"))
            assertTrue(plan.engine.contains("\njc="))
            assertTrue(plan.engine.contains("\nendpoint="))
            // Без keepalive рукопожатие не начнётся, пока телефон молчит
            assertTrue(plan.engine.contains("\npersistent_keepalive_interval=25"))
            assertTrue(plan.mtu in 1280..1500)
        }
    }

    @Test
    fun `IPv4 и IPv6 целиком идут в туннель`() = servers.forEach { server ->
        val plan = planTunnel(server.config(), TunnelOptions())
        assertEquals(setOf("0.0.0.0/0", "0:0:0:0:0:0:0:0/0"), plan.routes.map { it.toString() }.toSet())
    }

    @Test
    fun `свой DNS заменяет серверный`() = servers.forEach { server ->
        val plan = planTunnel(server.config(), TunnelOptions(dns = Dns.AdGuard))
        assertEquals((Dns.AdGuard.v4 + Dns.AdGuard.v6).map { InetAddress.getByName(it) }, plan.dns)
    }

    @Test
    fun `домашняя сеть мимо туннеля, всё остальное и DNS внутри`() = servers.forEach { server ->
        val plan = planTunnel(server.config(), TunnelOptions(localNetwork = true))
        fun inside(address: String): Boolean {
            val target = InetAddress.getByName(address).address
            return plan.routes.any { route ->
                val network = route.address.address
                val shift = network.size * 8 - route.mask
                network.size == target.size &&
                    BigInteger(1, network).shiftRight(shift) == BigInteger(1, target).shiftRight(shift)
            }
        }
        listOf("192.168.1.1", "192.168.255.255", "10.0.0.5", "172.16.0.9", "172.31.255.1", "fd00::1").forEach {
            assertFalse(it, inside(it))
        }
        listOf("8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "192.167.0.1", "192.169.0.1", "9.9.9.9", "11.0.0.1", "223.255.0.1", "2a00::1").forEach {
            assertTrue(it, inside(it))
        }
        plan.dns.forEach { assertTrue(inside(it.hostAddress!!)) }
    }
}
