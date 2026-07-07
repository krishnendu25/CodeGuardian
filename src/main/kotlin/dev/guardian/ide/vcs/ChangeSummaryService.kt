package dev.guardian.ide.vcs

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vcs.changes.ChangeListManager
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import dev.guardian.ide.auth.CredentialsService
import dev.guardian.ide.core.NvidiaClient
import dev.guardian.ide.settings.RulesState
import git4idea.commands.Git
import git4idea.commands.GitCommand
import git4idea.commands.GitLineHandler
import git4idea.repo.GitRepositoryManager
import java.io.File
import java.nio.file.Paths

@Service(Service.Level.PROJECT)
class ChangeSummaryService(private val project: Project) {

    private val gson = Gson()

    data class AffectedModule(
        val name: String,
        val path: String,
        var changeCount: Int = 0
    )

    data class SummaryResult(
        val commitMessage: String,
        val prTitle: String,
        val prDescription: String,
        val affectedModules: List<AffectedModule>
    )

    fun summarizeChanges(onSuccess: (SummaryResult) -> Unit, onError: (String) -> Unit) {
        val repository = GitRepositoryManager.getInstance(project).repositories.firstOrNull()
        if (repository == null) {
            onError("No Git repository found.")
            return
        }

        val currentBranch = repository.currentBranch?.name ?: "HEAD"
        val baseBranch = findBaseBranch(repository)

        // 1. Collect Uncommitted Changes (for commit message)
        val uncommittedDiff = getDiff(repository.root, "HEAD")
        
        // 2. Collect Branch Changes (for PR description)
        val branchDiff = getDiff(repository.root, "$baseBranch...HEAD")

        if (uncommittedDiff.isBlank() && branchDiff.isBlank()) {
            onError("No changes found to summarize.")
            return
        }

        // 3. Compute affected modules
        val affectedModules = computeAffectedModules()

        // 4. Call LLM
        val token = CredentialsService.getInstance().getToken()
        if (token == null) {
            onError("Please sign in first.")
            return
        }

        val prompt = buildPrompt(currentBranch, baseBranch, uncommittedDiff, branchDiff, affectedModules)
        
        try {
            val nvidiaClient = NvidiaClient(token, RulesState.getInstance().model)
            // We need a way to send this custom prompt to NvidiaClient. 
            // I'll add a generic 'chat' method or use 'review' with custom rules if I have to, 
            // but adding a new method to NvidiaClient is better.
            val response = nvidiaClient.generateChangeSummary(prompt)
            val result = parseResponse(response, affectedModules)
            onSuccess(result)
        } catch (e: Exception) {
            LOG.error("Failed to summarize changes", e)
            onError("Failed to generate summary: ${e.message}")
        }
    }

    private fun findBaseBranch(repository: git4idea.repo.GitRepository): String {
        val branches = repository.branches.remoteBranches.map { it.nameForRemoteOperations } +
                       repository.branches.localBranches.map { it.name }
        
        return when {
            branches.contains("main") -> "main"
            branches.contains("master") -> "master"
            branches.contains("develop") -> "develop"
            branches.contains("origin/main") -> "origin/main"
            branches.contains("origin/master") -> "origin/master"
            branches.contains("origin/develop") -> "origin/develop"
            else -> "main" // Default fallback
        }
    }

    private fun getDiff(root: VirtualFile, rev: String): String {
        val handler = GitLineHandler(project, root, GitCommand.DIFF)
        handler.addParameters(rev)
        // Limit diff size to avoid token limits
        val result = Git.getInstance().runCommand(handler)
        if (!result.success()) return ""
        
        val rawDiff = result.outputAsJoinedString
        return truncateDiff(rawDiff)
    }

    private fun truncateDiff(diff: String): String {
        val maxChars = 20000 // Approximate limit for LLM
        if (diff.length <= maxChars) return diff
        
        // Simple truncation for now, keeping headers if possible
        return diff.take(maxChars) + "\n... [diff truncated]"
    }

    private fun computeAffectedModules(): List<AffectedModule> {
        val changes = ChangeListManager.getInstance(project).allChanges
        val moduleMap = mutableMapOf<String, AffectedModule>()

        changes.forEach { change ->
            val vFile = change.virtualFile ?: return@forEach
            val moduleRoot = findModuleRoot(vFile)
            if (moduleRoot != null) {
                val path = moduleRoot.path
                val name = moduleRoot.name
                val affected = moduleMap.getOrPut(path) { AffectedModule(name, path) }
                affected.changeCount++
            }
        }

        return moduleMap.values.toList()
    }

    private fun findModuleRoot(file: VirtualFile): VirtualFile? {
        var current: VirtualFile? = file.parent
        val projectRoot = project.guessProjectDir()
        while (current != null && current != projectRoot) {
            if (current.findChild("build.gradle") != null || current.findChild("build.gradle.kts") != null) {
                return current
            }
            // Check for source set dirs as fallback
            val name = current.name
            if (name in listOf("shared", "androidApp", "commonMain", "iosMain")) {
                return current
            }
            current = current.parent
        }
        return projectRoot
    }

    private fun buildPrompt(current: String, base: String, uncommittedDiff: String, branchDiff: String, modules: List<AffectedModule>): String {
        val modulesText = modules.joinToString("\n") { "- ${it.name} (${it.changeCount} files) at ${it.path}" }
        
        return """
            Summarize the following code changes in branch '$current' (comparing against '$base'). 
            
            UNCOMMITTED CHANGES (for commit message):
            ${uncommittedDiff.ifBlank { "None" }}
            
            BRANCH CHANGES (vs $base, for PR description):
            ${branchDiff.ifBlank { "None" }}
            
            AFFECTED MODULES:
            $modulesText
            
            Respond ONLY with a JSON object containing:
            {
              "commitMessage": "Follow Conventional Commits: type(scope): summary\n\n- bullets",
              "prTitle": "Short descriptive title",
              "prDescription": "Summary (what & why)\n\nChanges:\n- bullets\n\nAffected modules:\n$modulesText\n\nTesting/Notes:\n- ..."
            }
        """.trimIndent()
    }

    private fun parseResponse(response: String, modules: List<AffectedModule>): SummaryResult {
        return try {
            val json = JsonParser.parseString(response.trim().removePrefix("```json").removeSuffix("```").trim()).asJsonObject
            SummaryResult(
                commitMessage = json.get("commitMessage").asString,
                prTitle = json.get("prTitle").asString,
                prDescription = json.get("prDescription").asString,
                affectedModules = modules
            )
        } catch (e: Exception) {
            // Fallback for malformed JSON
            SummaryResult(
                commitMessage = "feat: update code\n\n- Generated from diff",
                prTitle = "Update changes",
                prDescription = response,
                affectedModules = modules
            )
        }
    }

    companion object {
        private val LOG = logger<ChangeSummaryService>()
    }
}
