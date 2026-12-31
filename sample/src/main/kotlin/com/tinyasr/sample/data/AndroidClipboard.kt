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
}
