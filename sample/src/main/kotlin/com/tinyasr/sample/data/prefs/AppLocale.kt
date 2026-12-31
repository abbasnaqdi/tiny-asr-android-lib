package com.tinyasr.sample.data.prefs

import android.content.Context
import android.content.res.Configuration
import com.tinyasr.sample.domain.AppLanguage
import java.util.Locale

/** Returns a Context whose resources/configuration use [language] (also updates layout direction). */
fun Context.withAppLocale(language: AppLanguage, setDefault: Boolean = true): Context {
    val locale = Locale.forLanguageTag(language.code)
    if (setDefault) Locale.setDefault(locale)
    val config = Configuration(resources.configuration)
    config.setLocale(locale)
    config.setLayoutDirection(locale)
    return createConfigurationContext(config)
}
