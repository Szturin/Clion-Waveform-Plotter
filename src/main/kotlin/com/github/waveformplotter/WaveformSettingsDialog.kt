package com.github.waveformplotter

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import javax.swing.JComponent

internal class WaveformSettingsDialog(project: Project?, state: WaveformConfigService.State) : DialogWrapper(project) {
    val form = WaveformSettingsForm(state)

    init {
        title = msg("settings.title")
        setOKButtonText(msg("settings.apply"))
        init()
    }

    override fun createCenterPanel(): JComponent = form
    override fun doValidate(): ValidationInfo? {
        val issue = form.checkInputs() ?: return null
        form.tabs.selectedIndex = issue.tab
        return ValidationInfo(issue.message, issue.field)
    }
}
