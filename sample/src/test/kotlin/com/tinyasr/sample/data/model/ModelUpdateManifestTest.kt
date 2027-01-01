package com.tinyasr.sample.data.model

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class ModelUpdateManifestTest {
    private lateinit var server: HttpServer
    private lateinit var base: String
    private val requests = CopyOnWriteArrayList<String>()

    @Before fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            requests.add(path)
            when (path) {
                "/ok" -> {
                    val body = "{\"ok\":true}".toByteArray()
                    ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
                }
                "/redirect" -> { ex.responseHeaders.add("Location", "/ok"); ex.sendResponseHeaders(302, -1); ex.close() }
                "/missing-location" -> { ex.sendResponseHeaders(302, -1); ex.close() }
                "/loop" -> { ex.responseHeaders.add("Location", "/loop"); ex.sendResponseHeaders(302, -1); ex.close() }
                "/insecure" -> { ex.responseHeaders.add("Location", "http://example.com/x"); ex.sendResponseHeaders(302, -1); ex.close() }
                "/big-declared" -> { ex.sendResponseHeaders(200, 3_000_000L); ex.close() }
                "/big-stream" -> {
                    ex.sendResponseHeaders(200, 0)
                    ex.responseBody.use { out ->
                        val chunk = ByteArray(64 * 1024) { 'a'.code.toByte() }
                        repeat(40) { out.write(chunk) }
                    }
                }
                "/status500" -> { ex.sendResponseHeaders(500, -1); ex.close() }
                else -> { ex.sendResponseHeaders(404, -1); ex.close() }
            }
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After fun tearDown() { server.stop(0) }

    private fun sha(c: Char) = c.toString().repeat(64)

    private fun validJson(
        speechId: String = "p1", speechFile: String = "p1.tzf", speechKind: String = "pack",
        speechBase: String = "", transBase: String = "", assetBase: String? = null,
        speechRevision: String = "srev1", manifestVersion: Int = 1, epoch: Int = 1, schema: Int = 1,
        speechAssets: String? = null, transAssets: String? = null,
    ): String {
        val sBase = speechBase.ifBlank { "https://speech.example/" }
        val tBase = transBase.ifBlank { "https://trans.example/" }
        val ab = if (assetBase == null) "" else ""","downloadBase":"$assetBase""""
        val sAsset = speechAssets ?: """{"id":"$speechId","file":"$speechFile","downloadFile":"$speechFile.gz","kind":"$speechKind","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"$ab}"""
        val tAsset = transAssets ?: """{"id":"core","file":"core.ttpack","downloadFile":"core.ttpack.gz","kind":"core","gzSize":300,"rawSize":400,"sha256Gz":"${sha('c')}","sha256Raw":"${sha('d')}"$ab}"""
        return """{"schema":$schema,"manifestVersion":$manifestVersion,"catalogEpoch":$epoch,"speech":{"repository":"repo","revision":"rev","modelRevision":"$speechRevision","downloadBase":"$sBase","assets":[$sAsset]},"translation":{"repository":"trepo","revision":"trev","downloadBase":"$tBase","assets":[$tAsset]}}"""
    }

    @Test fun parserAcceptsValidManifestAndAppliesAssetBaseOverride() {
        val m = ModelUpdateManifestParser.parse(validJson(assetBase = "https://cdn.example/packs/"))
        assertEquals(1, m.manifestVersion)
        assertEquals(1, m.catalogEpoch)
        assertEquals("repo", m.speech.repository)
        assertEquals("srev1", m.speech.modelRevision)
        assertEquals("https://speech.example/", m.speech.downloadBase)
        assertEquals(1, m.speech.assets.size)
        val sa = m.speech.assets[0]
        assertEquals("p1", sa.id); assertEquals("p1.tzf", sa.file); assertEquals("https://cdn.example/packs/", sa.downloadBase)
        val desc = sa.toDescriptor(m.speech.downloadBase)
        assertEquals("https://cdn.example/packs/", desc.downloadBase)
        assertEquals(sha('a'), desc.sha256Gz)
        val inherited = ModelUpdateManifestParser.parse(validJson()).speech.assets[0].toDescriptor("https://speech.example/")
        assertEquals("https://speech.example/", inherited.downloadBase)
        val tr = ModelUpdateManifestParser.parse(validJson()).translation
        assertNull(tr.modelRevision)
        assertEquals("trev", tr.revision)
        assertEquals("core", tr.assets[0].id)
        // uppercase hashes normalized to lowercase
        val upper = validJson().replace(sha('a'), sha('a').uppercase())
        assertEquals(sha('a'), ModelUpdateManifestParser.parse(upper).speech.assets[0].sha256Gz)
    }

    @Test fun parserRejectsMalformedAndUnsafeManifests() {
        val bad = listOf(
            "{",
            "{}",
            validJson(schema = 2),
            validJson(manifestVersion = -1),
            validJson(manifestVersion = 0),
            validJson(epoch = 0),
            validJson(epoch = 2),
            validJson(speechRevision = ""),
            validJson(speechBase = "http://evil.example/"),
            validJson(transBase = "ftp://example.com/"),
            validJson(assetBase = "http://evil.example/"),
            validJson(speechId = "../evil"),
            validJson(speechFile = "../evil.tzf"),
            validJson(speechFile = "a/b.tzf"),
            validJson(speechFile = ".."),
            validJson(speechKind = ""),
            validJson(speechAssets = """{"id":"p1","file":"p1.tzf","downloadFile":"p1.tzf.gz","kind":"pack","gzSize":0,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson(speechAssets = """{"id":"p1","file":"p1.tzf","downloadFile":"p1.tzf.gz","kind":"pack","gzSize":100,"rawSize":200,"sha256Gz":"abc","sha256Raw":"${sha('b')}"}"""),
            validJson(speechAssets = """{"id":"tt_fa","file":"p1.tzf","downloadFile":"p1.tzf.gz","kind":"pack","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson(speechAssets = """{"id":"core","file":"p1.tzf","downloadFile":"p1.tzf.gz","kind":"pack","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson(transAssets = """{"id":"fa","file":"fa.ttpack","downloadFile":"fa.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson(transAssets = """{"id":"tt_x","file":"x.ttpack","downloadFile":"x.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"},{"id":"tt_x","file":"x.ttpack","downloadFile":"x.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson(transAssets = """{"id":"tt_x","file":"x.ttpack","downloadFile":"x.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"},{"id":"tt_y","file":"x.ttpack","downloadFile":"y.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson(transAssets = """{"id":"tt_x","file":"x.ttpack","downloadFile":"x.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"},{"id":"tt_y","file":"y.ttpack","downloadFile":"x.ttpack.gz","kind":"language","gzSize":100,"rawSize":200,"sha256Gz":"${sha('a')}","sha256Raw":"${sha('b')}"}"""),
            validJson().replace("\"catalogEpoch\":1,","\"catalogEpoch\":1,\"manifestVersion\":1,"),
            validJson().replace("\"revision\":\"rev\"", "\"revision\":\"rev\\\"evil\""),
            validJson().replace("\"assets\":[", "\"assets\":[] ,\"ignored\":["),
            validJson(speechAssets = ""),
            validJson().replace("\"modelRevision\":\"srev1\"", "\"modelRevision\":\"\""),
        )
        for ((i, json) in bad.withIndex()) {
            try { ModelUpdateManifestParser.parse(json); fail("bad manifest #$i accepted") }
            catch (e: ManifestException) { assertTrue("empty reason #$i", e.message!!.isNotBlank()) }
        }
    }

    @Test fun httpFetcherSupportsHttpsLocalhostRedirectsAndEnforcesBounds() = runBlocking {
        val f = HttpManifestFetcher(connectTimeoutMs = 2000, readTimeoutMs = 2000)
        assertEquals("{\"ok\":true}", f.fetch("$base/ok"))
        assertEquals("{\"ok\":true}", f.fetch("$base/redirect"))
        for (url in listOf("$base/loop", "$base/missing-location", "$base/insecure", "$base/status500", "$base/404", "$base/big-declared", "$base/big-stream", "http://example.com/x", "ftp://example.com/x", "not a url")) {
            try { f.fetch(url); fail("expected failure for $url") } catch (e: ManifestFetchException) { assertTrue(e.message!!.isNotBlank()) }
        }
        // Connection refused (closed port) is wrapped too.
        val dead = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = dead.address.port
        dead.stop(0)
        try { f.fetch("http://127.0.0.1:$port/ok"); fail() } catch (e: ManifestFetchException) { assertTrue(e.message!!.isNotBlank()) }
        assertTrue(requests.contains("/redirect"))
    }
}
