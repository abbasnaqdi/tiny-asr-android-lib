package com.tinyasr.sample.data.model
import com.tinyasr.sample.domain.*

import com.tinyasr.android.AssetDescriptor
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class DownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Minimal resumable HTTP(S) downloader for model assets (redirects, Range resume, progress, cancellation). */
class Downloader(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
    private val totalTimeoutMs: Long = 10 * 60 * 1000L,
) {
    private fun isAllowedUrl(url: URL): Boolean {
        if (url.protocol == "https") return true
        return url.protocol == "http" && url.host in setOf("127.0.0.1", "localhost", "10.0.2.2")
    }

    fun download(
        asset: AssetDescriptor,
        baseUrl: String,
        partFile: File,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Unit,
    ) {
        val base = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val url = try { URL(base + asset.downloadFile) } catch (e: IOException) { throw DownloadException("bad URL: $e", e) }
        downloadUrl(url, asset, partFile, onProgress, checkCancelled, rejectInsecureInitial = true)
    }

    fun downloadFrom(urlString: String, asset: AssetDescriptor, partFile: File, onProgress: (Long, Long) -> Unit, checkCancelled: () -> Unit) {
        val url = try { URL(urlString) } catch (e: IOException) { throw DownloadException("bad URL: $e", e) }
        downloadUrl(url, asset, partFile, onProgress, checkCancelled, rejectInsecureInitial = true)
    }

    private fun downloadUrl(
        initialUrl: URL,
        asset: AssetDescriptor,
        partFile: File,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Unit,
        rejectInsecureInitial: Boolean,
    ) {
        if (rejectInsecureInitial && !isAllowedUrl(initialUrl)) throw DownloadException("insecure URL: $initialUrl")
        partFile.parentFile?.mkdirs()
        var existing = if (partFile.isFile) partFile.length() else 0L
        if (existing > asset.gzipBytes) {
            partFile.delete()
            existing = 0L
        }
        var url = initialUrl
        var redirects = 0
        val deadline = System.nanoTime() + totalTimeoutMs * 1_000_000L
        fun checkBudget() { if (System.nanoTime() > deadline) throw DownloadException("download timed out for $initialUrl") }
        while (true) {
            checkCancelled()
            checkBudget()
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
                        val next = URL(url, loc)
                        if (!isAllowedUrl(next)) throw DownloadException("insecure redirect to $next")
                        url = next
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
                if (append) {
                    val range = conn.getHeaderField("Content-Range")
                    val okRange = range != null && range.startsWith("bytes $existing-")
                    if (!okRange) {
                        partFile.delete()
                        existing = 0L
                        if (++redirects > 5) throw DownloadException("server returned an invalid Content-Range for resume")
                        continue
                    }
                }
                if (!append) existing = 0L
                FileOutputStream(partFile, append).use { out ->
                    conn.inputStream.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var total = existing
                        while (true) {
                            checkCancelled()
                            checkBudget()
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
