package com.github.waveformplotter

import java.awt.*
import java.awt.geom.Area
import java.awt.geom.RoundRectangle2D
import javax.swing.*
import javax.swing.border.EmptyBorder

internal data class TourStep(val id: String, val target: JComponent)

/** A tool-window-local spotlight. Only the highlighted control and the guide accept clicks. */
internal class ScopeTour(
    private val steps: List<TourStep>,
    private val reveal: (String?) -> Unit,
    private val dismissed: () -> Unit
) : JPanel(null) {
    private val accent = Color(0x57D5B0)
    private val progress = JLabel()
    private val title = JLabel().apply { font = font.deriveFont(Font.BOLD) }
    private val body = JTextArea().apply {
        isEditable = false
        isFocusable = false
        isOpaque = false
        lineWrap = true
        wrapStyleWord = true
        font = UIManager.getFont("Label.font")
        foreground = UIManager.getColor("Label.foreground")
    }
    private val back = JButton(msg("tour.back")).apply { addActionListener { showStep(index - 1) } }
    private val forward = JButton().apply { addActionListener { if (index == steps.lastIndex) close() else showStep(index + 1) } }
    private val skip = JButton(msg("tour.skip")).apply { addActionListener { close() } }
    private val card = JPanel(BorderLayout(0, 6)).apply {
        border = BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(accent), EmptyBorder(8, 10, 8, 10))
        add(JPanel(BorderLayout(6, 0)).apply { add(title); add(progress, BorderLayout.LINE_END) }, BorderLayout.NORTH)
        add(body)
        add(JPanel(FlowLayout(FlowLayout.TRAILING, 3, 0)).apply { add(skip); add(back); add(forward) }, BorderLayout.SOUTH)
    }
    private var index = -1
    val current: String? get() = steps.getOrNull(index)?.id

    init {
        isOpaque = false
        isVisible = false
        add(card)
    }

    fun start() { showStep(0); forward.requestFocusInWindow() }

    fun completed(id: String) {
        if (current == id && index < steps.lastIndex) showStep(index + 1)
    }

    fun close() {
        if (index < 0) return
        index = -1
        isVisible = false
        reveal(null)
        dismissed()
        parent?.repaint()
    }

    private fun showStep(i: Int) {
        if (i !in steps.indices) return
        index = i
        val (id, _) = steps[i]
        isVisible = true
        reveal(id)
        title.text = msg("tour.$id.title")
        body.text = msg("tour.$id.body")
        progress.text = "${i + 1} / ${steps.size}"
        back.isEnabled = i > 0
        forward.text = msg(if (i == steps.lastIndex) "tour.finish" else "tour.next")
        forward.accessibleContext.accessibleDescription = "${title.text}. ${body.text}"
        revalidate()
        repaint()
        SwingUtilities.invokeLater { if (current == id) ensureTargetVisible() }
    }

    fun ensureTargetVisible() {
        val t = steps.getOrNull(index)?.target ?: return
        t.scrollRectToVisible(Rectangle(0, 0, t.width, t.height))
        doLayout()
        repaint()
    }

    private fun targetBounds(): Rectangle {
        val t = steps.getOrNull(index)?.target ?: return Rectangle()
        val r = SwingUtilities.convertRectangle(t, t.visibleRect, this)
        if (r.isEmpty) return Rectangle()
        r.grow(2, 2)
        return r.intersection(Rectangle(0, 0, width, height))
    }

    override fun contains(x: Int, y: Int): Boolean =
        card.bounds.contains(x, y) || !targetBounds().contains(x, y)

    override fun doLayout() {
        if (index < 0 || width <= 0 || height <= 0) return
        val w = minOf(318, (width - 8).coerceAtLeast(1))
        body.setSize((w - 22).coerceAtLeast(1), Short.MAX_VALUE.toInt())
        val h = minOf(card.preferredSize.height, height)
        val r = targetBounds()
        val x = r.x.coerceIn(0, width - w)
        val locations = listOf(Point(x, r.y + r.height + 7), Point(x, r.y - h - 7),
            Point(r.x + r.width + 7, r.y), Point(r.x - w - 7, r.y))
        val p = locations.map { Point(it.x.coerceIn(0, width - w), it.y.coerceIn(0, height - h)) }
            .minBy { val overlap = Rectangle(it.x, it.y, w, h).intersection(r)
                overlap.width.coerceAtLeast(0) * overlap.height.coerceAtLeast(0) }
        card.setBounds(p.x, p.y, w, h)
        card.doLayout()
    }

    override fun paintComponent(g: Graphics) {
        val r = targetBounds()
        val ctx = g.create() as Graphics2D
        try {
            ctx.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val hole = RoundRectangle2D.Double(r.x.toDouble(), r.y.toDouble(), r.width.toDouble(), r.height.toDouble(), 7.0, 7.0)
            ctx.color = Color(8, 15, 18, 88)
            ctx.fill(Area(Rectangle(0, 0, width, height)).apply { subtract(Area(hole)) })
            ctx.color = accent
            ctx.stroke = BasicStroke(2f)
            ctx.draw(hole)
        } finally { ctx.dispose() }
    }
}
