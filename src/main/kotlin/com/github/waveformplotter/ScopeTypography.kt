package com.github.waveformplotter

import java.awt.Font
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import javax.swing.text.StyleContext

internal object ScopeTypography {
    const val DEFAULT_SIZE = 14
    private val family by lazy {
        val available = GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
        listOf("JetBrains Mono", "Consolas").firstOrNull { it in available } ?: Font.MONOSPACED
    }

    fun digits(size: Int, bold: Boolean = false): Font =
        StyleContext.getDefaultStyleContext().getFont(family, if (bold) Font.BOLD else Font.PLAIN, size)

    fun smoothText(g: Graphics2D) {
        val key = RenderingHints.KEY_TEXT_ANTIALIASING
        when (g.getRenderingHint(key)) {
            null, RenderingHints.VALUE_TEXT_ANTIALIAS_DEFAULT, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF ->
                g.setRenderingHint(key, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        }
    }
}
