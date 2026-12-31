package com.tinyasr.sample.domain

/** Pure transcript helpers shared by the UI, the IME and tests. */
object Transcript {
    fun join(committed: String, partial: String): String {
        if (committed.isEmpty()) return partial
        if (partial.isEmpty()) return committed
        val last = committed.last()
        val first = partial.first()
        return if (last.isWhitespace() || first.isWhitespace()) committed + partial else "$committed $partial"
    }

    /** Bidi direction heuristic: any strong RTL letter (Arabic/Hebrew blocks) in the text wins. */
    fun isRtl(text: String): Boolean {
        for (c in text) {
            if (c.code in 0x0590..0x08FF || c.code in 0xFB1D..0xFEFF || c.code in 0x0750..0x077F) return true
            if (c in 'A'..'Z' || c in 'a'..'z' || c.code in 0x00C0..0x024F || c.code in 0x0370..0x04FF ||
                c.code in 0x0900..0x0DFF || c.code in 0x3040..0x9FFF || c.code in 0xAC00..0xD7AF
            ) return false
        }
        return false
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format("%.1f MB", mb)
        return String.format("%.2f GB", mb / 1024.0)
    }
}
