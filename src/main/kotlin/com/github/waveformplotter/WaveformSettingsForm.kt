package com.github.waveformplotter

import java.awt.*
import java.awt.geom.Path2D
import java.text.ParseException
import javax.swing.*
import javax.swing.border.EmptyBorder
import kotlin.math.sin

internal class WaveformSettingsForm(state: WaveformConfigService.State) : JPanel(BorderLayout()) {
    val tabs = JTabbedPane()
    private val telnet = JSpinner(SpinnerNumberModel(state.telnetPort.coerceIn(1, 65535), 1, 65535, 1))
    private val rtt = JSpinner(SpinnerNumberModel(state.rttPort.coerceIn(1, 65535), 1, 65535, 1))
    private val auto = JCheckBox(msg("settings.auto"), state.rttAutoInit)
    private val start = JTextField(state.rttRamStart, 14)
    private val size = JTextField(state.rttRamSize, 14)
    private val labelSize = JSpinner(SpinnerNumberModel(state.fontSize.coerceIn(8, 20), 8, 20, 1))
    private val stroke = JSpinner(SpinnerNumberModel(state.lineWidth.toDouble().coerceIn(0.5, 5.0), 0.5, 5.0, 0.5))
    private val fps = JComboBox(arrayOf("30 fps", "60 fps")).apply { selectedIndex = if (state.refreshFps >= 60) 1 else 0 }
    private val startLabel = label("settings.address", start)
    private val sizeLabel = label("settings.size", size)

    init {
        for (port in listOf(telnet, rtt)) port.editor = JSpinner.NumberEditor(port, "0")
        val connection = Section()
        connection.heading("settings.network")
        connection.field(label("settings.telnet", telnet), telnet)
        connection.field(label("settings.rtt", rtt), rtt)
        connection.heading("settings.memory")
        auto.toolTipText = msg("settings.auto.tip")
        connection.full(auto)
        for (field in listOf(start, size)) field.toolTipText = msg("settings.scan.tip")
        connection.field(startLabel, start)
        connection.field(sizeLabel, size)
        val hint = JLabel(msg("settings.scan.tip")).apply { foreground = UIManager.getColor("Label.disabledForeground") }
        connection.full(hint)
        fun syncMemory() {
            for (c in listOf(start, size, startLabel, sizeLabel, hint)) c.isEnabled = auto.isSelected
        }
        auto.addItemListener { syncMemory() }
        syncMemory()
        val display = Section()
        display.heading("settings.trace")
        display.field(label("settings.font", labelSize), labelSize)
        display.field(label("settings.width", stroke), stroke)
        display.field(label("settings.refresh", fps), fps)
        display.heading("settings.preview")
        val preview = object : JPanel() {
            init { preferredSize = Dimension(330, 86); background = Color(0x20292D) }
            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                val ctx = g.create() as Graphics2D
                try {
                    ctx.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    ctx.color = Color(0x35474C)
                    for (x in 0 until width step 32) ctx.drawLine(x, 0, x, height)
                    for (y in 0 until height step 24) ctx.drawLine(0, y, width, y)
                    val wave = Path2D.Double()
                    for (x in 0 until width) {
                        val y = height * (0.55 - 0.27 * sin(x * 12.0 / width))
                        if (x == 0) wave.moveTo(0.0, y) else wave.lineTo(x.toDouble(), y)
                    }
                    ctx.color = DataBuffer.COLORS.first()
                    ctx.stroke = BasicStroke((stroke.value as Number).toFloat())
                    ctx.draw(wave)
                    ScopeTypography.smoothText(ctx)
                    ctx.font = ScopeTypography.digits(labelSize.value as Int, bold = true)
                    ctx.drawString("CH 01   -0.128", 8, ctx.fontMetrics.ascent + 4)
                } finally { ctx.dispose() }
            }
        }
        display.full(preview)
        labelSize.addChangeListener { preview.repaint() }
        stroke.addChangeListener { preview.repaint() }
        tabs.addTab(msg("settings.connection"), connection)
        tabs.addTab(msg("settings.display"), display)
        add(tabs)
    }

    data class Issue(val tab: Int, val field: JComponent, val message: String)

    fun checkInputs(): Issue? {
        for ((index, spinner) in listOf(telnet, rtt, labelSize, stroke).withIndex()) {
            try { spinner.commitEdit() } catch (_: ParseException) {
                return Issue(if (index < 2) 0 else 1, spinner, msg("settings.invalid.number"))
            }
        }
        if (!auto.isSelected) return null
        val a = start.text.trim()
        val n = size.text.trim()
        if (a.isEmpty() && n.isEmpty()) return null
        if (a.isEmpty() || n.isEmpty()) return Issue(0, if (a.isEmpty()) start else size, msg("settings.pair"))
        if (unsigned(a) == null) return Issue(0, start, msg("settings.bad.address"))
        if ((unsigned(n) ?: 0uL) == 0uL) return Issue(0, size, msg("settings.bad.size"))
        return null
    }

    private fun unsigned(s: String): ULong? = when {
        s.matches(Regex("0[xX][0-9a-fA-F]+")) -> s.substring(2).toULongOrNull(16)
        s.matches(Regex("[0-9]+")) -> s.toULongOrNull()
        else -> null
    }

    fun applyTo(state: WaveformConfigService.State) {
        state.telnetPort = telnet.value as Int
        state.rttPort = rtt.value as Int
        state.rttAutoInit = auto.isSelected
        state.rttRamStart = start.text.trim()
        state.rttRamSize = size.text.trim()
        state.fontSize = labelSize.value as Int
        state.lineWidth = (stroke.value as Number).toFloat()
        state.refreshFps = if (fps.selectedIndex == 1) 60 else 30
    }

    private fun label(key: String, target: JComponent) = JLabel(msg(key)).apply { labelFor = target }

    private class Section : JPanel(GridBagLayout()) {
        private var row = 0
        init { border = EmptyBorder(0, 12, 10, 12) }

        private fun cell(x: Int) = GridBagConstraints().apply {
            gridx = x; gridy = row
            anchor = GridBagConstraints.LINE_START
            fill = GridBagConstraints.HORIZONTAL
            weightx = if (x == 1) 1.0 else 0.0
            insets = Insets(3, 4, 3, 4)
        }

        fun heading(key: String) {
            val title = JLabel(msg(key)).apply {
                font = font.deriveFont(Font.BOLD)
                border = EmptyBorder(7, 0, 0, 0)
            }
            full(title)
            full(JSeparator())
        }

        fun field(label: JLabel, field: JComponent) {
            add(label, cell(0))
            add(field, cell(1))
            row++
        }

        fun full(c: JComponent) {
            add(c, cell(0).apply { gridwidth = 2; weightx = 1.0 })
            row++
        }
    }
}
