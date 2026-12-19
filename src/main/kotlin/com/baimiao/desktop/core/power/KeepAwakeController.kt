package com.baimiao.desktop.core.power

import com.sun.jna.Library
import com.sun.jna.Native
import java.util.Locale

/** Minimal JNA binding for kernel32!SetThreadExecutionState. */
interface KeepAwakeNativeLibrary : Library {
    fun SetThreadExecutionState(flags: Int): Int
}

/**
 * Prevents the OS from sleeping / turning off the display while reading.
 *
 * On Windows this calls kernel32!SetThreadExecutionState through JNA; everywhere else (or on any
 * loading/call failure) it degrades silently to a no-op. acquire()/release() are idempotent.
 */
class KeepAwakeController(
    private val enabled: () -> Boolean = { isWindowsPlatform() },
    private val setThreadExecutionState: (Int) -> Int = { flags -> Kernel32Holder.setThreadExecutionState(flags) },
) {
    private val lock = Any()
    private var held = false
    private var degraded = false

    val isHeld: Boolean
        get() = synchronized(lock) { held }

    fun acquire() {
        synchronized(lock) {
            if (held || degraded) return
            if (!safeEnabled()) return
            try {
                val result = setThreadExecutionState(KEEP_AWAKE_FLAGS)
                if (result != 0) {
                    held = true
                } else {
                    degraded = true
                }
            } catch (_: Throwable) {
                held = false
                degraded = true
            }
        }
    }

    fun release() {
        synchronized(lock) {
            if (!held) return
            held = false
            try {
                setThreadExecutionState(ES_CONTINUOUS)
            } catch (_: Throwable) {
                degraded = true
            }
        }
    }

    private fun safeEnabled(): Boolean = try {
        enabled()
    } catch (_: Throwable) {
        false
    }

    private object Kernel32Holder {
        private val library: KeepAwakeNativeLibrary? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            if (!isWindowsPlatform()) {
                null
            } else {
                try {
                    Native.load("kernel32", KeepAwakeNativeLibrary::class.java)
                } catch (_: Throwable) {
                    null
                }
            }
        }

        fun setThreadExecutionState(flags: Int): Int {
            val api = library ?: return 0
            return try {
                api.SetThreadExecutionState(flags)
            } catch (_: Throwable) {
                0
            }
        }
    }

    companion object {
        const val ES_CONTINUOUS: Int = -2147483648 // 0x80000000
        const val ES_SYSTEM_REQUIRED: Int = 0x00000001
        const val ES_DISPLAY_REQUIRED: Int = 0x00000002
        val KEEP_AWAKE_FLAGS: Int = ES_CONTINUOUS or ES_SYSTEM_REQUIRED or ES_DISPLAY_REQUIRED

        fun isWindowsPlatform(): Boolean =
            System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT).contains("win")
    }
}
