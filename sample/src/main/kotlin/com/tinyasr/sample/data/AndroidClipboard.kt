package com.tinyasr.sample.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.tinyasr.sample.domain.ClipboardWriter

/** Android ClipboardManager implementation of [ClipboardWriter]. */
class AndroidClipboard(context: Context) : ClipboardWriter {
    private val clipboard = context.applicationContext.getSystemService(ClipboardManager::class.java)
    override fun copy(label: String, text: String): Boolean = try {
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text)) ?: return false
        true
    } catch (_: Throwable) { false }

    override fun read(): String? = try {
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) null else clip.getItemAt(0)?.coerceToText(null)?.toString()
    } catch (_: Throwable) { null }
}
