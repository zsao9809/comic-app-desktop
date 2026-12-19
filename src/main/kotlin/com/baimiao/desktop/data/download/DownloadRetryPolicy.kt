package com.baimiao.desktop.data.download

/**
 * Automatic retry configuration for page-list fetch and individual page downloads.
 *
 * [maxAttempts] counts the initial attempt plus retries (default: 1 initial + 3 retries).
 * [delay] is injectable so tests can observe backoff delays without real waiting.
 */
data class DownloadRetryPolicy(
    val maxAttempts: Int = 4,
    val initialDelayMs: Long = 5_000L,
    val factor: Double = 2.0,
    val maxDelayMs: Long = 60_000L,
    val delay: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) {
    /** `maxAttempts <= 0` is treated as a single attempt (no retries). */
    val normalizedMaxAttempts: Int get() = if (maxAttempts <= 0) 1 else maxAttempts

    /**
     * Backoff delay before retry number [retryIndex] (0 = first retry after the first failed attempt),
     * i.e. `initialDelayMs * factor^retryIndex` capped at [maxDelayMs].
     */
    fun delayBeforeRetry(retryIndex: Int): Long {
        val base = initialDelayMs.coerceAtLeast(0L)
        val max = maxDelayMs.coerceAtLeast(0L)
        if (retryIndex <= 0) return base.coerceAtMost(max)
        val safeFactor = if (factor.isNaN() || factor < 0.0) 0.0 else factor
        var value = base.toDouble()
        repeat(retryIndex) {
            value *= safeFactor
            if (!value.isFinite() || value >= max.toDouble()) return max
        }
        if (value <= 0.0) return 0L
        return value.coerceAtMost(max.toDouble()).toLong().coerceAtLeast(0L)
    }
}
