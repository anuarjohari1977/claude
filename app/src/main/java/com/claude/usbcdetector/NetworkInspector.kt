package com.claude.usbcdetector

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import java.net.NetworkInterface

/** Reads which wired (Ethernet / USB) networks Android has actually brought up. */
object NetworkInspector {

    data class WiredLink(
        val network: Network,
        val interfaceName: String?,
        val transports: String,
        val addresses: List<String>,
        val gateways: List<String>,
        val dns: List<String>,
        val hasInternet: Boolean,
        val validated: Boolean,
        val isDefault: Boolean,
        val downKbps: Int,
        val upKbps: Int,
        val mtu: Int?
    )

    data class KernelInterface(
        val name: String,
        val isUp: Boolean,
        val addresses: List<String>
    )

    private val WIRED_NAME = Regex("^(eth|enx|usb|rndis|ncm|ecm|lan)\\w*", RegexOption.IGNORE_CASE)
    private const val TRANSPORT_USB = 8 // NetworkCapabilities.TRANSPORT_USB (API 31)

    private val transportNames = linkedMapOf(
        0 to "Cellular", 1 to "Wi-Fi", 2 to "Bluetooth", 3 to "Ethernet", 4 to "VPN",
        5 to "Wi-Fi Aware", 6 to "LoWPAN", 7 to "Test", 8 to "USB", 9 to "Thread", 10 to "Satellite"
    )

    fun wiredLinks(cm: ConnectivityManager): List<WiredLink> {
        val result = mutableListOf<WiredLink>()
        val active = try { cm.activeNetwork } catch (e: Exception) { null }

        @Suppress("DEPRECATION")
        val networks = try { cm.allNetworks } catch (e: Exception) { emptyArray<Network>() }

        for (n in networks) {
            val caps = try { cm.getNetworkCapabilities(n) } catch (e: Exception) { null } ?: continue
            val lp = try { cm.getLinkProperties(n) } catch (e: Exception) { null }
            val ifName = lp?.interfaceName

            val wired = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(TRANSPORT_USB) ||
                (ifName != null && WIRED_NAME.matches(ifName))
            if (!wired) continue

            val transports = transportNames.filterKeys { caps.hasTransport(it) }.values
                .joinToString(", ").ifEmpty { "Unknown" }

            val gateways = lp?.routes.orEmpty()
                .filter { it.isDefaultRoute }
                .mapNotNull { it.gateway }
                .filter { !it.isAnyLocalAddress }
                .mapNotNull { it.hostAddress }
                .distinct()

            result += WiredLink(
                network = n,
                interfaceName = ifName,
                transports = transports,
                addresses = lp?.linkAddresses.orEmpty().map { it.toString() },
                gateways = gateways,
                dns = lp?.dnsServers.orEmpty().mapNotNull { it.hostAddress },
                hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                isDefault = n == active,
                downKbps = caps.linkDownstreamBandwidthKbps,
                upKbps = caps.linkUpstreamBandwidthKbps,
                mtu = if (Build.VERSION.SDK_INT >= 29) lp?.mtu else null
            )
        }
        return result
    }

    /**
     * Kernel-level wired interfaces (eth0, usb0, rndis0, ...) that Android is not
     * already reporting as a network. Android 11+ only lists interfaces that have an address.
     */
    fun kernelInterfaces(exclude: Set<String>): List<KernelInterface> = try {
        val all = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        all.filter { WIRED_NAME.matches(it.name) && it.name !in exclude }
            .map { ni ->
                KernelInterface(
                    name = ni.name,
                    isUp = try { ni.isUp } catch (e: Exception) { false },
                    addresses = ni.interfaceAddresses.orEmpty().mapNotNull { a ->
                        a?.address?.hostAddress?.let { "$it/${a.networkPrefixLength}" }
                    }
                )
            }
    } catch (e: Exception) {
        emptyList()
    }
}
