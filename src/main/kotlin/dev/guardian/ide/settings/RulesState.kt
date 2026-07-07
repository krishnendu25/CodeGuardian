package dev.guardian.ide.settings

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service

/**
 * Persisted, user-editable configuration for Code Guardian.
 *
 * @author Krishnendu Manna
 */
@Service(Service.Level.APP)
@State(name = "CodeGuardianSettings", storages = [Storage("codeGuardian.xml")])
class RulesState : PersistentStateComponent<RulesState.State> {

    data class State(
        var model: String = "deepseek-ai/deepseek-v4-pro",
        var customRules: String = DEFAULT_CORE_RULES,
        var ktlintRules: String = DEFAULT_KTLINT_RULES,
        var detektRules: String = DEFAULT_DETEKT_RULES,
        var lintRules: String = DEFAULT_LINT_RULES,
        var prReviewRules: String = DEFAULT_PR_RULES,
    )

    var stateValue = State()
    override fun getState(): State = stateValue
    override fun loadState(s: State) { stateValue = s }

    var model: String
        get() = stateValue.model
        set(v) { stateValue.model = v }

    var customRules: String
        get() = stateValue.customRules
        set(v) { stateValue.customRules = v }

    var ktlintRules: String
        get() = stateValue.ktlintRules
        set(v) { stateValue.ktlintRules = v }

    var detektRules: String
        get() = stateValue.detektRules
        set(v) { stateValue.detektRules = v }

    var lintRules: String
        get() = stateValue.lintRules
        set(v) { stateValue.lintRules = v }

    var prReviewRules: String
        get() = stateValue.prReviewRules
        set(v) { stateValue.prReviewRules = v }

    companion object {
        fun getInstance(): RulesState = service()

        val DEFAULT_CORE_RULES = """
# General Code Review Rules

1. The code must do what its description or ticket says.
2. Handle edge cases: empty input, null/missing values, zero, negative numbers, very large input.
3. Do not ignore or silently swallow errors. Every failure is handled, returned, or logged.
4. No secrets in code — API keys, passwords, tokens, or private URLs must not be hardcoded.
5. Anything opened must be closed: files, streams, connections, cursors, listeners.
6. Do not block on slow work (network, disk, heavy computation) on the main or UI thread.
7. Background work must run in a defined scope that can be cancelled.
8. Keep each function focused on one job; split functions that do too much.
9. Names must reveal intent. Flag vague names (data, tmp, x, manager).
10. Remove dead code, commented-out blocks, and stray debug output.
        """.trimIndent()

        val DEFAULT_PR_RULES = """
# Pull Request Review Standard — KMP & Android

- No !! non-null assertions on values that can realistically be null.
- Suspend functions are main-safe (they don't block the calling thread).
- Lifecycle-aware collection of flows (repeatOnLifecycle / flowWithLifecycle).
- No Context, Activity, View, or Fragment leaks.
- Resources are released (cursors, streams, receivers, sensors).
- Business logic lives in shared/domain layers, not in UI.
- No secrets, API keys, or tokens committed.
- Network uses TLS with proper certificate validation.
- Images and large payloads are sized and cached sensibly.
- New/changed logic has tests; bug fixes include a regression test.
        """.trimIndent()

        val DEFAULT_KTLINT_RULES = """
# .editorconfig — Formatting and Style Standards
root = true

[*]
charset = utf-8
end_of_line = lf
insert_final_newline = true
trim_trailing_whitespace = true
indent_style = space
indent_size = 4
max_line_length = 120

[*.{kt,kts}]
# Pedantic Formatting Rules:
ktlint_standard_no-wildcard-imports = enabled
ktlint_standard_no-consecutive-blank-lines = enabled
ktlint_standard_indent = enabled
ktlint_standard_final-newline = enabled
ktlint_standard_import-ordering = enabled
ktlint_code_style = ktlint_official
        """.trimIndent()

        val DEFAULT_DETEKT_RULES = """
# detekt.yml — Static Analysis and Code Smells
complexity:
  active: true
  TooManyFunctions:
    active: true
    threshold: 20
naming:
  active: true
  VariableNaming:
    active: true
style:
  active: true
  WildcardImport:
    active: true
  MaxLineLength:
    active: true
    threshold: 120
        """.trimIndent()

        val DEFAULT_LINT_RULES = """
<?xml version="1.0" encoding="UTF-8"?>
<lint>
    <!-- Critical Android/Kotlin Checks -->
    <issue id="HardcodedText" severity="error" />
    <issue id="HardcodedDebugMode" severity="fatal" />
    <issue id="Recycle" severity="error" />
    <issue id="StaticFieldLeak" severity="error" />
    <issue id="WrongThread" severity="error" />
    <issue id="ComposableNaming" severity="error" />
    <issue id="UnrememberedMutableState" severity="error" />
</lint>
        """.trimIndent()
    }
}
