package dev.guardian.ide.ui

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

class GuardianToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = GuardianPanel(project)
        val content = ContentFactory.getInstance().createContent(panel, "", false)
        toolWindow.contentManager.addContent(content)
    }
}

/** Lets actions reach the live panel for the given project. */
@Service(Service.Level.PROJECT)
class GuardianPanelHolder {
    var panel: GuardianPanel? = null

    companion object {
        fun getInstance(project: Project): GuardianPanelHolder = project.service()
    }
}
