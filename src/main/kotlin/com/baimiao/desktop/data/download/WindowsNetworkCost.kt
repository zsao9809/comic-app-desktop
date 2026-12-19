package com.baimiao.desktop.data.download

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.COM.COMUtils
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WinNT.HRESULT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.util.Locale

/**
 * Reads the Windows Network List Manager connection cost for the machine's default connection.
 * Used to implement "download only on Wi-Fi / unmetered networks" with real Windows semantics.
 * Never throws: unsupported platforms or COM failures return null (callers decide the fallback).
 */
object WindowsNetworkCost {
    private const val CLSID_NETWORK_LIST_MANAGER = "DCB00C01-570F-4A9B-8D69-199FDBA5723B"
    private const val IID_NETWORK_COST_MANAGER = "DCB00008-570F-4A9B-8D69-199FDBA5723B"

    const val NLM_CONNECTION_COST_UNRESTRICTED = 0x1
    const val NLM_CONNECTION_COST_FIXED = 0x2
    const val NLM_CONNECTION_COST_VARIABLE = 0x4
    const val NLM_CONNECTION_COST_OVERDATALIMIT = 0x10000
    const val NLM_CONNECTION_COST_CONGESTED = 0x100000
    const val NLM_CONNECTION_COST_ROAMING = 0x40000
    const val NLM_CONNECTION_COST_APPROACHINGDATALIMIT = 0x80000

    fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")

    /** NLM_CONNECTION_COST bitmask, or null if unavailable/offline/non-Windows. */
    fun readMachineNetworkCost(): Int? {
        if (!isWindows()) return null
        return try {
            readCostViaCom()
        } catch (_: Throwable) {
            null
        }
    }

    private fun readCostViaCom(): Int? {
        // Avoid initializing COM on the AWT event thread; callers poll from IO dispatcher.
        val init = Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED)
        val shouldUninitialize = COMUtils.SUCCEEDED(init)
        var manager: CostManager? = null
        try {
            if (!shouldUninitialize) return null
            val ptr = PointerByReference()
            val hr = Ole32.INSTANCE.CoCreateInstance(
                Guid.CLSID("{$CLSID_NETWORK_LIST_MANAGER}"),
                null,
                com.sun.jna.platform.win32.WTypes.CLSCTX_ALL,
                Guid.IID("{$IID_NETWORK_COST_MANAGER}"),
                ptr,
            )
            if (!COMUtils.SUCCEEDED(hr) || ptr.value == null) return null
            manager = CostManager(ptr.value!!)
            val (costHr, cost) = manager.getCost()
            return if (COMUtils.SUCCEEDED(costHr)) cost else null
        } finally {
            runCatching { manager?.Release() }
            if (shouldUninitialize) runCatching { Ole32.INSTANCE.CoUninitialize() }
        }
    }

    /**
     * UNRESTRICTED (and not over data limit / approaching limit / roaming / congested) means
     * unmetered. Unknown/zero values are treated as metered for safety.
     */
    fun isUnmeteredCost(cost: Int): Boolean {
        val level = cost and 0xFFFF
        if (level != NLM_CONNECTION_COST_UNRESTRICTED) return false
        val restrictive = NLM_CONNECTION_COST_OVERDATALIMIT or
            NLM_CONNECTION_COST_APPROACHINGDATALIMIT or
            NLM_CONNECTION_COST_ROAMING or
            NLM_CONNECTION_COST_CONGESTED
        return (cost and restrictive) == 0
    }

    private class CostManager(pointer: Pointer) : Unknown(pointer) {
        fun getCost(): Pair<HRESULT, Int> {
            val out = IntByReference()
            @Suppress("UNCHECKED_CAST")
            val hr = _invokeNativeObject(3, arrayOf<Any?>(pointer, out), HRESULT::class.java) as HRESULT
            return hr to out.value
        }
    }
}
