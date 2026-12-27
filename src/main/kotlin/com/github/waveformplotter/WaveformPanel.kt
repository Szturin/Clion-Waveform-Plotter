package com.github.waveformplotter

import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.FileSaverDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.JBColor
import java.awt.*
import javax.swing.*

class WaveformPanel(private val project: Project) : ScopeWorkspace(), Disposable {
    // The plot refresh drives UI reads; a fast sampler must not enqueue an EDT task per sample.
    private val collector = WatchVariableCollector(dataBuffer) {}
    private val liveWatchService = LiveWatchService(dataBuffer) {}
    private val rttService = RttService(dataBuffer) {}
    private var displayedVersion = -1L
    private val sessionListener = DebugSessionListener(project, collector) { active ->
        SwingUtilities.invokeLater { updateSessionState(active) }
    }

    // 勾选框列表
    private val channelCheckboxes = mutableMapOf<String, JCheckBox>()
    // 变量实时值标签
    private val channelValueLabels = mutableMapOf<String, JLabel>()

    private val log = Logger.getInstance(WaveformPanel::class.java)
    private var hasActiveSession = false

    // Live Watch 按钮颜色
    private val colorIdle = JBColor(Color(0x616161), Color(0xBDBDBD))
    private val colorRunning = JBColor(Color(0x2E7D32), Color(0x81C784))
    private val colorError = JBColor(Color(0xB71C1C), Color(0xEF9A9A))

    init {
        buildUI()
        restoreConfig()
        val preferences = WaveformConfigService.getInstance(project)
        onTourDismissed = { preferences.state.tourDismissed = true }
        if (!preferences.state.tourDismissed) {
            val listener = object : java.awt.event.HierarchyListener {
                override fun hierarchyChanged(e: java.awt.event.HierarchyEvent) {
                    if (!isShowing) return
                    removeHierarchyListener(this)
                    SwingUtilities.invokeLater { if (isShowing && !preferences.state.tourDismissed) startTour() }
                }
            }
            addHierarchyListener(listener)
        }
        setupLiveWatchCallbacks()
        sessionListener.init()
        updateButtonStates()

        plotCanvas.onStatusUpdate = { sampleCount, yRange ->
            SwingUtilities.invokeLater {
                if (displayedVersion != dataBuffer.version) {
                    displayedVersion = dataBuffer.version
                    updateChannelValues()
                }
                val base = msg("scope.points", sampleCount.toString()) + "   |   $yRange"
                statusLabel.text = base
                if (liveWatchService.isRunning.get() || rttService.isRunning.get()) {
                    updateLiveStatus()
                }
            }
        }

        Disposer.register(project, this)
    }

    private fun setupLiveWatchCallbacks() {
        // Debug 会话首次暂停：自动获取 ELF 路径并加载符号（静默/隐藏）
        sessionListener.onSessionStarted = { session ->
            autoLoadElfSymbols(session)
        }

        // MCU 暂停时：如果 Live Watch 开启且有未解析的变量，自动解析
        sessionListener.onSessionPaused = { session ->
            if (liveWatchService.isRunning.get()) {
                val unresolved = collector.trackedVariables.filter { name ->
                    liveWatchService.getResolvedEntries()[name] == null
                }
                if (unresolved.isNotEmpty()) {
                    liveWatchService.resolveVariables(session, unresolved) { count ->
                        log.info("Auto-resolved $count variables during pause")
                    }
                }
            }
        }

        // MCU 恢复时：自动重启采集（如果 Live Watch 按钮已激活）
        sessionListener.onSessionResumed = { _ ->
            // 采集在 timer 中自动进行，无需额外操作
        }
    }

    private fun buildUI() {
        recordBtn.addActionListener { startRecording() }
        stopBtn.addActionListener { stopRecording() }
        clearBtn.addActionListener { clearAll() }
        exportBtn.addActionListener { exportCsv() }
        liveWatchBtn.addActionListener { toggleLiveWatch() }
        dataSourceCombo.addActionListener { onDataSourceChanged() }
        settingsBtn.addActionListener { showSettingsDialog() }
        addBtn.addActionListener { addVariable() }
        varField.addActionListener { addVariable() }
    }

    private fun addVariable() {
        val name = varField.text.trim()
        if (name.isEmpty()) return
        if (channelCheckboxes.size >= DataBuffer.MAX_CHANNELS && name !in channelCheckboxes) {
            liveStatusLabel.text = msg("scope.limit", DataBuffer.MAX_CHANNELS)
            return
        }
        if (channelCheckboxes.containsKey(name)) {
            varField.selectAll()
            return
        }

        addChannelCheckbox(name, checked = true)
        varField.text = ""
        saveConfig()
    }

    /** 外部调用：添加变量到绘图器（从右键菜单等） */
    fun addVariableByName(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || channelCheckboxes.containsKey(trimmed)) return
        addChannelCheckbox(trimmed, checked = true)
        saveConfig()
    }

    private fun addChannelCheckbox(name: String, checked: Boolean) {
        if (channelCheckboxes.containsKey(name)) return

        // 确保通道存在于 DataBuffer，颜色由 DataBuffer 统一分配
        if (dataBuffer.getChannels().none { it.name == name }) {
            dataBuffer.addChannel(name)
        }
        val channel = dataBuffer.getChannels().find { it.name == name } ?: return
        val color = channel.color

        val cb = JCheckBox(name).apply {
            isSelected = checked
            foreground = color
            font = Font("Monospaced", Font.BOLD, 12)
        }

        // 实时数值标签
        val valueLabel = JLabel("\u2014").apply {
            foreground = color
            font = Font("Monospaced", Font.PLAIN, 11)
        }

        cb.addActionListener {
            if (cb.isSelected) {
                collector.trackedVariables.add(name)
            } else {
                collector.trackedVariables.remove(name)
            }
            saveConfig()
        }
        // 右键删除
        val rightClickListener = object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                if (e.button == java.awt.event.MouseEvent.BUTTON3) {
                    removeVariable(name)
                }
            }
        }
        cb.addMouseListener(rightClickListener)
        valueLabel.addMouseListener(rightClickListener)

        if (checked) {
            collector.trackedVariables.add(name)
        }

        channelCheckboxes[name] = cb
        channelValueLabels[name] = valueLabel

        addChannelRow(cb, valueLabel, color) { removeVariable(name) }
    }

    private fun removeVariable(name: String) {
        collector.trackedVariables.remove(name)
        dataBuffer.removeChannel(name)
        channelCheckboxes.remove(name)
        channelValueLabels.remove(name)
        channelCheckPanel.components.firstOrNull { it.name == name }?.let { channelCheckPanel.remove(it) }
        refreshChannels()
        saveConfig()
    }

    private fun isRttMode() = dataSourceCombo.selectedItem == "RTT"

    private fun onDataSourceChanged() {
        // RTT 模式下隐藏频率控件（速率由固件决定）
        val isRtt = isRttMode()
        freqSpinner.isVisible = !isRtt
        freqLabel.isVisible = !isRtt
        updateButtonStates()
        saveConfig()  // 持久化 dataSource 选择
    }

    private fun toggleLiveWatch() {
        if (isRttMode()) {
            if (rttService.isRunning.get()) stopRtt() else startRtt()
        } else {
            if (liveWatchService.isRunning.get()) stopLiveWatch() else startLiveWatch()
        }
    }

    // ── Telnet 模式 ──

    private fun startLiveWatch() {
        val session = sessionListener.getCurrentSession()
        if (session == null) {
            liveWatchBtn.foreground = colorError
            liveStatusLabel.text = msg("scope.session.off")
            liveStatusLabel.foreground = colorError
            return
        }

        val trackedVars = collector.trackedVariables.toList()
        if (trackedVars.isEmpty()) {
            liveStatusLabel.text = msg("scope.none")
            liveStatusLabel.foreground = colorError
            return
        }

        val freq = freqSpinner.value as Int
        val config = WaveformConfigService.getInstance(project)
        val port = config.state.telnetPort

        liveWatchBtn.text = msg("scope.resolving")
        liveWatchBtn.isEnabled = false
        liveStatusLabel.text = msg("scope.addresses")
        liveStatusLabel.foreground = colorIdle

        // 1. 先尝试 ELF 符号表解析（无需暂停 MCU）
        val elfResolved = if (liveWatchService.elfResolver.isLoaded()) {
            val elfPath = liveWatchService.elfResolver.lastElfPath ?: ""
            liveWatchService.resolveFromElf(elfPath, trackedVars)
        } else 0

        val unresolvedVars = trackedVars.filter { name ->
            liveWatchService.getResolvedEntries()[name] == null
        }

        if (unresolvedVars.isEmpty()) {
            log.info("All ${trackedVars.size} variables resolved via ELF (no pause needed)")
            launchLiveWatch(port, freq)
        } else {
            log.info("$elfResolved resolved via ELF, ${unresolvedVars.size} need GDB fallback")
            liveWatchService.resolveVariables(session, unresolvedVars) { gdbResolved ->
                SwingUtilities.invokeLater {
                    val total = elfResolved + gdbResolved
                    if (total == 0) {
                        liveWatchBtn.text = msg("scope.live")
                        liveWatchBtn.isEnabled = true
                        liveWatchBtn.foreground = colorError
                        liveStatusLabel.text = msg("scope.no.address")
                        liveStatusLabel.foreground = colorError
                        return@invokeLater
                    }
                    launchLiveWatch(port, freq)
                }
            }
        }
    }

    private fun launchLiveWatch(port: Int, freq: Int) {
        liveWatchService.startLiveWatch(port, freq)

        if (liveWatchService.lastError != null) {
            liveWatchBtn.text = msg("scope.live")
            liveWatchBtn.isEnabled = true
            liveWatchBtn.foreground = colorError
            liveStatusLabel.text = liveWatchService.lastError + "  "
            liveStatusLabel.foreground = colorError
            return
        }

        liveWatchBtn.text = msg("scope.running")
        liveWatchBtn.isEnabled = true
        liveWatchBtn.foreground = colorRunning
        freqSpinner.isEnabled = false
        dataSourceCombo.isEnabled = false
        updateLiveStatus()
        tourActionCompleted("live")
    }

    private fun stopLiveWatch() {
        liveWatchService.stopLiveWatch()
        liveWatchBtn.text = msg("scope.live")
        liveWatchBtn.foreground = colorIdle
        freqSpinner.isEnabled = true
        dataSourceCombo.isEnabled = true
        liveStatusLabel.text = ""
    }

    // ── RTT 模式 ──

    private fun startRtt() {
        val trackedVars = collector.trackedVariables.toList()
        if (trackedVars.isEmpty()) {
            liveStatusLabel.text = msg("scope.none")
            liveStatusLabel.foreground = colorError
            return
        }

        val config = WaveformConfigService.getInstance(project)
        val telnetPort = config.state.telnetPort
        val rttPort = config.state.rttPort
        val ramStart = config.state.rttRamStart
        val ramSize = config.state.rttRamSize
        val autoInit = config.state.rttAutoInit

        // UI 进入 initializing 状态
        liveStatusLabel.text = if (autoInit) msg("rtt.init") else msg("rtt.connect")
        liveStatusLabel.foreground = colorRunning
        liveWatchBtn.isEnabled = false
        dataSourceCombo.isEnabled = false

        // 后台线程执行初始化 + 连接（避免阻塞 EDT）
        Thread({
            if (autoInit) {
                val initOk = rttService.initOpenOcdRtt(telnetPort, rttPort, ramStart, ramSize)
                if (!initOk) {
                    SwingUtilities.invokeLater {
                        liveWatchBtn.isEnabled = true
                        liveWatchBtn.foreground = colorError
                        dataSourceCombo.isEnabled = true
                        liveStatusLabel.text = (rttService.lastError ?: msg("rtt.init.fail")) + "  "
                        liveStatusLabel.foreground = colorError
                    }
                    return@Thread
                }
                // 等待 OpenOCD RTT Server 就绪
                Thread.sleep(100)
            }

            rttService.startRtt("localhost", rttPort, trackedVars)

            SwingUtilities.invokeLater {
                if (rttService.lastError != null) {
                    liveWatchBtn.isEnabled = true
                    liveWatchBtn.foreground = colorError
                    dataSourceCombo.isEnabled = true
                    liveStatusLabel.text = rttService.lastError + "  "
                    liveStatusLabel.foreground = colorError
                } else {
                    liveWatchBtn.isEnabled = true
                    liveWatchBtn.text = "\u25A0 RTT"
                    liveWatchBtn.foreground = colorRunning
                    updateLiveStatus()
                    tourActionCompleted("live")
                }
            }
        }, "RTT-Init").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopRtt() {
        rttService.stopRtt()
        val config = WaveformConfigService.getInstance(project)
        if (config.state.rttAutoInit) {
            rttService.stopOpenOcdRtt(config.state.telnetPort)
        }
        liveWatchBtn.text = msg("scope.live")
        liveWatchBtn.foreground = colorIdle
        dataSourceCombo.isEnabled = true
        liveStatusLabel.text = ""
    }

    private fun updateLiveStatus() {
        if (isRttMode()) {
            if (!rttService.isRunning.get()) return
            val error = rttService.lastError
            if (error != null) {
                liveStatusLabel.text = msg("rtt.error")
                liveStatusLabel.foreground = colorError
                liveStatusLabel.toolTipText = error
            } else {
                val config = WaveformConfigService.getInstance(project)
                liveStatusLabel.text = msg("rtt.active", config.state.rttPort.toString(), rttService.sampleCount.toString())
                liveStatusLabel.foreground = colorRunning
                liveStatusLabel.toolTipText = null
            }
        } else {
            if (!liveWatchService.isRunning.get()) return
            val error = liveWatchService.lastError
            if (error != null) {
                liveStatusLabel.text = msg("live.error")
                liveStatusLabel.foreground = colorError
                liveStatusLabel.toolTipText = error
            } else {
                val freq = freqSpinner.value
                val config = WaveformConfigService.getInstance(project)
                liveStatusLabel.text = msg("live.active", config.state.telnetPort.toString(), freq.toString(), liveWatchService.sampleCount.toString())
                liveStatusLabel.foreground = colorRunning
                liveStatusLabel.toolTipText = null
            }
        }
    }

    private fun startRecording() {
        collector.recording = true
        updateButtonStates()
        tourActionCompleted("record")
    }

    private fun stopRecording() {
        collector.recording = false
        updateButtonStates()
    }

    private fun clearAll() {
        dataBuffer.clearAll()
        channelValueLabels.values.forEach { it.text = "\u2014" }
        collector.resetSampleCount()
        plotCanvas.resetView()
        plotCanvas.repaint()
    }

    private fun exportCsv() {
        val channels = dataBuffer.getChannels()
        if (channels.isEmpty()) return

        val descriptor = FileSaverDescriptor(msg("export.title"), msg("export.desc"), "csv")
        val dialog = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
        val wrapper = dialog.save("waveform_data.csv") ?: return
        val file = wrapper.file

        try {
            file.bufferedWriter().use { writer ->
                // 表头（含逗号的名称加双引号）
                writer.write("index")
                for (ch in channels) {
                    writer.write(",")
                    writer.write(csvField(ch.name))
                }
                writer.newLine()

                // 数据行
                val maxSize = channels.maxOf { it.size }
                for (i in 0 until maxSize) {
                    writer.write("$i")
                    for (ch in channels) {
                        writer.write(",")
                        if (i < ch.size) {
                            val v = ch.get(i)
                            if (!v.isNaN()) writer.write("$v")
                        }
                    }
                    writer.newLine()
                }
            }
        } catch (e: Exception) {
            JOptionPane.showMessageDialog(this, msg("export.fail", e.localizedMessage), msg("error.title"), JOptionPane.ERROR_MESSAGE)
        }
    }

    private fun updateButtonStates() {
        recordBtn.isEnabled = !collector.recording
        stopBtn.isEnabled = collector.recording
        // RTT 模式不需要 debug session
        liveWatchBtn.isEnabled = isRttMode() || hasActiveSession || liveWatchService.isRunning.get() || rttService.isRunning.get()
    }

    private fun updateSessionState(active: Boolean) {
        hasActiveSession = active
        sessionStatusLabel.text = if (active) msg("scope.session.on") else msg("scope.session.off")
        sessionStatusLabel.foreground = if (active)
            JBColor(Color(0x2E7D32), Color(0x81C784))
        else
            JBColor(Color(0xB71C1C), Color(0xEF9A9A))

        if (!active && liveWatchService.isRunning.get()) {
            stopLiveWatch()
        }
        // RTT 不依赖 debug session，不停止
        updateButtonStates()
    }

    /**
     * 更新变量值标签 — 显示数据类型和最新数值
     */
    private fun updateChannelValues() {
        val entries = liveWatchService.getResolvedEntries()
        for ((name, label) in channelValueLabels) {
            val ch = dataBuffer.getChannels().find { it.name == name }
            if (ch != null && ch.size > 0) {
                val lastValue = ch.get(ch.size - 1)
                val typeStr = entries[name]?.dataType?.name?.lowercase() ?: "?"
                label.text = " ($typeStr) ${formatCompactValue(lastValue)}"
            }
        }
    }

    private fun formatCompactValue(v: Double): String {
        if (v.isNaN()) return "NaN"
        return when {
            v == 0.0 -> "0"
            Math.abs(v) >= 10000 -> String.format("%.0f", v)
            Math.abs(v) >= 1 -> String.format("%.3f", v)
            Math.abs(v) >= 0.001 -> String.format("%.5f", v)
            else -> String.format("%.2e", v)
        }
    }

    private fun saveConfig() {
        val config = WaveformConfigService.getInstance(project)
        val s = config.state
        s.variableNames = channelCheckboxes.keys.toMutableList()
        s.trackedVariables = collector.trackedVariables.toMutableList()
        s.liveWatchFrequency = freqSpinner.value as Int
        s.dataSource = dataSourceCombo.selectedItem as String
        s.fontSize = plotCanvas.fontSize
        s.lineWidth = plotCanvas.lineWidth
        s.refreshFps = if (plotCanvas.refreshIntervalMs <= 17) 60 else 30
    }

    private fun restoreConfig() {
        val config = WaveformConfigService.getInstance(project)
        val s = config.state
        val tracked = s.trackedVariables.toSet()
        for (name in s.variableNames) {
            addChannelCheckbox(name, checked = tracked.contains(name))
        }
        freqSpinner.value = s.liveWatchFrequency.coerceIn(1, 2000)
        // 恢复 UI 设置
        plotCanvas.fontSize = s.fontSize.coerceIn(8, 20)
        plotCanvas.lineWidth = s.lineWidth.coerceIn(0.5f, 5.0f)
        plotCanvas.refreshIntervalMs = if (s.refreshFps >= 60) 16 else 33
        updateDataFonts()
        plotCanvas.updateRefreshRate()
        dataSourceCombo.selectedItem = s.dataSource
        onDataSourceChanged()
    }

    private fun csvField(s: String): String {
        return if (s.contains(',') || s.contains('"')) "\"${s.replace("\"", "\"\"")}\"" else s
    }

    /**
     * 静默获取 ELF 路径并加载符号表（用户不可见）
     * 通过 GDB `info files` 命令获取当前加载的可执行文件路径
     */
    private fun autoLoadElfSymbols(session: com.intellij.xdebugger.XDebugSession) {
        val cidrProcess = session.debugProcess as? com.jetbrains.cidr.execution.debugger.CidrDebugProcess ?: return
        cidrProcess.postCommand(object : com.jetbrains.cidr.execution.debugger.CidrDebugProcess.VoidDebuggerCommand {
            override fun run(driver: com.jetbrains.cidr.execution.debugger.backend.DebuggerDriver) {
                try {
                    val result = driver.executeInterpreterCommand("info files").trim()
                    // 解析 "Symbols from ..." 或 "Local exec file:" 行
                    val elfPath = parseElfPathFromInfoFiles(result)
                    if (elfPath != null) {
                        val count = liveWatchService.elfResolver.loadSymbols(elfPath)
                        if (count) {
                            log.info("Auto-loaded ${liveWatchService.elfResolver.getSymbolCount()} ELF symbols from $elfPath")
                        }
                    }
                } catch (e: Exception) {
                    log.debug("Auto ELF load failed: ${e.message}")
                }
            }
        })
    }

    private fun parseElfPathFromInfoFiles(output: String): String? {
        // 格式: 'Symbols from "/path/to/firmware.elf".'
        val symbolsMatch = Regex("""Symbols from "(.+?)\"""").find(output)
        if (symbolsMatch != null) return symbolsMatch.groupValues[1]

        // 格式: 'Local exec file:\n    `/path/to/firmware.elf\''
        val localMatch = Regex("""`(.+?\.elf)'""").find(output)
        if (localMatch != null) return localMatch.groupValues[1]

        return null
    }

    private fun showSettingsDialog() {
        val settings = WaveformConfigService.getInstance(project).state
        val dialog = WaveformSettingsDialog(project, settings)
        if (!dialog.showAndGet()) return
        dialog.form.applyTo(settings)
        plotCanvas.fontSize = settings.fontSize
        plotCanvas.lineWidth = settings.lineWidth
        plotCanvas.refreshIntervalMs = if (settings.refreshFps == 60) 16 else 33
        updateDataFonts()
        plotCanvas.updateRefreshRate()
        plotCanvas.repaint()
    }

    override fun dispose() {
        releaseDemo()
        liveWatchService.stopLiveWatch()
        rttService.stopRtt()
        saveConfig()
        plotCanvas.dispose()
        sessionListener.dispose()
    }
}
