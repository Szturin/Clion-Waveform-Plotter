package com.github.waveformplotter

import java.awt.event.HierarchyEvent
import java.util.Locale
import javax.swing.*
import kotlin.math.PI
import kotlin.math.sin

/** No Project, debugger, acquisition services or persistence are attached to this instrument. */
internal class TourDemoWorkspace : ScopeWorkspace(512) {
    private val labels = linkedMapOf<String, JLabel>()
    private val values = linkedMapOf<String, Double>()
    private val settings = WaveformConfigService.State()
    private var tick = 0L
    private var closed = false
    private var frozen = false
    private val clock = Timer(32) { if (!frozen) sample(8) }

    init {
        sessionStatusLabel.text = msg("demo.badge")
        freqSpinner.value = 250
        plotCanvas.sampleRateHz = 250.0
        freqSpinner.isEnabled = false
        stopBtn.isEnabled = false
        watch("motor.target")
        watch("motor.speed")
        varField.text = "motor.error"
        fun addExpression() {
            val name = varField.text.trim()
            if (name.isNotEmpty() && watch(name)) varField.text = ""
        }
        addBtn.addActionListener { addExpression() }
        varField.addActionListener { addExpression() }
        recordBtn.addActionListener { sample(1); frozen = true; tourActionCompleted("record") }
        liveWatchBtn.addActionListener { frozen = false; tourActionCompleted("live") }
        settingsBtn.addActionListener {
            val dialog = WaveformSettingsDialog(null, settings)
            if (dialog.showAndGet()) {
                dialog.form.applyTo(settings)
                plotCanvas.fontSize = settings.fontSize
                plotCanvas.lineWidth = settings.lineWidth
                plotCanvas.refreshIntervalMs = if (settings.refreshFps == 60) 16 else 33
                updateDataFonts()
                plotCanvas.updateRefreshRate()
            }
        }
        plotCanvas.onStatusUpdate = { count, range -> statusLabel.text = msg("scope.points", count.toString()) + "   |   " + range }
        addHierarchyListener {
            if (it.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) {
                if (isShowing && !closed) clock.start() else clock.stop()
            }
        }
        sample(512)
    }

    fun begin() = beginLocalTour()
    override fun startTour() = begin()

    override fun onTourStep(step: String?) {
        if (step == null) return
        if (step != "live") frozen = false
        selectMode(if (step == "fft" || step == "settings") DisplayMode.FFT else DisplayMode.TIME)
    }

    private fun watch(name: String): Boolean {
        val ch = dataBuffer.addChannel(name) ?: return false
        // Backfill the demo history so a newly introduced trace shares the existing time axis.
        for (i in tick - dataBuffer.tsSize until tick) ch.push(signal(name, i))
        val label = JLabel()
        labels[name] = label
        val check = JCheckBox(name, true)
        addChannelRow(check, label, ch.color) {
            dataBuffer.removeChannel(name)
            labels.remove(name)
            values.remove(name)
            channelCheckPanel.components.firstOrNull { it.name == name }?.let { channelCheckPanel.remove(it) }
            refreshChannels()
        }
        return true
    }

    private fun signal(name: String, i: Long): Double {
        val phase = 2 * PI * 2 * i / 250.0
        val target = sin(phase)
        val speed = 0.84 * sin(phase - 0.55) + 0.10 * sin(phase * 6)
        return when (name) {
            "motor.target" -> target
            "motor.speed" -> speed
            else -> target - speed
        }
    }

    fun sample(count: Int) {
        if (closed) return
        repeat(count) {
            for (name in labels.keys) values[name] = signal(name, tick)
            dataBuffer.pushAll(values, 1_000_000_000L + tick * 4_000_000L)
            tick++
        }
        labels.forEach { (name, label) -> label.text = String.format(Locale.ROOT, "%.3f", values[name]) }
        plotCanvas.repaint()
    }

    fun stop() {
        closed = true
        clock.stop()
        plotCanvas.dispose()
    }
}
