package com.tinyasr.android.internal

import com.tinyasr.android.ResolvedLanguage
import com.tinyasr.android.TinyAsrCatalog
import com.tinyasr.android.TinyAsrException

/** Maps a TinyLID result to an ASR pack/language; LID-only languages produce a typed error. */
internal fun TinyAsrCatalog.resolveDetected(det: LidDetection): ResolvedLanguage {
    val target = lid.toAsr[det.code] ?: throw TinyAsrException.UnsupportedDetectedLanguage(det.code, det.confidence)
    return resolve(target, null) ?: throw TinyAsrException.UnsupportedDetectedLanguage(det.code, det.confidence)
}
