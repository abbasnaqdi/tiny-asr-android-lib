package com.tinyasr.sample.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.Transcript

/** Lightweight classic-View keyboard panel (no Compose) for maximum IME performance. */
class VoiceImeView(context: Context) : LinearLayout(context) {
    val status: TextView
    val transcript: TextView
    val copyButton: TextView
    val clearButton: TextView
    val micButton: TextView
    val languageButton: TextView
    val hideButton: TextView
    val backspaceButton: TextView
    val spaceButton: TextView
    val enterButton: TextView
    val openAppButton: TextView
    private val brand: TextView

    private data class Palette(
        val panel: Int, val key: Int, val text: Int, val muted: Int,
        val primary: Int, val onPrimary: Int, val accent: Int, val onAccent: Int,
    )

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = ResourcesCompat.getDrawable(resources, R.drawable.bg_ime_panel, context.theme)
        LayoutInflater.from(context).inflate(R.layout.voice_ime, this, true)
        status = findViewById(R.id.ime_status)
        transcript = findViewById(R.id.ime_transcript)
        copyButton = findViewById(R.id.ime_copy_button)
        clearButton = findViewById(R.id.ime_clear_button)
        micButton = findViewById(R.id.ime_mic_button)
        languageButton = findViewById(R.id.ime_lang_button)
        hideButton = findViewById(R.id.ime_hide_button)
        backspaceButton = findViewById(R.id.ime_backspace_button)
        spaceButton = findViewById(R.id.ime_space_button)
        enterButton = findViewById(R.id.ime_enter_button)
        openAppButton = findViewById(R.id.ime_open_app)
        brand = findViewById(R.id.ime_brand)
        val face = ResourcesCompat.getFont(context, R.font.vazirmatn_medium) ?: Typeface.DEFAULT
        val regular = ResourcesCompat.getFont(context, R.font.vazirmatn_regular) ?: Typeface.DEFAULT
        brand.typeface = face
        status.typeface = regular
        transcript.typeface = face
        for (v in listOf(copyButton, clearButton, micButton, languageButton, hideButton, backspaceButton, spaceButton, enterButton, openAppButton)) v.typeface = face
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    fun applyTheme(dark: Boolean) {
        val p = if (dark) Palette(0xFF23211E.toInt(), 0xFF2E2B27.toInt(), 0xFFF3EEE6.toInt(), 0xFFBBB2A6.toInt(),
            0xFFE59A7B.toInt(), 0xFF3D1B0D.toInt(), 0xFF4B2A1D.toInt(), 0xFFF8DCCF.toInt())
        else Palette(0xFFF0EAE0.toInt(), 0xFFFFFDF9.toInt(), 0xFF1F1D1A.toInt(), 0xFF6E665C.toInt(),
            0xFFC6613F.toInt(), 0xFFFFFFFF.toInt(), 0xFFF7E3D9.toInt(), 0xFF43200F.toInt())
        backgroundTintList = ColorStateList.valueOf(p.panel)
        brand.setTextColor(p.text)
        status.setTextColor(p.muted)
        transcript.setTextColor(p.text)
        for (v in listOf(clearButton, hideButton, backspaceButton, spaceButton, enterButton, openAppButton)) {
            v.backgroundTintList = ColorStateList.valueOf(p.key)
            v.setTextColor(p.text)
        }
        for (v in listOf(copyButton, languageButton)) {
            v.backgroundTintList = ColorStateList.valueOf(p.key)
            v.setTextColor(p.text)
        }
        languageButton.backgroundTintList = ColorStateList.valueOf(p.accent)
        languageButton.setTextColor(p.onAccent)
        micButton.backgroundTintList = ColorStateList.valueOf(p.primary)
        micButton.setTextColor(p.onPrimary)
        openAppButton.backgroundTintList = ColorStateList.valueOf(p.accent)
        openAppButton.setTextColor(p.onAccent)
        copyButton.backgroundTintList = ColorStateList.valueOf(p.accent)
        copyButton.setTextColor(p.onAccent)
    }

    fun bind(
        onMic: () -> Unit,
        onCopy: () -> Unit,
        onClear: () -> Unit,
        onLanguage: () -> Unit,
        onBackspace: () -> Unit,
        onSpace: () -> Unit,
        onEnter: () -> Unit,
        onHide: () -> Unit,
        onOpenApp: () -> Unit,
    ) {
        micButton.setOnClickListener { onMic() }
        copyButton.setOnClickListener { onCopy() }
        clearButton.setOnClickListener { onClear() }
        languageButton.setOnClickListener { onLanguage() }
        backspaceButton.setOnClickListener { onBackspace() }
        spaceButton.setOnClickListener { onSpace() }
        enterButton.setOnClickListener { onEnter() }
        hideButton.setOnClickListener { onHide() }
        openAppButton.setOnClickListener { onOpenApp() }
    }

    fun render(state: VoiceImeState, strings: ImeStrings) {
        status.text = state.status
        val hasText = state.transcript.isNotBlank()
        transcript.text = if (hasText) state.transcript else strings.empty()
        transcript.alpha = if (hasText) 1f else 0.55f
        transcript.layoutDirection = if (Transcript.isRtl(state.transcript)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        copyButton.text = if (state.copied) strings.copied() else strings.copy()
        copyButton.isEnabled = hasText
        copyButton.alpha = if (hasText) 1f else 0.45f
        copyButton.contentDescription = copyButton.text
        clearButton.text = strings.clear()
        clearButton.contentDescription = clearButton.text
        micButton.text = if (state.listening) strings.micStop() else strings.micStart()
        micButton.contentDescription = micButton.text
        languageButton.text = strings.languageLabel(state.language)
        languageButton.contentDescription = strings.languageLabel(state.language)
        hideButton.text = "⌄"
        hideButton.contentDescription = strings.hide()
        backspaceButton.text = "⌫"
        backspaceButton.contentDescription = strings.backspace()
        spaceButton.text = strings.space()
        spaceButton.contentDescription = spaceButton.text
        enterButton.text = "↵"
        enterButton.contentDescription = strings.enter()
        openAppButton.text = strings.openApp()
        openAppButton.contentDescription = openAppButton.text
        openAppButton.visibility = if (state.permissionNeeded) View.VISIBLE else View.GONE
    }
}
