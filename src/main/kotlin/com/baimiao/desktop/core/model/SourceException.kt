package com.baimiao.desktop.core.model

import kotlinx.serialization.SerializationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

sealed class SourceException(message: String? = null, cause: Throwable? = null) : Exception(message, cause) {
    class Network(cause: Throwable? = null) : SourceException("network", cause)
    class Timeout(cause: Throwable? = null) : SourceException("timeout", cause)
    class RateLimited(val retryAfterSeconds: Long? = null) : SourceException("rate_limited")
    class Http(val code: Int, val body: String? = null) : SourceException("http_$code")
    class NotFound : SourceException("not_found")
    class Parse(cause: Throwable? = null) : SourceException("parse", cause)
    class Cancelled : SourceException("cancelled")
    class Unknown(cause: Throwable? = null) : SourceException("unknown", cause)

    val isRetryable: Boolean
        get() = this is Network || this is Timeout || this is RateLimited ||
            (this is Http && (code == 408 || code in 500..599))
}

object SourceErrorMessages {
    fun message(error: Throwable): String = when (val source = error.asSourceException()) {
        is SourceException.Network -> "网络连接失败，请检查网络后再试。"
        is SourceException.Timeout -> "加载超时，请稍后重试。"
        is SourceException.RateLimited -> "请求太频繁了，休息一会儿再试。"
        is SourceException.Http -> when (source.code) {
            404 -> "没有找到这本作品。"
            408 -> "加载超时，请稍后重试。"
            429 -> "请求太频繁了，休息一会儿再试。"
            in 500..599 -> "内容源暂时不可用，请稍后重试。"
            else -> "加载失败，请稍后重试。"
        }
        is SourceException.NotFound -> "没有找到这本作品。"
        is SourceException.Parse -> "内容暂时无法读取，请稍后重试。"
        is SourceException.Cancelled -> "请求已取消。"
        is SourceException.Unknown -> "出现了意外问题，请稍后重试。"
    }

    fun diskMessage(error: Throwable): String = when (error) {
        is java.nio.file.FileSystemException -> "无法写入本地文件，请检查磁盘空间与权限。"
        is java.sql.SQLException -> "本地数据读写失败，请稍后重试。"
        else -> "本地数据操作失败，请稍后重试。"
    }
}

fun Throwable.asSourceException(): SourceException = when (this) {
    is SourceException -> this
    is kotlinx.coroutines.CancellationException -> SourceException.Cancelled()
    is SocketTimeoutException -> SourceException.Timeout(this)
    is InterruptedIOException -> SourceException.Timeout(this)
    is SerializationException -> SourceException.Parse(this)
    is IOException -> SourceException.Network(this)
    else -> SourceException.Unknown(this)
}
