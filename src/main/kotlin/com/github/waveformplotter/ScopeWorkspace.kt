package com.github.waveformplotter

import java.awt.*
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.plaf.basic.BasicButtonUI

/** Shared Swing view. Acquisition and project persistence belong to WaveformPanel. */
open class ScopeWorkspace(capacity: Int = ChannelData.DEFAULT_CAPACITY) : JPanel(CardLayout()) {
    private val chartBg = Color(0x20292D)
    private val chartFg = Color(0xD4E1E0)
    protected val dataBuffer = DataBuffer(capacity)
    protected val plotCanvas = PlotCanvas(dataBuffer)
    protected val recordBtn = JButton(msg("scope.record"))
    protected val stopBtn = JButton(msg("scope.stop"))
    protected val clearBtn = tool("eraser", msg("scope.clear"))
    protected val exportBtn = tool("download", msg("scope.export"))
    protected val liveWatchBtn = JButton(msg("scope.live"), icon("radio"))
    protected val dataSourceCombo = JComboBox(arrayOf("Telnet", "RTT"))
    protected val freqSpinner = JSpinner(SpinnerNumberModel(50, 1, 2000, 50))
    protected val freqLabel = JLabel("Hz")
    protected val settingsBtn = tool("settings-2", msg("scope.settings"))
    protected val varField = object : JTextField() {
        override fun paintComponent(g: Graphics) {
            super.paintComponent(g)
            if (text.isEmpty() && !hasFocus()) {
                g.color = UIManager.getColor("Label.disabledForeground") ?: Color.GRAY
                g.font = font
                g.drawString(msg("scope.input"), insets.left + 2, (height - g.fontMetrics.height) / 2 + g.fontMetrics.ascent)
            }
        }
    }
    protected val addBtn = tool("plus", msg("scope.add"))
    protected val channelCheckPanel = JPanel()
    protected val statusLabel = JLabel(msg("scope.points", "0"))
    protected val sessionStatusLabel = JLabel(msg("scope.session.off"))
    protected val liveStatusLabel = JLabel()

    private val channelCountLabel = JLabel("0 / 8")
    private val rail = JPanel(BorderLayout())
    private val railToggle = tool("panel-left", msg("scope.rail"), true)
    private var manualRail: Boolean? = null
    private val chartTitle = JLabel(msg("scope.time.title"))
    private val unit = JButton("ms")
    private val time = JToggleButton(msg("scope.time"), true)
    private val fft = JToggleButton("FFT")
    private val grid = JToggleButton(icon("grid-2x2", true), true)
    private val cursorToggle = JToggleButton(icon("crosshair", true), true)
    private val mono = Font(Font.MONOSPACED, Font.PLAIN, 11)
    private val railScroll = JScrollPane(channelCheckPanel)
    private val guideBtn = JButton("?").apply {
        toolTipText = msg("tour.open")
        accessibleContext.accessibleName = toolTipText
        margin = Insets(1, 5, 1, 5)
    }
    private val tour: ScopeTour
    private var demo: TourDemoWorkspace? = null
    protected var onTourDismissed: () -> Unit = {}
    private var revealInput = false

    init {
        val workspace = JPanel(BorderLayout())
        val bar = row().apply {
            border = EmptyBorder(3, 8, 3, 8)
            add(JLabel("Waveform Plotter", icon("activity"), SwingConstants.LEFT).apply {
                font = font.deriveFont(Font.BOLD, 14f)
                iconTextGap = 7
                border = EmptyBorder(0, 1, 0, 10)
            })
            add(Box.createHorizontalStrut(5))
            add(recordBtn)
            add(stopBtn)
            add(divider())
            add(dataSourceCombo)
            add(freqSpinner)
            add(freqLabel)
            add(liveWatchBtn)
            add(divider())
            add(exportBtn)
            add(clearBtn)
            add(settingsBtn)
            add(guideBtn)
        }
        recordBtn.toolTipText = msg("scope.record.tip")
        stopBtn.toolTipText = msg("scope.stop.tip")
        liveWatchBtn.toolTipText = msg("scope.live.tip")
        dataSourceCombo.toolTipText = msg("scope.source")
        freqSpinner.preferredSize = Dimension(78, freqSpinner.preferredSize.height)
        freqSpinner.toolTipText = msg("scope.rate")
        workspace.add(horizontalScroll(bar), BorderLayout.NORTH)

        channelCheckPanel.layout = BoxLayout(channelCheckPanel, BoxLayout.Y_AXIS)
        val railTitle = JPanel(BorderLayout()).apply {
            add(JLabel(msg("scope.channels")).apply { font = font.deriveFont(Font.BOLD, 14f) }, BorderLayout.WEST)
            add(channelCountLabel.apply { font = mono }, BorderLayout.EAST)
        }
        varField.columns = 8
        varField.toolTipText = msg("scope.expression")
        varField.accessibleContext.accessibleName = msg("scope.expression")
        val input = JPanel(BorderLayout(4, 0)).apply {
            add(varField)
            add(addBtn, BorderLayout.EAST)
        }
        val railHead = JPanel(BorderLayout(0, 8)).apply {
            border = EmptyBorder(10, 11, 9, 9)
            add(railTitle, BorderLayout.NORTH)
            add(input)
        }
        railScroll.border = EmptyBorder(0, 0, 0, 0)
        railScroll.horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        railScroll.verticalScrollBar.unitIncrement = 24
        rail.preferredSize = Dimension(212, 0)
        rail.add(railHead, BorderLayout.NORTH)
        rail.add(railScroll)
        workspace.add(rail, BorderLayout.WEST)

        val chartBar = row().apply {
            background = chartBg
            border = EmptyBorder(2, 6, 2, 6)
            add(railToggle)
            add(chartTitle.apply { foreground = chartFg; font = font.deriveFont(Font.BOLD, 14f) })
            add(Box.createHorizontalStrut(8))
            ButtonGroup().apply { add(time); add(fft) }
            for (b in listOf(time, fft)) {
                chartButton(b, if (b === time) msg("scope.time.tip") else msg("scope.fft.tip"), 47)
                add(b)
            }
            add(Box.createHorizontalStrut(4))
            add(unit.apply { chartButton(this, msg("scope.units"), 35) })
            chartButton(grid, msg("scope.grid"), 29)
            chartButton(cursorToggle, msg("scope.cursor"), 29)
            add(grid)
            add(cursorToggle)
            add(tool("scan", msg("scope.fit"), true).apply {
                addActionListener { plotCanvas.resetView(); plotCanvas.repaint() }
            })
        }
        railToggle.addActionListener { manualRail = !rail.isVisible; syncRail() }
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = syncRail()
        })
        time.addActionListener { selectMode(DisplayMode.TIME) }
        fft.addActionListener { selectMode(DisplayMode.FFT) }
        unit.addActionListener {
            plotCanvas.timeUnit = if (plotCanvas.timeUnit == PlotCanvas.TimeUnit.MS) PlotCanvas.TimeUnit.US else PlotCanvas.TimeUnit.MS
            unit.text = plotCanvas.timeUnit.label
            plotCanvas.repaint()
        }
        grid.addActionListener { plotCanvas.showGrid = grid.isSelected; plotCanvas.repaint() }
        cursorToggle.addActionListener { plotCanvas.showCrosshair = cursorToggle.isSelected; plotCanvas.repaint() }
        val chart = JPanel(BorderLayout()).apply {
            add(horizontalScroll(chartBar), BorderLayout.NORTH)
            add(plotCanvas)
        }
        workspace.add(chart)
        val footer = JPanel(BorderLayout(8, 0)).apply {
            border = EmptyBorder(3, 10, 3, 10)
            add(sessionStatusLabel, BorderLayout.WEST)
            add(liveStatusLabel)
            add(statusLabel.apply { font = ScopeTypography.digits(plotCanvas.fontSize) }, BorderLayout.EAST)
        }
        workspace.add(footer, BorderLayout.SOUTH)
        tour = ScopeTour(listOf(
            TourStep("variable", input), TourStep("source", dataSourceCombo),
            TourStep("record", recordBtn), TourStep("live", liveWatchBtn),
            TourStep("fft", fft), TourStep("settings", settingsBtn)
        ), { step ->
            onTourStep(step)
            revealInput = step == "variable"
            syncRail()
            val keys = getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
            val esc = KeyStroke.getKeyStroke("ESCAPE")
            if (step == null) keys.remove(esc) else keys.put(esc, "closeTour")
        }, {
            guideBtn.requestFocusInWindow()
            onTourDismissed()
        })
        actionMap.put("closeTour", object : AbstractAction() {
            override fun actionPerformed(e: java.awt.event.ActionEvent) = tour.close()
        })
        val layers = object : JLayeredPane() {
            override fun getPreferredSize() = workspace.preferredSize
            override fun doLayout() {
                workspace.setBounds(0, 0, width, height)
                tour.setBounds(0, 0, width, height)
            }
        }
        layers.add(workspace, JLayeredPane.DEFAULT_LAYER as Any)
        layers.add(tour, JLayeredPane.PALETTE_LAYER as Any)
        add(layers, "instrument")
        guideBtn.addActionListener { startTour() }
        fft.addActionListener { tour.completed("fft") }
        dataSourceCombo.addActionListener { tour.completed("source") }
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                if (tour.isVisible) SwingUtilities.invokeLater { tour.ensureTargetVisible() }
            }
        })
    }

    protected open fun startTour() {
        if (demo != null) return
        val session = TourDemoWorkspace()
        demo = session
        session.onTourDismissed = {
            releaseDemo()
            guideBtn.requestFocusInWindow()
            onTourDismissed()
        }
        add(session, "demo")
        (layout as CardLayout).show(this, "demo")
        session.begin()
    }

    protected fun releaseDemo() {
        val session = demo ?: return
        demo = null
        session.stop()
        (layout as CardLayout).show(this, "instrument")
        remove(session)
        revalidate()
        repaint()
    }

    protected fun beginLocalTour() = tour.start()
    protected open fun onTourStep(step: String?) {}
    protected fun tourActionCompleted(step: String) = tour.completed(step)

    protected fun selectMode(mode: DisplayMode) {
        time.isSelected = mode == DisplayMode.TIME
        fft.isSelected = mode == DisplayMode.FFT
        plotCanvas.displayMode = mode
        plotCanvas.sampleRateHz = (freqSpinner.value as Number).toDouble()
        chartTitle.text = if (mode == DisplayMode.TIME) msg("scope.time.title") else msg("scope.fft.title")
        unit.isEnabled = mode == DisplayMode.TIME
        plotCanvas.resetView()
        plotCanvas.repaint()
    }

    protected fun addChannelRow(cb: JCheckBox, reading: JLabel, color: Color, remove: () -> Unit) {
        val name = cb.text
        cb.foreground = UIManager.getColor("CheckBox.foreground")
        cb.font = cb.font.deriveFont(Font.BOLD)
        cb.toolTipText = msg("scope.track", name)
        val del = tool("x", msg("scope.remove", name)).apply { addActionListener { remove() } }
        val line = JPanel(BorderLayout()).apply {
            add(cb)
            add(del, BorderLayout.EAST)
        }
        val index = DataBuffer.COLORS.indexOf(color) + 1
        val readout = JPanel(BorderLayout(6, 0)).apply {
            border = EmptyBorder(0, 5, 0, 5)
            add(JLabel("CH %02d".format(index)).apply { font = mono }, BorderLayout.WEST)
            add(reading.apply {
                foreground = UIManager.getColor("Label.foreground")
                font = ScopeTypography.digits(plotCanvas.fontSize, bold = true)
                horizontalAlignment = SwingConstants.RIGHT
            })
        }
        val item = JPanel(BorderLayout(5, 0)).apply {
            this.name = name
            putClientProperty("scope.reading", reading)
            border = EmptyBorder(5, 9, 7, 6)
            add(JPanel().apply { background = color; preferredSize = Dimension(3, 1) }, BorderLayout.WEST)
            add(JPanel(BorderLayout()).apply { add(line); add(readout, BorderLayout.SOUTH) })
            maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
        }
        channelCheckPanel.add(item)
        refreshChannels()
        tour.completed("variable")
    }

    protected fun updateDataFonts() {
        plotCanvas.updateFonts()
        statusLabel.font = ScopeTypography.digits(plotCanvas.fontSize)
        for (row in channelCheckPanel.components.filterIsInstance<JPanel>()) {
            val reading = row.getClientProperty("scope.reading") as? JLabel ?: continue
            reading.font = ScopeTypography.digits(plotCanvas.fontSize, bold = true)
            row.maximumSize = Dimension(Int.MAX_VALUE, row.preferredSize.height)
        }
        revalidate()
        repaint()
    }

    protected fun refreshChannels() {
        channelCountLabel.text = "${channelCheckPanel.componentCount} / ${DataBuffer.MAX_CHANNELS}"
        channelCheckPanel.revalidate()
        channelCheckPanel.repaint()
    }

    private fun syncRail() {
        rail.isVisible = revealInput || (manualRail ?: (width >= 690))
        revalidate()
    }

    private fun horizontalScroll(panel: JPanel): JScrollPane {
        // FlowLayout wraps inside a viewport. Keep one toolbar line and scroll overflow instead.
        val track = JPanel(BorderLayout()).apply { background = panel.background; add(panel, BorderLayout.WEST) }
        return JScrollPane(track, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED).apply {
            border = EmptyBorder(0, 0, 0, 0)
            horizontalScrollBar.unitIncrement = 32
            preferredSize = Dimension(0, panel.preferredSize.height)
            addComponentListener(object : ComponentAdapter() {
                override fun componentResized(e: ComponentEvent) {
                    val h = panel.preferredSize.height + if (width < panel.preferredSize.width) horizontalScrollBar.preferredSize.height else 0
                    if (preferredSize.height != h) { preferredSize = Dimension(0, h); revalidate() }
                }
            })
        }
    }

    private fun row() = JPanel(FlowLayout(FlowLayout.LEFT, 3, 2))
    private fun divider() = JSeparator(SwingConstants.VERTICAL).apply { preferredSize = Dimension(4, 16) }

    private fun chartButton(b: AbstractButton, hint: String, width: Int) {
        b.setUI(BasicButtonUI())
        b.isContentAreaFilled = false
        b.isFocusPainted = true
        b.isOpaque = true
        b.foreground = chartFg
        b.border = EmptyBorder(2, 2, 2, 2)
        b.preferredSize = Dimension(width, 25)
        b.toolTipText = hint
        b.accessibleContext.accessibleName = hint
        b.isRolloverEnabled = true
        fun update() {
            b.border = if (b.hasFocus()) BorderFactory.createLineBorder(chartFg) else EmptyBorder(2, 2, 2, 2)
            b.background = when {
                b.model.isSelected -> Color(0x375854)
                b.model.isRollover -> Color(0x344246)
                else -> chartBg
            }
        }
        b.model.addChangeListener { update() }
        b.addFocusListener(object : java.awt.event.FocusAdapter() {
            override fun focusGained(e: java.awt.event.FocusEvent) = update()
            override fun focusLost(e: java.awt.event.FocusEvent) = update()
        })
        update()
    }

    private fun tool(key: String, hint: String, dark: Boolean = false) = JButton(icon(key, dark)).apply {
        toolTipText = hint
        accessibleContext.accessibleName = hint
        margin = Insets(1, 2, 1, 2)
        preferredSize = Dimension(27, 25)
        if (dark) chartButton(this, hint, 29)
    }

    private fun icon(key: String, dark: Boolean = false): Icon = ScopeIcon(key, dark)
}

/** Tint the Lucide alpha mask with the current IDE label color on each theme change. */
private class ScopeIcon(key: String, private val dark: Boolean) : Icon {
    private val mask = masks.getOrPut(key) {
        ImageIO.read(requireNotNull(javaClass.getResource("/icons/scope/$key.png")))
    }
    private var tint: Color? = null
    private var tinted = mask
    override fun getIconWidth() = 16
    override fun getIconHeight() = 16
    override fun paintIcon(c: Component, g: Graphics, x: Int, y: Int) {
        val color = if (dark) Color(0xC9DAD8) else UIManager.getColor("Label.foreground") ?: Color.DARK_GRAY
        if (color != tint) {
            tinted = BufferedImage(mask.width, mask.height, BufferedImage.TYPE_INT_ARGB)
            val ctx = tinted.createGraphics()
            ctx.drawImage(mask, 0, 0, null)
            ctx.composite = AlphaComposite.SrcIn
            ctx.color = color
            ctx.fillRect(0, 0, mask.width, mask.height)
            ctx.dispose()
            tint = color
        }
        val ctx = g.create() as Graphics2D
        ctx.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        ctx.drawImage(tinted, x, y, 16, 16, null)
        ctx.dispose()
    }
    companion object { private val masks = mutableMapOf<String, BufferedImage>() }
}
