package com.github.waveformplotter

import java.text.MessageFormat
import java.util.Locale
import java.util.ResourceBundle

internal object WaveformMessages {
    var locale: Locale = Locale.getDefault(Locale.Category.DISPLAY)
        set(value) {
            field = value
            bundle = load(value)
        }

    private fun load(locale: Locale) = ResourceBundle.getBundle(
        "messages.WaveformBundle", locale, WaveformMessages::class.java.classLoader,
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
    )
    @Volatile private var bundle = load(locale)

    fun text(key: String, vararg args: Any?): String {
        val current = bundle
        val pattern = current.getString(key)
        return if (args.isEmpty()) pattern else MessageFormat(pattern, current.locale).format(args)
    }
}

internal fun msg(key: String, vararg args: Any?) = WaveformMessages.text(key, *args)
