package com.baimiao.desktop.data.download

import java.net.NetworkInterface
import java.util.Locale

/**
 * Network policy for offline downloads: downloads are only allowed when the current connection is
 * considered unmetered (desktop semantics: Wi-Fi / Ethernet / non-cellular connections).
 */
fun interface DownloadNetworkPolicy {
    fun isUnmetered(): Boolean
}

object AlwaysUnmeteredPolicy : DownloadNetworkPolicy {
    override fun isUnmetered(): Boolean = true
}

/**
 * Default desktop implementation.
 *
 * - On Windows, uses the Network List Manager connection cost when available (real unmetered semantics).
 * - Otherwise, and as fallback, inspects [NetworkInterface]: any active (up), non-loopback,
 *   non-point-to-point, non-cellular interface counts as unmetered.
 * - Interfaces that look cellular/metered (WWAN/cellular/rmnet/ppp/modem/4g/5g or point-to-point)
 *   are treated as metered.
 * - If interface enumeration fails we conservatively return `true` so a platform/JVM quirk never
 *   permanently locks desktop users out of downloading; the actual HTTP request will still fail
 *   naturally when there is no connectivity.
 */
class SystemDownloadNetworkPolicy : DownloadNetworkPolicy {
    override fun isUnmetered(): Boolean {
        // Windows Network List Manager gives the real metered/unmetered cost for the default connection.
        if (WindowsNetworkCost.isWindows()) {
            val cost = WindowsNetworkCost.readMachineNetworkCost()
            if (cost != null) return WindowsNetworkCost.isUnmeteredCost(cost)
        }
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            var sawActiveInterface = false
            for (iface in interfaces) {
                val up = try {
                    iface.isUp
                } catch (_: Throwable) {
                    false
                }
                val loopback = try {
                    iface.isLoopback
                } catch (_: Throwable) {
                    false
                }
                if (!up || loopback) continue
                sawActiveInterface = true
                val pointToPoint = try {
                    iface.isPointToPoint
                } catch (_: Throwable) {
                    false
                }
                val label = "${iface.name.orEmpty()} ${iface.displayName.orEmpty()}".lowercase(Locale.ROOT)
                val looksMetered = pointToPoint || CELLULAR_MARKERS.any { marker -> label.contains(marker) }
                if (!looksMetered) return true
            }
            // No active interface at all -> be permissive and let the network request decide.
            // Active interfaces exist but all look cellular/metered -> report metered.
            !sawActiveInterface
        } catch (_: Throwable) {
            // Conservative fallback to avoid blocking all downloads on unusual platforms.
            true
        }
    }

    private companion object {
        val CELLULAR_MARKERS = listOf("wwan", "cellular", "rmnet", "ppp", "modem", "4g", "5g")
    }
}
