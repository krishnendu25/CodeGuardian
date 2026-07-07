package dev.guardian.ide.settings

import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/**
 * UI at Settings ▸ Tools ▸ Code Guardian. Lets the client edit their own rules.
 *
 * @author Krishnendu Manna
 */
class GuardianConfigurable : Configurable {

    private val modelField = JBTextField()
    
    private val rulesArea = JBTextArea(10, 60)
    private val prRulesArea = JBTextArea(10, 60)
    private val ktlintRulesArea = JBTextArea(10, 60)
    private val detektRulesArea = JBTextArea(10, 60)
    private val lintRulesArea = JBTextArea(10, 60)

    private var root: JPanel? = null

    override fun getDisplayName(): String = "Code Guardian"

    override fun createComponent(): JComponent {
        val tabs = JBTabbedPane()
        
        tabs.addTab("General Rules", createRulePanel("Core Review Rules:", rulesArea, "rules.txt", RulesState.DEFAULT_CORE_RULES))
        tabs.addTab("PR Review", createRulePanel("Custom Rules for PR Review:", prRulesArea, "pr-rules.txt", RulesState.DEFAULT_PR_RULES))
        tabs.addTab("Ktlint", createRulePanel("Ktlint Configuration (.editorconfig):", ktlintRulesArea, ".editorconfig", RulesState.DEFAULT_KTLINT_RULES))
        tabs.addTab("Detekt", createRulePanel("Detekt YAML (detekt.yml):", detektRulesArea, "detekt.yml", RulesState.DEFAULT_DETEKT_RULES))
        tabs.addTab("Android Lint", createRulePanel("Lint XML (lint.xml):", lintRulesArea, "lint.xml", RulesState.DEFAULT_LINT_RULES))

        val panel = FormBuilder.createFormBuilder()
            .addLabeledComponent("Model (NVIDIA):", modelField)
            .addComponent(tabs)
            .addComponentFillVertically(JPanel(), 0)
            .panel
            
        panel.border = JBUI.Borders.empty(10)
        root = panel
        reset()
        return panel
    }

    private fun createRulePanel(label: String, textArea: JBTextArea, fileHint: String, defaultContent: String): JPanel {
        textArea.lineWrap = true
        textArea.wrapStyleWord = true
        
        val top = JPanel(BorderLayout())
        top.add(JLabel(label), BorderLayout.WEST)
        
        val loadBtn = JButton("Load from $fileHint").apply {
            addActionListener {
                val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
                    .withTitle("Select $fileHint")
                val file: VirtualFile? = FileChooser.chooseFile(descriptor, null, null)
                file?.let {
                    val content = String(it.contentsToByteArray())
                    textArea.text = content
                }
            }
        }
        
        val resetBtn = JButton("Reset to Standard").apply {
            addActionListener {
                textArea.text = defaultContent
            }
        }
        
        val buttonPanel = JPanel(FlowLayout(FlowLayout.RIGHT))
        buttonPanel.add(resetBtn)
        buttonPanel.add(loadBtn)
        top.add(buttonPanel, BorderLayout.EAST)

        val panel = JPanel(BorderLayout())
        panel.add(top, BorderLayout.NORTH)
        panel.add(JBScrollPane(textArea), BorderLayout.CENTER)
        
        return panel.apply { border = JBUI.Borders.empty(5) }
    }

    private fun s() = RulesState.getInstance()

    override fun isModified(): Boolean {
        val st = s()
        return modelField.text != st.model ||
            rulesArea.text != st.customRules ||
            prRulesArea.text != st.prReviewRules ||
            ktlintRulesArea.text != st.ktlintRules ||
            detektRulesArea.text != st.detektRules ||
            lintRulesArea.text != st.lintRules
    }

    override fun apply() {
        val st = s()
        st.model = modelField.text.trim().ifEmpty { "z-ai/glm-5.2" }
        st.customRules = rulesArea.text
        st.prReviewRules = prRulesArea.text
        st.ktlintRules = ktlintRulesArea.text
        st.detektRules = detektRulesArea.text
        st.lintRules = lintRulesArea.text
    }

    override fun reset() {
        val st = s()
        modelField.text = st.model
        rulesArea.text = st.customRules
        prRulesArea.text = st.prReviewRules
        ktlintRulesArea.text = st.ktlintRules
        detektRulesArea.text = st.detektRules
        lintRulesArea.text = st.lintRules
    }

    override fun disposeUIResources() {
        root = null
    }
}
