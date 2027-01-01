package com.tinyasr.sample.data.model

import com.tinyasr.android.AssetDescriptor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal const val UPDATE_MANIFEST_SCHEMA = 1
internal const val UPDATE_MANIFEST_CATALOG_EPOCH = 1
internal const val UPDATE_MANIFEST_MAX_BYTES = 2 * 1024 * 1024
internal const val UPDATE_MANIFEST_MAX_ASSETS = 600
const val DEFAULT_UPDATE_MANIFEST_URL = com.tinyasr.sample.domain.STABLE_UPDATE_MANIFEST_URL
const val BETA_UPDATE_MANIFEST_URL = com.tinyasr.sample.domain.BETA_UPDATE_MANIFEST_URL

internal class ManifestException(
    message: String,
    cause: Throwable? = null,
    val appUpdateRequired: Boolean = false,
) : Exception(message, cause)

internal data class ManifestAsset(
    val id: String,
    val file: String,
    val downloadFile: String,
    val kind: String,
    val gzipBytes: Long,
    val rawBytes: Long,
    val sha256Gz: String,
    val sha256Raw: String,
    val downloadBase: String?,
) {
    fun toDescriptor(defaultBase: String): AssetDescriptor = AssetDescriptor(
        id = id,
        file = file,
        downloadFile = downloadFile,
        gzipBytes = gzipBytes,
        rawBytes = rawBytes,
        sha256Gz = sha256Gz,
        sha256Raw = sha256Raw,
        downloadBase = downloadBase ?: defaultBase,
    )
}

internal data class ManifestCatalog(
    val repository: String,
    val revision: String,
    val modelRevision: String?,
    val downloadBase: String,
    val assets: List<ManifestAsset>,
)

internal data class ModelUpdateManifest(
    val manifestVersion: Int,
    val catalogEpoch: Int,
    val speech: ManifestCatalog,
    val translation: ManifestCatalog,
)

/** Fetches the update manifest text. Implementations may customize transport (tests inject fakes). */
fun interface ManifestFetcher {
    suspend fun fetch(url: String): String
}

class ManifestFetchException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Minimal bounded HTTPS manifest fetcher (localhost HTTP allowed for tests; redirects validated). */
class HttpManifestFetcher(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
    private val totalTimeoutMs: Long = 30_000,
) : ManifestFetcher {
    override suspend fun fetch(url: String): String {
        val initial = try { URL(url) } catch (e: IOException) { throw ManifestFetchException("bad update URL: ${e.message}", e) }
        var current = initial
        var redirects = 0
        val deadline = System.nanoTime() + totalTimeoutMs * 1_000_000L
        fun checkBudget() {
            if (System.nanoTime() > deadline) throw ManifestFetchException("update manifest fetch timed out")
        }
        while (true) {
            currentCoroutineContext().ensureActive()
            checkBudget()
            if (!isAllowedUrl(current)) throw ManifestFetchException("insecure update URL: $current")
            var conn: HttpURLConnection? = null
            try {
                conn = (current.openConnection() as? HttpURLConnection)
                    ?: throw ManifestFetchException("not an HTTP URL: $current")
                conn.instanceFollowRedirects = false
                conn.requestMethod = "GET"
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.useCaches = false
                conn.setRequestProperty("User-Agent", "tinyasr-android/1.4")
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("Accept-Encoding", "identity")
                val code = conn.responseCode
                when (code) {
                    301, 302, 303, 307, 308 -> {
                        val location = conn.getHeaderField("Location")
                            ?: throw ManifestFetchException("redirect without Location (HTTP $code)")
                        if (++redirects > 5) throw ManifestFetchException("too many redirects")
                        val next = URL(current, location)
                        if (!isAllowedUrl(next)) throw ManifestFetchException("insecure redirect to $next")
                        current = next
                        continue
                    }
                    200 -> Unit
                    else -> throw ManifestFetchException("HTTP $code for update manifest")
                }
                val declared = conn.contentLengthLong
                if (declared > UPDATE_MANIFEST_MAX_BYTES) throw ManifestFetchException("update manifest too large ($declared bytes)")
                val out = ByteArrayOutputStream()
                conn.inputStream.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        checkBudget()
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > UPDATE_MANIFEST_MAX_BYTES) throw ManifestFetchException("update manifest too large")
                        out.write(buf, 0, n)
                    }
                }
                return out.toString(Charsets.UTF_8.name())
            } catch (e: ManifestFetchException) {
                throw e
            } catch (e: IOException) {
                throw ManifestFetchException("update manifest fetch failed: ${e.message}", e)
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun isAllowedUrl(url: URL): Boolean {
        if (url.protocol == "https") return true
        return url.protocol == "http" && url.host in setOf("127.0.0.1", "localhost", "10.0.2.2")
    }
}

internal object ModelUpdateManifestParser {
    private val shaRegex = Regex("^[0-9a-fA-F]{64}$")
    private val safeName = Regex("^[A-Za-z0-9_.-]{1,128}$")
    private val safeId = Regex("^[A-Za-z0-9_.-]{1,64}$")
    private val safeRevision = Regex("^[A-Za-z0-9._+:-]{1,128}$")
    private val safeKind = Regex("^[A-Za-z0-9_-]{1,32}$")

    fun parse(json: String): ModelUpdateManifest {
        try {
            val root = Json.parse(json).asObject()
            val schema = root.int("schema")
            if (schema != UPDATE_MANIFEST_SCHEMA) throw ManifestException("unsupported update manifest schema: $schema")
            val version = root.int("manifestVersion")
            if (version <= 0) throw ManifestException("invalid manifestVersion: $version")
            val epoch = root.int("catalogEpoch")
            if (epoch < UPDATE_MANIFEST_CATALOG_EPOCH) throw ManifestException("update manifest epoch too old: $epoch")
            if (epoch > UPDATE_MANIFEST_CATALOG_EPOCH) {
                throw ManifestException("update manifest requires a newer app version (epoch $epoch)", appUpdateRequired = true)
            }
            val speech = parseCatalog(root.obj("speech"), defaultModelRevision = true)
            val translation = parseCatalog(root.obj("translation"), defaultModelRevision = false)
            val seen = HashSet<String>()
            val seenFiles = HashSet<String>()
            val seenDownloads = HashSet<String>()
            var count = 0
            for (a in speech.assets + translation.assets) {
                if (++count > UPDATE_MANIFEST_MAX_ASSETS) throw ManifestException("update manifest has too many assets")
                if (!seen.add(a.id)) throw ManifestException("duplicate asset id in manifest: ${a.id}")
                if (!seenFiles.add(a.file)) throw ManifestException("duplicate asset file in manifest: ${a.file}")
                if (!seenDownloads.add(a.downloadFile)) throw ManifestException("duplicate asset downloadFile in manifest: ${a.downloadFile}")
            }
            if (speech.assets.any { it.id == "core" || it.id.startsWith("tt_") }) {
                throw ManifestException("translation-namespaced asset in speech catalog")
            }
            if (translation.assets.any { it.id != "core" && !it.id.startsWith("tt_") }) {
                throw ManifestException("speech-namespaced asset in translation catalog")
            }
            return ModelUpdateManifest(version, epoch, speech, translation)
        } catch (e: ManifestException) {
            throw e
        } catch (e: JsonParseException) {
            throw ManifestException("malformed update manifest: ${e.message}", e)
        }
    }

    private fun parseCatalog(o: JsonObject, defaultModelRevision: Boolean): ManifestCatalog {
        val repository = o.string("repository")
        val revision = o.string("revision")
        if (repository.isBlank() || repository.length > 256 || !safeRevision.matches(revision)) throw ManifestException("invalid catalog revision metadata")
        val modelRevision = if (defaultModelRevision) {
            o.optString("modelRevision")?.takeIf { safeRevision.matches(it) } ?: throw ManifestException("missing modelRevision")
        } else o.optString("modelRevision")?.takeIf { safeRevision.matches(it) }
        val base = validateBaseUrl(o.string("downloadBase"))
        val items = o.array("assets").items
        if (items.isEmpty() || items.size > UPDATE_MANIFEST_MAX_ASSETS) throw ManifestException("invalid asset list size")
        val assets = items.map { item ->
            val a = item.asObject()
            val id = a.string("id")
            val file = a.string("file")
            val downloadFile = a.string("downloadFile")
            val kind = a.string("kind")
            val gz = a.long("gzSize")
            val raw = a.long("rawSize")
            val shaGz = a.string("sha256Gz")
            val shaRaw = a.string("sha256Raw")
            val assetBase = a.optString("downloadBase")?.takeIf { it.isNotBlank() }?.let { validateBaseUrl(it) }
            if (!safeId.matches(id)) throw ManifestException("invalid asset id: $id")
            if (!safeName.matches(file) || !safeName.matches(downloadFile)) throw ManifestException("invalid asset file name for $id")
            if (file == "." || file == ".." || downloadFile == "." || downloadFile == "..") throw ManifestException("invalid asset file name for $id")
            if (!safeKind.matches(kind)) throw ManifestException("invalid asset kind for $id")
            if (gz <= 0 || raw <= 0 || gz > 2_000_000_000L || raw > 2_000_000_000L) throw ManifestException("invalid asset size for $id")
            if (!shaRegex.matches(shaGz) || !shaRegex.matches(shaRaw)) throw ManifestException("invalid asset sha256 for $id")
            ManifestAsset(id, file, downloadFile, kind, gz, raw, shaGz.lowercase(), shaRaw.lowercase(), assetBase)
        }
        return ManifestCatalog(repository, revision, modelRevision, base, assets)
    }

    private fun validateBaseUrl(raw: String): String {
        val u = try { URL(raw) } catch (e: IOException) { throw ManifestException("invalid downloadBase URL: $raw", e) }
        val ok = u.protocol == "https" || (u.protocol == "http" && u.host in setOf("127.0.0.1", "localhost", "10.0.2.2"))
        if (!ok) throw ManifestException("insecure downloadBase URL: $raw")
        return raw
    }
}
