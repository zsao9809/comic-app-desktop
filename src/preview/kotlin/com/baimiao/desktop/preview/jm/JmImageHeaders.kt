package com.baimiao.desktop.preview.jm

/**
 * Non-secret HTTP headers used for JM CDN image requests.
 *
 * These mirror the values referenced by the Android image layer. They are kept as plain literals
 * in this preview-only image layer so it does not depend on the core protocol constants' member
 * names or compilation order. No signing or protocol secret lives here.
 */
object JmImageHeaders {
    const val USER_AGENT: String =
        "Mozilla/5.0 (Linux; Android 9; V1938CT Build/PQ3A.190705.11211812; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/91.0.4472.114 Safari/537.36"

    const val X_REQUESTED_WITH: String = "com.JMComic3.app"
    const val REFERER: String = "https://www.cdnutc.club"
    const val IMAGE_ACCEPT: String = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

    /** Header snapshot for callers that need to attach the same headers outside the Coil fetcher. */
    fun imageRequestHeaders(): Map<String, String> = linkedMapOf(
        "User-Agent" to USER_AGENT,
        "X-Requested-With" to X_REQUESTED_WITH,
        "Referer" to REFERER,
        "Accept" to IMAGE_ACCEPT,
    )
}
