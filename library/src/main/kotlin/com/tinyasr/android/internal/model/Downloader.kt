package com.tinyasr.android.internal.model

import com.tinyasr.android.AssetDescriptor
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal class DownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Minimal resumable HTTP(S) downloader for model assets (redirects, Range resume, progress, cancellation). */
internal class Downloader(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
) {
    fun download(
        asset: AssetDescriptor,
        baseUrl: String,
        partFile: File,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Unit,
    ) {
        partFile.parentFile?.mkdirs()
        var existing = if (partFile.isFile) partFile.length() else 0L
        if (existing > asset.gzipBytes) {
            partFile.delete()
            existing = 0L
        }
        val base = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        var url = try { URL(base + asset.downloadFile) } catch (e: IOException) { throw DownloadException("bad URL: $e", e) }
        var redirects = 0
        while (true) {
            checkCancelled()
            var conn: HttpURLConnection? = null
            try {
                conn = (url.openConnection() as? HttpURLConnection) ?: throw DownloadException("not an HTTP URL: $url")
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", "tinyasr-android/1.0")
                conn.setRequestProperty("Accept-Encoding", "identity")
                if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
                val code = conn.responseCode
                when (code) {
                    301, 302, 303, 307, 308 -> {
                        val loc = conn.getHeaderField("Location") ?: throw DownloadException("redirect without Location (HTTP $code)")
                        if (++redirects > 5) throw DownloadException("too many redirects")
                        url = URL(url, loc)
                        continue
                    }
                    416 -> {
                        if (existing > 0 && ++redirects <= 5) {
                            partFile.delete()
                            existing = 0L
                            continue
                        }
                        throw DownloadException("HTTP 416 for $url")
                    }
                    200 -> existing = 0L
                    206 -> Unit
                    else -> throw DownloadException("HTTP $code for $url")
                }
                val append = code == 206 && existing > 0
                if (!append) existing = 0L
                FileOutputStream(partFile, append).use { out ->
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var total = existing
                        while (true) {
                            checkCancelled()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (total + n > asset.gzipBytes) {
                                throw DownloadException("download exceeds expected size ${asset.gzipBytes} bytes")
                            }
                            out.write(buf, 0, n)
                            total += n
                            onProgress(total, asset.gzipBytes)
                        }
                    }
                    out.flush()
                }
                if (partFile.length() != asset.gzipBytes) {
                    throw DownloadException("incomplete download: got ${partFile.length()} of ${asset.gzipBytes} bytes")
                }
                return
            } catch (e: IOException) {
                throw DownloadException("download error: ${e.message}", e)
            } finally {
                conn?.disconnect()
            }
        }
    }
}
