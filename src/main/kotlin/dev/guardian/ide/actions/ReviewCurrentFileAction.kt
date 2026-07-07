package dev.guardian.ide.actions

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.wm.ToolWindowManager
import dev.guardian.ide.ui.GuardianPanelHolder

/**
 * Right-click ▸ "Code Guardian: Review This File". Opens the tool window and reviews.
 *
 * @author Krishnendu Manna
 */
class ReviewCurrentFileAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow("Code Guardian")
        if (toolWindow == null) {
            GuardianPanelHolder.getInstance(project).panel?.runSmartReview(false)
            return
        }
        toolWindow.activate {
            GuardianPanelHolder.getInstance(project).panel?.runSmartReview(false)
        }
    }
}
