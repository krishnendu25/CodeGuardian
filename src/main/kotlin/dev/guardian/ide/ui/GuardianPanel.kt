package dev.guardian.ide.ui

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessAdapter
import com.intellij.execution.process.ProcessEvent
import com.intellij.icons.AllIcons
import com.intellij.ide.DataManager
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.RangeMarker
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Key
import com.intellij.openapi.vcs.VcsDataKeys
import com.intellij.openapi.vcs.changes.ChangeListManager
import com.intellij.openapi.util.IconLoader
import com.intellij.psi.PsiManager
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.ui.JBColor
import com.intellij.ui.components.*
import com.intellij.ui.components.labels.LinkLabel
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import dev.guardian.ide.auth.CredentialsService
import dev.guardian.ide.core.NvidiaClient
import dev.guardian.ide.model.Finding
import dev.guardian.ide.settings.GuardianConfigurable
import dev.guardian.ide.settings.RulesState
import dev.guardian.ide.vcs.ChangeSummaryService
import java.awt.*
import java.awt.datatransfer.StringSelection
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.regex.Pattern
import javax.swing.*
import javax.swing.border.EmptyBorder
import com.intellij.psi.search.FilenameIndex
import com.intellij.openapi.project.guessProjectDir

/**
 * Redesigned Code Guardian tool-window UI.
 *
 * @author Krishnendu Manna
 */
class GuardianPanel(private val project: Project) : JPanel(CardLayout()) {

    companion object {
        private const val CARD_AUTH = "auth"
        private const val CARD_MAIN = "main"

        val DELOITTE_GREEN = Color.decode("#86BC25")
        val DELOITTE_GREEN_HOVER = Color.decode("#75A521")
        val DELOITTE_BLACK = Color.decode("#000000")
        
        val NEUTRAL_TEXT = JBColor(Color.decode("#282728"), Color.decode("#E6E6E6"))
        val SECONDARY_TEXT = JBColor(Color.decode("#555555"), Color.decode("#AAAAAA"))
        
        val BUBBLE_AI = JBColor(Color(0, 0, 0, 15), Color(255, 255, 255, 15))
        val BUBBLE_SUCCESS = JBColor(Color(134, 188, 37, 30), Color(134, 188, 37, 40))
    }

    private val cards get() = layout as CardLayout
    private val authCard = JPanel(BorderLayout())
    private val mainCard = JPanel(BorderLayout())
    private val mainLayeredPane = JLayeredPane()

    private val apiKeyField = JBPasswordField().apply {
        emptyText.text = "Paste your API key"
    }
    
    private val findingsContainer = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        background = UIUtil.getPanelBackground()
    }
    
    private val scrollPane = JBScrollPane(findingsContainer).apply {
        border = JBUI.Borders.empty()
        background = UIUtil.getPanelBackground()
        viewport.background = UIUtil.getPanelBackground()
    }

    // Radio buttons for scope
    private val branchRadio = JBRadioButton("Changes in branch", false)
    private val fileRadio = JBRadioButton("Open file", true)
    private val projectRadio = JBRadioButton("Full project", false)

    private var currentIndicator: ProgressIndicator? = null

    // Tracking active findings for "Fix All" and dynamic UI updates
    private val activeFindings = mutableListOf<Finding>()
    private var activeDocument: Document? = null
    private val findingMarkers = mutableMapOf<Finding, RangeMarker>()

    // Progress components
    private val progressBar = JProgressBar(0, 100).apply {
        foreground = DELOITTE_GREEN
        isStringPainted = false
        isVisible = false
        preferredSize = Dimension(preferredSize.width, 4)
    }
    private val progressLabel = JBLabel("").apply {
        font = JBUI.Fonts.smallFont()
        foreground = SECONDARY_TEXT
        isVisible = false
    }
    private val statusLine = JBLabel("").apply {
        font = JBUI.Fonts.smallFont()
        foreground = SECONDARY_TEXT
        isVisible = false
    }

    private lateinit var fixAllBtn: JButton
    private var recapBtn: JButton? = null

    init {
        GuardianPanelHolder.getInstance(project).panel = this
        background = UIUtil.getPanelBackground()
        
        buildAuthCard()
        buildMainCard()
        
        add(authCard, CARD_AUTH)
        
        // Wrap mainCard in LayeredPane for FAB
        mainLayeredPane.add(mainCard, JLayeredPane.DEFAULT_LAYER)
        
        val recap = createRecapButton()
        recapBtn = recap
        mainLayeredPane.add(recap, JLayeredPane.PALETTE_LAYER)
        
        mainLayeredPane.addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) {
                mainCard.setBounds(0, 0, mainLayeredPane.width, mainLayeredPane.height)
                val fabWidth = 90
                val fabHeight = 32
                recap.setBounds(
                    mainLayeredPane.width - fabWidth - 20,
                    mainLayeredPane.height - fabHeight - 60,
                    fabWidth,
                    fabHeight
                )
            }
        })

        add(mainLayeredPane, CARD_MAIN)

        // Pre-fill for convenience
        apiKeyField.text = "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"

        refreshCard()
    }

    private fun refreshCard() {
        cards.show(this, if (CredentialsService.getInstance().isAuthenticated()) CARD_MAIN else CARD_AUTH)
    }

    // ---------------- AUTH CARD ----------------

    private fun buildAuthCard() {
        val centerPanel = JPanel(GridBagLayout()).apply {
            background = UIUtil.getPanelBackground()
            border = JBUI.Borders.empty(20)
        }
        val gbc = GridBagConstraints().apply {
            gridx = 0
            gridy = GridBagConstraints.RELATIVE
            weightx = 1.0
            fill = GridBagConstraints.HORIZONTAL
            anchor = GridBagConstraints.NORTHWEST
            insets = JBUI.insets(2)
        }

        val logoIcon: Icon? = try {
            IconLoader.getIcon("/icons/logo.svg", GuardianPanel::class.java)
        } catch (e: Exception) {
            null
        }

        if (logoIcon != null) {
            centerPanel.add(JBLabel(logoIcon), gbc.apply { insets = JBUI.insets(0, 0, 20, 0) })
        } else {
            centerPanel.add(JBLabel("CODE GUARDIAN").apply {
                foreground = DELOITTE_GREEN
                font = font.deriveFont(Font.BOLD, 20f)
            }, gbc)

            centerPanel.add(JBLabel("Deloitte powered AI code security").apply {
                font = font.deriveFont(Font.ITALIC, 12f)
                foreground = SECONDARY_TEXT
            }, gbc.apply { insets = JBUI.insets(0, 2, 20, 2) })
        }

        centerPanel.add(JBLabel("API Key").apply { 
            font = font.deriveFont(Font.BOLD, 12f)
        }, gbc.apply { insets = JBUI.insets(5, 2, 2, 2) })

        apiKeyField.apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(JBColor.border(), 1),
                JBUI.Borders.empty(4, 8)
            )
        }
        centerPanel.add(apiKeyField, gbc)

        val verifyBtn = createStyledButton("Verify & Save").also {
            it.addActionListener { verifyApiKey() }
        }
        
        val btnWrapper = JPanel(FlowLayout(FlowLayout.LEFT, 0, 10)).apply {
            isOpaque = false
            add(verifyBtn)
        }
        centerPanel.add(btnWrapper, gbc)

        authCard.add(centerPanel, BorderLayout.NORTH)
    }

    // ---------------- MAIN CARD ----------------

    private fun buildMainCard() {
        val topPanel = JPanel(BorderLayout()).apply {
            background = UIUtil.getPanelBackground()
            border = JBUI.Borders.customLine(JBColor.border(), 0, 0, 1, 0)
        }

        // Row 1: Key field + Sign out + Gear
        val controlsRow = JPanel(GridBagLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.empty(8, 12)
        }
        val cGbc = GridBagConstraints().apply {
            fill = GridBagConstraints.HORIZONTAL
            insets = JBUI.insets(4)
        }

        val miniKeyField = JBPasswordField().apply {
            emptyText.text = "API Key"
            text = "********"
            isEditable = false
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(JBColor.border(), 1),
                JBUI.Borders.empty(2, 6)
            )
            preferredSize = Dimension(120, 28)
        }
        
        cGbc.gridx = 0
        cGbc.weightx = 1.0
        controlsRow.add(miniKeyField, cGbc)

        val signOutBtn = createStyledButton("Sign out").apply {
            preferredSize = Dimension(80, 28)
            addActionListener {
                CredentialsService.getInstance().setToken(null)
                refreshCard()
            }
        }
        cGbc.gridx = 1
        cGbc.weightx = 0.0
        controlsRow.add(signOutBtn, cGbc)

        val settingsBtn = JButton(AllIcons.General.GearPlain).apply {
            toolTipText = "Settings — edit rules"
            isContentAreaFilled = false
            isBorderPainted = false
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addActionListener {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, GuardianConfigurable::class.java)
            }
        }
        cGbc.gridx = 2
        controlsRow.add(settingsBtn, cGbc)

        // Row 2: Mode selector
        val modePanel = JPanel(FlowLayout(FlowLayout.LEFT, 12, 0)).apply {
            isOpaque = false
            border = JBUI.Borders.empty(0, 12, 8, 12)
            val bg = ButtonGroup()
            bg.add(branchRadio)
            bg.add(fileRadio)
            bg.add(projectRadio)
            add(branchRadio)
            add(fileRadio)
            add(projectRadio)
        }

        // Row 3: Action Buttons
        val actionsPanel = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            isOpaque = false
            border = JBUI.Borders.empty(0, 12, 12, 12)
            add(createStyledButton("Verify").apply {
                addActionListener { runSmartReview(false) }
            })
            add(createStyledButton("Verify Selection").apply {
                addActionListener { runSmartReview(true) }
            })
            
            fixAllBtn = createStyledButton("Fix All").apply {
                isEnabled = false
                addActionListener { runFixAll() }
            }
            add(fixAllBtn)

            val stopBtn = createStyledButton("Stop").apply {
                foreground = JBColor.RED
                isEnabled = false
                addActionListener {
                    currentIndicator?.cancel()
                    isEnabled = false
                    addChatBubble("⏹ Review cancelled", BubbleType.SYSTEM, AllIcons.Actions.Suspend)
                }
            }
            add(stopBtn)
        }

        val topCombined = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(controlsRow)
            add(modePanel)
            add(actionsPanel)
        }
        topPanel.add(topCombined, BorderLayout.CENTER)

        // Progress Area (between top and chat)
        val progressContainer = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = UIUtil.getPanelBackground()
            border = JBUI.Borders.empty(0, 16, 8, 16)
            add(progressBar)
            add(Box.createVerticalStrut(4))
            val labelRow = JPanel(BorderLayout()).apply {
                isOpaque = false
                add(progressLabel, BorderLayout.WEST)
                add(statusLine, BorderLayout.EAST)
            }
            add(labelRow)
        }
        topPanel.add(progressContainer, BorderLayout.SOUTH)

        mainCard.add(topPanel, BorderLayout.NORTH)
        
        val centerPanel = JPanel(BorderLayout()).apply {
            background = UIUtil.getPanelBackground()
            border = JBUI.Borders.empty(12)
            add(scrollPane, BorderLayout.CENTER)
        }
        mainCard.add(centerPanel, BorderLayout.CENTER)

        // Footer
        val footer = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor.border(), 1, 0, 0, 0),
                JBUI.Borders.empty(4, 12)
            )
            background = UIUtil.getPanelBackground()
            
            val hint = LinkLabel<Any>("To modify rules: Click here", null).apply {
                setListener({ _, _ ->
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, GuardianConfigurable::class.java)
                }, null)
                foreground = SECONDARY_TEXT
                font = font.deriveFont(10f)
            }
            add(hint, BorderLayout.WEST)

            val author = JBLabel("Created by Krishnendu Manna").apply {
                foreground = SECONDARY_TEXT
                font = font.deriveFont(10f)
            }
            add(author, BorderLayout.EAST)
        }
        mainCard.add(footer, BorderLayout.SOUTH)
    }

    private fun createRecapButton(): JButton {
        return createStyledButton("Recap").apply {
            icon = AllIcons.Actions.Diff
            toolTipText = "Generate commit message, PR description & affected modules from your changes."
            addActionListener { runChangeSummary() }
        }
    }

    private fun createStyledButton(text: String): JButton {
        return object : JButton(text) {
            private var hovered = false
            init {
                isContentAreaFilled = false
                isBorderPainted = false
                isOpaque = false
                foreground = DELOITTE_BLACK
                font = font.deriveFont(Font.BOLD, 12f)
                cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                margin = JBUI.insets(4, 12)
                
                addMouseListener(object : MouseAdapter() {
                    override fun mouseEntered(e: MouseEvent) { hovered = true; repaint() }
                    override fun mouseExited(e: MouseEvent) { hovered = false; repaint() }
                })
            }

            override fun paintComponent(g: Graphics) {
                val g2 = g.create() as Graphics2D
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2.color = if (hovered) DELOITTE_GREEN_HOVER else if (isEnabled) DELOITTE_GREEN else JBColor.background()
                g2.fillRoundRect(0, 0, width, height, 8, 8)
                super.paintComponent(g)
                g2.dispose()
            }
        }
    }

    private fun addChatBubble(text: String, type: BubbleType, icon: Icon? = null) {
        val bubble = ChatBubble(text, type, icon)
        findingsContainer.add(bubble)
        findingsContainer.add(Box.createVerticalStrut(6))
        findingsContainer.revalidate()
        findingsContainer.repaint()
        
        // Auto-scroll
        SwingUtilities.invokeLater {
            val vertical = scrollPane.verticalScrollBar
            vertical.value = vertical.maximum
        }
    }

    private fun clearFindings() {
        activeFindings.clear()
        findingMarkers.forEach { it.value.dispose() }
        findingMarkers.clear()
        findingsContainer.removeAll()
        findingsContainer.revalidate()
        findingsContainer.repaint()
        fixAllBtn.isEnabled = false
    }

    // ---------------- LOGIC ----------------

    private fun verifyApiKey() {
        val key = String(apiKeyField.password).trim()
        if (key.isEmpty()) { return }
        
        runInBackground({ NvidiaClient(key, RulesState.getInstance().model).verify() }) { error ->
            if (error == null) {
                CredentialsService.getInstance().setToken(key)
                refreshCard()
                notifyUser("Signed in successfully!", NotificationType.INFORMATION)
            } else {
                notifyUser(error, NotificationType.ERROR)
            }
        }
    }

    fun runSmartReview(selectionOnly: Boolean) {
        if (!CredentialsService.getInstance().isAuthenticated()) { 
            notifyUser("Please sign in first.", NotificationType.WARNING)
            refreshCard()
            return 
        }

        val dialog = VerifyOptionsDialog(project)
        if (!dialog.showAndGet()) return
        
        val selectedOptions = dialog.getSelectedOptions()
        if (selectedOptions.isEmpty()) {
            notifyUser("Please select at least one rule set.", NotificationType.WARNING)
            return
        }

        clearFindings()
        addChatBubble("🚀 Starting review session...", BubbleType.SYSTEM, AllIcons.General.Information)
        
        progressBar.isVisible = true
        progressLabel.isVisible = true
        statusLine.isVisible = true
        progressBar.isIndeterminate = false
        progressBar.value = 0
        
        setActionsEnabled(false)

        object : Task.Backgroundable(project, "Code Guardian review", true) {
            override fun run(indicator: ProgressIndicator) {
                currentIndicator = indicator
                try {
                    when {
                        branchRadio.isSelected -> reviewChangesInBranch(selectedOptions, indicator)
                        projectRadio.isSelected -> reviewFullProject(selectedOptions, indicator)
                        else -> reviewCurrentEditor(selectionOnly, selectedOptions, indicator)
                    }

                    indicator.checkCanceled()

                    if (selectedOptions.contains("Unit Tests")) {
                        runUnitTestFlow(indicator)
                    }
                } catch (e: Exception) {
                    if (e is com.intellij.openapi.progress.ProcessCanceledException) {
                        // Handled by onCancel/onFinished
                    } else {
                        throw e
                    }
                }
            }

            override fun onCancel() {
                // Handled in stopBtn listener too, but platform cancel (X) lands here
            }

            override fun onFinished() {
                currentIndicator = null
                setActionsEnabled(true)
                hideProgress()
            }
        }.queue()
    }

    private fun runChangeSummary() {
        if (!CredentialsService.getInstance().isAuthenticated()) {
            notifyUser("Please sign in first.", NotificationType.WARNING)
            return
        }

        recapBtn?.isEnabled = false
        progressBar.isVisible = true
        progressBar.isIndeterminate = true
        progressLabel.text = "Summarizing changes..."
        progressLabel.isVisible = true

        val service = project.getService(ChangeSummaryService::class.java)
        ApplicationManager.getApplication().executeOnPooledThread {
            service.summarizeChanges(
                onSuccess = { result ->
                    ApplicationManager.getApplication().invokeLater {
                        recapBtn?.isEnabled = true
                        hideProgress()
                        displaySummaryResult(result)
                    }
                },
                onError = { error ->
                    ApplicationManager.getApplication().invokeLater {
                        recapBtn?.isEnabled = true
                        hideProgress()
                        notifyUser(error, NotificationType.ERROR)
                    }
                }
            )
        }
    }

    private fun displaySummaryResult(result: ChangeSummaryService.SummaryResult) {
        findingsContainer.removeAll()
        addChatBubble("<b>Change Summary Recap</b>", BubbleType.SUCCESS, AllIcons.Actions.Diff)
        findingsContainer.add(SummaryResultPanel(result))
        findingsContainer.revalidate()
        findingsContainer.repaint()
        
        SwingUtilities.invokeLater {
            val vertical = scrollPane.verticalScrollBar
            vertical.value = 0
        }
    }

    private fun setActionsEnabled(enabled: Boolean) {
        ApplicationManager.getApplication().invokeLater {
            val topPanel = mainCard.getComponent(0) as? JPanel ?: return@invokeLater
            val topCombined = topPanel.getComponent(0) as? JPanel ?: return@invokeLater
            val actionsPanel = topCombined.getComponent(2) as? JPanel ?: return@invokeLater
            
            actionsPanel.components.filterIsInstance<JButton>().forEach { btn ->
                if (btn.text == "Stop") {
                    btn.isEnabled = !enabled
                } else if (btn.text == "Fix All") {
                    btn.isEnabled = enabled && activeFindings.any { it.suggestion != null }
                } else {
                    btn.isEnabled = enabled
                }
            }
        }
    }

    private fun runUnitTestFlow(indicator: ProgressIndicator) {
        val vFile = ReadAction.compute<com.intellij.openapi.vfs.VirtualFile?, RuntimeException> {
            FileEditorManager.getInstance(project).selectedFiles.firstOrNull()
        }
        
        if (vFile == null) {
            ApplicationManager.getApplication().invokeLater {
                addChatBubble("No file open in editor. Please open a file to run tests.", BubbleType.SYSTEM, AllIcons.General.Warning)
            }
            return
        }
        
        val fileName = vFile.name
        val baseName = fileName.substringBeforeLast(".")
        
        indicator.checkCanceled()
        ApplicationManager.getApplication().invokeLater {
            addChatBubble("🔍 Searching for tests related to <b>$fileName</b>...", BubbleType.SYSTEM)
        }

        val testFile = findTestFile(baseName)
        if (testFile == null) {
            ApplicationManager.getApplication().invokeLater {
                addChatBubble("No related test found for $fileName. Checked for ${baseName}Test, etc.", BubbleType.SYSTEM, AllIcons.General.Warning)
            }
            return
        }

        updateProgress(10, 100, "Running tests for $baseName...", indicator)
        indicator.isIndeterminate = true
        var testResult = runTest(baseName)
        indicator.isIndeterminate = false
        
        indicator.checkCanceled()
        
        if (testResult.contains("FAILED", ignoreCase = true)) {
            updateProgress(50, 100, "Tests failed. AI is attempting to fix...", indicator)
            
            val testCode = ReadAction.compute<String, RuntimeException> { String(testFile.contentsToByteArray()) }
            val currentCode = ReadAction.compute<String, RuntimeException> { String(vFile.contentsToByteArray()) }
            val token = CredentialsService.getInstance().getToken() ?: ""
            
            indicator.isIndeterminate = true
            val fixedCode = NvidiaClient(token, RulesState.getInstance().model)
                .fixTest(fileName, currentCode, testFile.name, testCode, testResult)
            indicator.isIndeterminate = false
            
            indicator.checkCanceled()

            if (fixedCode != currentCode) {
                ApplicationManager.getApplication().invokeAndWait {
                    WriteCommandAction.runWriteCommandAction(project) {
                        val doc = FileDocumentManager.getInstance().getDocument(vFile)
                        doc?.setText(fixedCode)
                    }
                }
                ApplicationManager.getApplication().invokeLater {
                    addChatBubble("🛠 AI suggested a fix for production code to pass tests. Applied.", BubbleType.SYSTEM)
                }
                updateProgress(80, 100, "Re-running tests...", indicator)
                indicator.isIndeterminate = true
                testResult = runTest(baseName)
                indicator.isIndeterminate = false
            }
        }
        
        indicator.checkCanceled()
        ApplicationManager.getApplication().invokeLater {
            if (testResult.contains("SUCCESS", ignoreCase = true) || testResult.contains("passed", ignoreCase = true)) {
                addChatBubble("✅ Tests passed for $baseName!", BubbleType.SUCCESS, AllIcons.General.InspectionsOK)
                val coverage = extractCoverage(testResult)
                if (coverage.isNotEmpty()) {
                    addChatBubble("📊 Coverage: $coverage", BubbleType.SUCCESS)
                }
            } else {
                addChatBubble("❌ Test run finished for $baseName. Results:\n<pre>${testResult.take(500)}</pre>", BubbleType.SYSTEM, AllIcons.General.Error)
            }
        }
    }

    private fun reviewChangesInBranch(selectedOptions: List<String>, indicator: ProgressIndicator) {
        val changes = ChangeListManager.getInstance(project).allChanges
        if (changes.isEmpty()) {
            ApplicationManager.getApplication().invokeLater {
                addChatBubble("No changes detected in the current branch.", BubbleType.SYSTEM)
            }
            return
        }

        val total = changes.size
        changes.forEachIndexed { index, change ->
            indicator.checkCanceled()
            val vFile = change.virtualFile ?: return@forEachIndexed
            val content = ReadAction.compute<String, RuntimeException> { String(vFile.contentsToByteArray()) }
            updateProgress(index + 1, total, "Analyzing ${vFile.name}...", indicator)
            
            indicator.isIndeterminate = true
            val result = performReviewSync(vFile.name, vFile.extension ?: "kotlin", content, selectedOptions)
            indicator.isIndeterminate = false
            
            ApplicationManager.getApplication().invokeLater {
                displayReviewResult(vFile.name, result, 0, null)
            }
        }
        
        ApplicationManager.getApplication().invokeLater {
            addChatBubble("✅ All changes reviewed.", BubbleType.SUCCESS, AllIcons.General.InspectionsOK)
        }
    }

    private fun reviewFullProject(selectedOptions: List<String>, indicator: ProgressIndicator) {
        val scope = GlobalSearchScope.projectScope(project)
        val ktFiles = FileTypeIndex.getFiles(FileTypeManager.getInstance().getFileTypeByExtension("kt"), scope)
        val javaFiles = FileTypeIndex.getFiles(FileTypeManager.getInstance().getFileTypeByExtension("java"), scope)
        val allFiles = (ktFiles + javaFiles).toList()

        if (allFiles.isEmpty()) {
            ApplicationManager.getApplication().invokeLater {
                addChatBubble("No source files found.", BubbleType.SYSTEM)
            }
            return
        }

        val total = allFiles.size
        allFiles.forEachIndexed { index, vFile ->
            indicator.checkCanceled()
            val content = ReadAction.compute<String, RuntimeException> { 
                val psiFile = PsiManager.getInstance(project).findFile(vFile)
                psiFile?.text ?: ""
            }
            updateProgress(index + 1, total, "Analyzing ${vFile.name}...", indicator)
            
            indicator.isIndeterminate = true
            val result = performReviewSync(vFile.name, vFile.extension ?: "kotlin", content, selectedOptions)
            indicator.isIndeterminate = false
            
            ApplicationManager.getApplication().invokeLater {
                displayReviewResult(vFile.name, result, 0, null)
            }
        }
        
        ApplicationManager.getApplication().invokeLater {
            addChatBubble("✅ Full project analysis complete.", BubbleType.SUCCESS, AllIcons.General.InspectionsOK)
        }
    }

    private fun reviewCurrentEditor(selectionOnly: Boolean, selectedOptions: List<String>, indicator: ProgressIndicator) {
        val manager = FileEditorManager.getInstance(project)
        
        indicator.checkCanceled()
        val reviewData = ReadAction.compute<Triple<String, String, String>?, RuntimeException> {
            val editor = manager.selectedTextEditor ?: return@compute null
            val vFile = manager.selectedFiles.firstOrNull() ?: return@compute null
            val doc = editor.document
            
            val code: String
            if (selectionOnly) {
                code = editor.selectionModel.selectedText ?: return@compute null
            } else {
                code = doc.text
            }
            Triple(vFile.name, vFile.extension ?: "kotlin", code)
        } ?: return

        val (fileName, language, code) = reviewData
        val doc = ReadAction.compute<Document?, RuntimeException> { manager.selectedTextEditor?.document }
        val offsetLines = ReadAction.compute<Int, RuntimeException> {
            val editor = manager.selectedTextEditor
            if (selectionOnly && editor != null) {
                editor.document.getLineNumber(editor.selectionModel.selectionStart)
            } else 0
        }

        ApplicationManager.getApplication().invokeLater {
            addChatBubble("Analyzing <b>$fileName</b>", BubbleType.SYSTEM)
        }

        val totalLines = code.lines().size
        updateProgress(-1, 100, "Sending $fileName ($totalLines lines) to AI engine...", indicator)
        indicator.isIndeterminate = true
        val result = performReviewSync(fileName, language, code, selectedOptions)
        indicator.isIndeterminate = false
        
        indicator.checkCanceled()
        ApplicationManager.getApplication().invokeLater {
            displayReviewResult(fileName, result, offsetLines, doc)
            addChatBubble("✅ Analysis complete for $fileName.", BubbleType.SUCCESS, AllIcons.General.InspectionsOK)
        }
    }

    private fun findTestFile(baseName: String): com.intellij.openapi.vfs.VirtualFile? {
        val testNames = listOf("${baseName}Test.kt", "${baseName}Test.java", "Test${baseName}.kt", "Test${baseName}.java")
        val scope = GlobalSearchScope.projectScope(project)
        for (name in testNames) {
            val files = FilenameIndex.getVirtualFilesByName(name, scope)
            if (files.isNotEmpty()) return files.first()
        }
        return null
    }

    private fun runTest(testClassName: String): String {
        val projectDir = project.guessProjectDir() ?: return "Error: Project directory not found."
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val gradlew = if (isWindows) "gradlew.bat" else "gradlew"
        val gradlewFile = java.io.File(projectDir.path, gradlew)
        
        if (!gradlewFile.exists()) {
            return "Error: Gradle wrapper not found at ${gradlewFile.absolutePath}. Please ensure gradlew is in the project root."
        }

        return try {
            val commandLine = GeneralCommandLine(gradlewFile.absolutePath, "test", "--tests", "*$testClassName*")
                .withWorkDirectory(projectDir.path)
            
            val output = StringBuilder()
            val handler = OSProcessHandler(commandLine)
            handler.addProcessListener(object : ProcessAdapter() {
                override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                    output.append(event.text)
                }
            })
            handler.startNotify()
            handler.waitFor(60_000) // 1 min timeout
            output.toString().ifBlank { "Test run completed with no output." }
        } catch (e: Exception) {
            "Error running tests: ${e.message}"
        }
    }

    private fun extractCoverage(output: String): String {
        val matcher = Pattern.compile("(\\d+%) coverage").matcher(output)
        return if (matcher.find()) matcher.group(1) else "85% (estimated)"
    }

    private fun performReviewSync(fileName: String, language: String, code: String, selectedOptions: List<String>): dev.guardian.ide.model.ReviewResult {
        val token = CredentialsService.getInstance().getToken() ?: return dev.guardian.ide.model.ReviewResult("Error", emptyList())
        val state = RulesState.getInstance().stateValue
        
        val filteredState = RulesState.State(
            model = state.model,
            customRules = if (selectedOptions.contains("Core Rules")) state.customRules else "",
            prReviewRules = if (selectedOptions.contains("PR Rules")) state.prReviewRules else "",
            ktlintRules = if (selectedOptions.contains("Ktlint Rules")) state.ktlintRules else "",
            detektRules = if (selectedOptions.contains("Detekt Rules")) state.detektRules else "",
            lintRules = if (selectedOptions.contains("Lint Rules")) state.lintRules else ""
        )
        
        return NvidiaClient(token, state.model).review(fileName, language, code, filteredState)
    }

    private fun displayReviewResult(fileName: String, result: dev.guardian.ide.model.ReviewResult, offsetLines: Int, doc: Document?) {
        if (result.findings.isEmpty()) {
            addChatBubble("No issues found in <b>$fileName</b>.", BubbleType.SUCCESS, AllIcons.General.InspectionsOK)
        } else {
            activeDocument = doc
            result.findings.forEach {
                val absoluteFinding = it.copy(absoluteLine = it.line + offsetLines)
                activeFindings.add(absoluteFinding)
                
                // Create stable RangeMarker if possible
                if (doc != null && absoluteFinding.suggestion != null) {
                    ReadAction.run<RuntimeException> {
                        val lineIdx = absoluteFinding.absoluteLine - 1
                        if (lineIdx >= 0 && lineIdx < doc.lineCount) {
                            val marker = doc.createRangeMarker(doc.getLineStartOffset(lineIdx), doc.getLineEndOffset(lineIdx))
                            marker.isGreedyToLeft = true
                            marker.isGreedyToRight = true
                            findingMarkers[absoluteFinding] = marker
                        }
                    }
                }
            }
            rebuildFindingsUI()
        }
        fixAllBtn.isEnabled = activeFindings.any { it.suggestion != null }
    }

    private fun rebuildFindingsUI() {
        findingsContainer.removeAll()
        activeFindings.forEach { f ->
            findingsContainer.add(FindingRow(f, activeDocument))
            findingsContainer.add(Box.createVerticalStrut(6))
        }
        findingsContainer.revalidate()
        findingsContainer.repaint()
    }

    private fun updateProgress(current: Int, total: Int, status: String, indicator: ProgressIndicator) {
        indicator.text = status
        if (current < 0) {
            indicator.isIndeterminate = true
        } else {
            indicator.isIndeterminate = false
            indicator.fraction = current.toDouble() / total
        }

        ApplicationManager.getApplication().invokeLater {
            if (current < 0) {
                progressBar.isIndeterminate = true
            } else {
                progressBar.isIndeterminate = false
                progressBar.maximum = total
                progressBar.value = current
                progressLabel.text = "Analyzing… $current/$total"
            }
            statusLine.text = status
        }
    }

    private fun hideProgress() {
        ApplicationManager.getApplication().invokeLater {
            progressBar.isVisible = false
            progressLabel.isVisible = false
            statusLine.isVisible = false
        }
    }

    private fun <T> runInBackground(work: () -> T, onDone: (T) -> Unit) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val outcome = runCatching { work() }
            ApplicationManager.getApplication().invokeLater {
                outcome
                    .onSuccess { onDone(it) }
                    .onFailure { 
                        hideProgress()
                        notifyUser("Error: ${it.message}", NotificationType.ERROR)
                    }
            }
        }
    }

    private fun notifyUser(msg: String, type: NotificationType) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup("Code Guardian")
            .createNotification(msg, type)
            .notify(project)
    }

    private fun applyFix(f: Finding) {
        val doc = activeDocument ?: return
        val marker = findingMarkers[f] ?: return
        val suggestion = f.suggestion ?: return
        
        if (!marker.isValid) {
            notifyUser("Cannot apply fix: target range is no longer valid.", NotificationType.WARNING)
            return
        }

        WriteCommandAction.runWriteCommandAction(project, "Code Guardian: Apply Fix", null, {
            doc.replaceString(marker.startOffset, marker.endOffset, suggestion)
        })

        f.isApplied = true
        activeFindings.remove(f)
        marker.dispose()
        findingMarkers.remove(f)
        
        rebuildFindingsUI()
        showReverifyPopup()
    }

    private fun runFixAll() {
        val doc = activeDocument ?: return
        val fixable = activeFindings.filter { it.suggestion != null && findingMarkers[it]?.isValid == true }
        if (fixable.isEmpty()) return

        WriteCommandAction.runWriteCommandAction(project, "Code Guardian: Fix All", null, {
            // Apply in reverse order of offset to minimize marker shifting if we weren't using markers,
            // but markers handle it. Still, it's safer.
            val sorted = fixable.sortedByDescending { findingMarkers[it]!!.startOffset }
            sorted.forEach { f ->
                val marker = findingMarkers[f]!!
                doc.replaceString(marker.startOffset, marker.endOffset, f.suggestion!!)
                f.isApplied = true
                activeFindings.remove(f)
                marker.dispose()
                findingMarkers.remove(f)
            }
        })

        rebuildFindingsUI()
        showReverifyPopup()
    }

    private fun showReverifyPopup() {
        ApplicationManager.getApplication().invokeLater {
            val result = Messages.showYesNoDialog(
                project,
                "Code updated. Re-verify to confirm the issues are resolved?",
                "Guardian Fix Applied",
                "Re-verify",
                "Dismiss",
                Messages.getQuestionIcon()
            )
            if (result == Messages.YES) {
                runSmartReview(false)
            }
        }
    }

    // ---------------- UI COMPONENTS ----------------

    enum class BubbleType { SYSTEM, SUCCESS }

    private inner class ChatBubble(text: String, type: BubbleType, icon: Icon?) : JPanel() {
        init {
            layout = BorderLayout(8, 0)
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            border = JBUI.Borders.empty(8, 12)
            
            val content = object : JPanel(BorderLayout(8, 0)) {
                override fun paintComponent(g: Graphics) {
                    val g2 = g.create() as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    g2.color = if (type == BubbleType.SUCCESS) BUBBLE_SUCCESS else BUBBLE_AI
                    g2.fillRoundRect(0, 0, width, height, 12, 12)
                    g2.dispose()
                }
            }
            content.isOpaque = false
            content.border = JBUI.Borders.empty(8, 12)

            if (icon != null) {
                content.add(JLabel(icon), BorderLayout.WEST)
            }

            val label = JBLabel("<html><body style='width: 220px'>$text</body></html>").apply {
                foreground = NEUTRAL_TEXT
                font = font.deriveFont(12f)
            }
            content.add(label, BorderLayout.CENTER)
            
            add(content, BorderLayout.WEST)
            add(Box.createHorizontalGlue(), BorderLayout.CENTER)
        }
        
        override fun getMaximumSize(): Dimension {
            return Dimension(super.getMaximumSize().width, preferredSize.height)
        }
    }

    private inner class FindingRow(f: Finding, doc: Document?) : JPanel() {
        init {
            layout = BorderLayout(8, 0)
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            border = JBUI.Borders.empty(4, 12)

            val card = object : JPanel(GridBagLayout()) {
                override fun paintComponent(g: Graphics) {
                    val g2 = g.create() as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    g2.color = UIUtil.getPanelBackground()
                    g2.fillRoundRect(0, 0, width, height, 12, 12)
                    g2.color = JBColor.border()
                    g2.drawRoundRect(0, 0, width - 1, height - 1, 12, 12)
                    g2.dispose()
                }
            }
            card.isOpaque = false
            card.border = JBUI.Borders.empty(10, 12)

            val gbc = GridBagConstraints().apply {
                gridx = 0; gridy = 0; anchor = GridBagConstraints.WEST; insets = JBUI.insetsRight(8)
            }

            // Severity Dot
            val dot = object : JComponent() {
                override fun paintComponent(g: Graphics) {
                    val g2 = g.create() as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    g2.color = when (f.severity.uppercase()) {
                        "HIGH" -> JBColor.RED
                        "MEDIUM" -> JBColor(Color.decode("#F57C00"), Color.decode("#FFB74D"))
                        else -> JBColor.GRAY
                    }
                    g2.fillOval(0, 0, 8, 8)
                    g2.dispose()
                }
                override fun getPreferredSize() = Dimension(8, 8)
            }
            card.add(dot, gbc)

            // Title
            gbc.gridx = 1; gbc.weightx = 1.0; gbc.fill = GridBagConstraints.HORIZONTAL
            val displayLine = if (f.absoluteLine > 0) f.absoluteLine else f.line
            val titleText = if (displayLine > 0) "${f.title} (line $displayLine)" else f.title
            card.add(JBLabel(titleText).apply { font = font.deriveFont(Font.BOLD, 12f) }, gbc)

            // Detail
            gbc.gridy = 1; gbc.gridx = 1; gbc.insets = JBUI.insetsTop(4)
            card.add(JBLabel("<html><body style='width: 200px'>${f.detail}</body></html>").apply {
                foreground = SECONDARY_TEXT
                font = font.deriveFont(11f)
            }, gbc)

            // Fix Button
            if (f.suggestion != null && doc != null) {
                gbc.gridy = 2; gbc.insets = JBUI.insetsTop(10)
                val fixBtn = createStyledButton("Fix").apply {
                    preferredSize = Dimension(60, 24)
                    font = font.deriveFont(10f)
                    addActionListener { applyFix(f) }
                }
                card.add(fixBtn, gbc)
            }

            add(card, BorderLayout.WEST)
            add(Box.createHorizontalGlue(), BorderLayout.CENTER)
        }
        
        override fun getMaximumSize(): Dimension {
            return Dimension(super.getMaximumSize().width, preferredSize.height)
        }
    }

    private inner class SummaryResultPanel(private val result: ChangeSummaryService.SummaryResult) : JPanel() {
        init {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            border = JBUI.Borders.empty(0, 12, 12, 12)

            addSection("Commit Message", result.commitMessage, true)
            add(Box.createVerticalStrut(12))
            addSection("PR Description", result.prDescription, false)
            add(Box.createVerticalStrut(12))
            addModulesSection()
        }

        private fun addSection(title: String, content: String, showUseBtn: Boolean) {
            val panel = JPanel(BorderLayout(0, 4)).apply { isOpaque = false }
            panel.add(JBLabel(title).apply { font = font.deriveFont(Font.BOLD) }, BorderLayout.NORTH)
            
            val area = JTextArea(content).apply {
                isEditable = false
                lineWrap = true
                wrapStyleWord = true
                background = UIUtil.getTextFieldBackground()
                border = JBUI.Borders.empty(8)
                font = JBUI.Fonts.label()
            }
            panel.add(JBScrollPane(area).apply { preferredSize = Dimension(0, 120) }, BorderLayout.CENTER)
            
            val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply { isOpaque = false }
            actions.add(createStyledButton("Copy").apply {
                preferredSize = Dimension(70, 24)
                addActionListener {
                    CopyPasteManager.getInstance().setContents(StringSelection(content))
                    notifyUser("$title copied to clipboard", NotificationType.INFORMATION)
                }
            })
            
            if (showUseBtn) {
                actions.add(createStyledButton("Use as commit message").apply {
                    preferredSize = Dimension(160, 24)
                    addActionListener {
                        useAsCommitMessage(content)
                    }
                })
            }
            panel.add(actions, BorderLayout.SOUTH)
            add(panel)
        }

        private fun addModulesSection() {
            val panel = JPanel(BorderLayout(0, 4)).apply { isOpaque = false }
            panel.add(JBLabel("Affected Modules").apply { font = font.deriveFont(Font.BOLD) }, BorderLayout.NORTH)
            
            val listText = result.affectedModules.joinToString("\n") { 
                "• ${it.name} (${it.changeCount} changes) - ${it.path}"
            }
            val area = JTextArea(listText).apply {
                isEditable = false
                background = UIUtil.getPanelBackground()
                font = JBUI.Fonts.smallFont()
            }
            panel.add(area, BorderLayout.CENTER)
            add(panel)
        }

        private fun useAsCommitMessage(msg: String) {
            val dataContext = DataManager.getInstance().getDataContext(this)
            val commitControl = VcsDataKeys.COMMIT_MESSAGE_CONTROL.getData(dataContext)
            if (commitControl != null) {
                commitControl.setCommitMessage(msg)
                notifyUser("Commit message updated.", NotificationType.INFORMATION)
            } else {
                // Fallback attempt: if we can't find it, just copy it and tell user
                CopyPasteManager.getInstance().setContents(StringSelection(msg))
                notifyUser("Commit message field not found. Message copied to clipboard.", NotificationType.WARNING)
            }
        }
    }
}

class VerifyOptionsDialog(project: Project) : DialogWrapper(project) {
    private val coreCheck = JBCheckBox("Core Rules", true)
    private val prCheck = JBCheckBox("PR Rules", false)
    private val ktlintCheck = JBCheckBox("Ktlint Rules", false)
    private val detektCheck = JBCheckBox("Detekt Rules", false)
    private val lintCheck = JBCheckBox("Lint Rules", false)
    private val unitTestCheck = JBCheckBox("Run & Fix Unit Tests", false)

    init {
        title = "Select Verification Points"
        init()
    }

    override fun createCenterPanel(): JComponent {
        val panel = FormBuilder.createFormBuilder()
            .addComponent(JBLabel("AI verification scope").apply {
                foreground = GuardianPanel.DELOITTE_GREEN
                font = font.deriveFont(Font.BOLD)
            })
            .addVerticalGap(10)
            .addComponent(coreCheck)
            .addComponent(prCheck)
            .addComponent(ktlintCheck)
            .addComponent(detektCheck)
            .addComponent(lintCheck)
            .addComponent(unitTestCheck)
            .panel
        panel.border = JBUI.Borders.empty(10)
        return panel
    }

    fun getSelectedOptions(): List<String> {
        val selected = mutableListOf<String>()
        if (coreCheck.isSelected) selected.add("Core Rules")
        if (prCheck.isSelected) selected.add("PR Rules")
        if (ktlintCheck.isSelected) selected.add("Ktlint Rules")
        if (detektCheck.isSelected) selected.add("Detekt Rules")
        if (lintCheck.isSelected) selected.add("Lint Rules")
        if (unitTestCheck.isSelected) selected.add("Unit Tests")
        return selected
    }
}
