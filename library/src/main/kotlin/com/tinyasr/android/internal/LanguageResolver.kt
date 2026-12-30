package com.tinyasr.android.internal

import com.tinyasr.android.ResolvedLanguage
import com.tinyasr.android.TinyAsrCatalog

internal object LanguageResolver {
    private fun eq(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        for (i in a.indices) {
            val x = a[i]
            val y = b[i]
            if (x.equals(y, ignoreCase = true)) continue
            if ((x == '-' || x == '_') && (y == '-' || y == '_')) continue
            return false
        }
        return true
    }

    fun resolve(catalog: TinyAsrCatalog, code: String, packId: String? = null): ResolvedLanguage? {
        val raw = code.trim()
        if (raw.isEmpty() || eq(raw, "auto")) return null
        val pool = if (packId == null) catalog.allLanguageEntries
        else catalog.allLanguageEntries.filter { it.packId == packId }
        val exact = pool.filter { eq(it.code, raw) }
        if (exact.isNotEmpty()) {
            val chosen = exact.firstOrNull { it.defaultForBase } ?: exact.first()
            return ResolvedLanguage(chosen, catalog.pack(chosen.packId))
        }
        if (packId != null) {
            val pack = catalog.packsById[packId] ?: return null
            val first = pack.languages.firstOrNull { c -> eq(c.split('-', '_').first(), raw) } ?: return null
            val info = pool.first { it.code == first }
            return ResolvedLanguage(info, pack)
        }
        val canonical = catalog.languages.firstOrNull { it.defaultForBase && eq(it.baseCode, raw) } ?: return null
        return ResolvedLanguage(canonical, catalog.pack(canonical.packId))
    }
}
