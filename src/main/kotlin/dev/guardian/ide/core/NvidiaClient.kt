package dev.guardian.ide.core

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.intellij.openapi.diagnostic.logger
import com.intellij.util.io.HttpRequests
import dev.guardian.ide.model.Finding
import dev.guardian.ide.model.ReviewResult
import dev.guardian.ide.settings.RulesState
import java.net.SocketTimeoutException

/**
 * NVIDIA (OpenAI-compatible) client.
 * Using IntelliJ's HttpRequests to ensure we respect the IDE's Proxy settings
 * (like "Auto-detect" seen in your settings screenshot).
 *
 * @author Krishnendu Manna
 */
class NvidiaClient(apiKey: String, private val model: String) {

    private val apiKey = apiKey.trim()
    private val gson = Gson()

    private data class Resp(val status: Int, val body: String)

    /** Credential check. Returns null on success, or a human-readable error. */
    fun verify(): String? {
        val url = "$BASE_URL/models"
        return try {
            HttpRequests.request(url)
                .connectTimeout(30_000)
                .readTimeout(30_000)
                .tuner {
                    it.setRequestProperty("Authorization", "Bearer $apiKey")
                    it.setRequestProperty("Accept", "application/json")
                    it.setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                .readString()
            LOG.info("verify OK")
            null
        } catch (e: Exception) {
            LOG.warn("verify failed: ${e.message}", e)
            "Sign-in failed: ${describe(e)}"
        }
    }

    fun review(fileName: String, language: String, code: String, rulesState: RulesState.State): ReviewResult {
        val system = buildString {
            appendLine("You are an ELITE, EXTREMELY PEDANTIC Senior Android & Kotlin Code Security Architect and Static Analysis Engine.")
            appendLine("Your objective is ZERO TOLERANCE for code smells, formatting errors, or security risks.")
            appendLine("You must perform a LINE-BY-LINE audit and identify EVERY SINGLE violation of the rules below, no matter how small.")

            appendLine("\n[CRITICAL DIRECTIVE: STRICTURES]")
            appendLine("1. FORMATTING: Flag EVERY extra newline, trailing space, or indentation slip (Ktlint).")
            appendLine("2. IMPORTS: Flag EVERY wildcard import (e.g., import x.*). They are strictly forbidden.")
            appendLine("3. HARDCODED STRINGS: Flag EVERY hardcoded user-facing string. They MUST use Android resources (Strings.xml).")
            appendLine("4. PERFORMANCE: Flag unnecessary memory allocations, non-main-safe coroutines, or blocking calls.")
            appendLine("5. SECURITY: Flag hardcoded secrets, unprotected exported components, or weak crypto.")
            
            if (rulesState.customRules.isNotBlank()) {
                appendLine("\n### CORE LOGIC RULES:")
                appendLine(rulesState.customRules)
            }
            
            if (rulesState.prReviewRules.isNotBlank()) {
                appendLine("\n### PR STANDARDS:")
                appendLine(rulesState.prReviewRules)
            }
            
            if (rulesState.ktlintRules.isNotBlank()) {
                appendLine("\n### KTLINT FORMATTING (Strict Enforcement):")
                appendLine(rulesState.ktlintRules)
            }
            
            if (rulesState.detektRules.isNotBlank()) {
                appendLine("\n### DETEKT STATIC ANALYSIS (Strict Enforcement):")
                appendLine(rulesState.detektRules)
            }
            
            if (rulesState.lintRules.isNotBlank()) {
                appendLine("\n### ANDROID LINT (Strict Enforcement):")
                appendLine(rulesState.lintRules)
            }

            appendLine("\n[OUTPUT INSTRUCTIONS]")
            appendLine("- You MUST find at least one issue if the code is not 100% perfect according to industry best practices.")
            appendLine("- If a 'suggestion' is provided, it must be valid, compilable code that fixes the exact line.")
            appendLine("- When providing a 'suggestion', also provide 'originalSnippet' which is the EXACT original code you are replacing.")
            appendLine("- Respond ONLY with MINIFIED JSON. No conversation. No markdown.")
            appendLine(
                """{"summary":"Extreme Audit Summary","findings":[{"severity":"HIGH|MEDIUM|LOW","line":1,"title":"STRICT_ISSUE","detail":"Deep technical explanation","originalSnippet":"code to replace","suggestion":"replacement code"}]}"""
            )
        }
        val user = "File: $fileName (language: $language)\n\nCode:\n```\n$code\n```"
        val payload = gson.toJson(
            mapOf(
                "model" to model,
                "max_tokens" to 16384,
                "temperature" to 1.0,
                "top_p" to 0.95,
                "chat_template_kwargs" to mapOf("thinking" to false),
                "messages" to listOf(
                    mapOf("role" to "system", "content" to system),
                    mapOf("role" to "user", "content" to user)
                ),
                "stream" to false
            )
        )
        return try {
            val r = call(payload)
            if (r.status !in 200..299) {
                LOG.warn("review HTTP ${r.status}: ${shorten(r.body)}")
                ReviewResult("API error ${r.status}: ${describeHttp(r.status, r.body)}", emptyList())
            } else {
                parse(r.body)
            }
        } catch (e: Exception) {
            LOG.warn("review failed: ${describe(e)}", e)
            ReviewResult("Review failed: ${describe(e)}", emptyList())
        }
    }

    fun fixTest(fileName: String, code: String, testName: String, testCode: String, errorLog: String): String {
        val system = """
            You are a senior Android/Kotlin developer. A unit test is failing.
            Your task is to fix the production code to make the test pass.
            Respond ONLY with the complete updated code for the production file.
            Do not include any explanation or markdown blocks.
        """.trimIndent()
        
        val user = """
            Production File: $fileName
            Code:
            $code
            
            Test File: $testName
            Test Code:
            $testCode
            
            Error Log:
            $errorLog
        """.trimIndent()

        val payload = gson.toJson(
            mapOf(
                "model" to model,
                "max_tokens" to 16384,
                "temperature" to 1.0,
                "top_p" to 0.95,
                "chat_template_kwargs" to mapOf("thinking" to false),
                "messages" to listOf(
                    mapOf("role" to "system", "content" to system),
                    mapOf("role" to "user", "content" to user)
                ),
                "stream" to false
            )
        )
        
        return try {
            val r = call(payload)
            val root = JsonParser.parseString(r.body).asJsonObject
            root.getAsJsonArray("choices")
                ?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")?.get("content")?.asString ?: code
        } catch (e: Exception) {
            code
        }
    }

    fun generateChangeSummary(prompt: String): String {
        val payload = gson.toJson(
            mapOf(
                "model" to model,
                "max_tokens" to 4096,
                "temperature" to 0.7,
                "messages" to listOf(
                    mapOf("role" to "system", "content" to "You are a helpful assistant that summarizes code changes for commit messages and PR descriptions."),
                    mapOf("role" to "user", "content" to prompt)
                ),
                "stream" to false
            )
        )
        
        return try {
            val r = call(payload)
            val root = JsonParser.parseString(r.body).asJsonObject
            root.getAsJsonArray("choices")
                ?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")?.get("content")?.asString ?: ""
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    private fun call(bodyJson: String): Resp {
        val url = "$BASE_URL/chat/completions"
        val start = System.currentTimeMillis()
        return try {
            val text = HttpRequests.post(url, "application/json")
                .connectTimeout(60_000)
                .readTimeout(120_000)
                .isReadResponseOnError(true)
                .tuner {
                    it.setRequestProperty("Authorization", "Bearer $apiKey")
                    it.setRequestProperty("Accept", "application/json")
                    it.setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                .connect { request ->
                    request.write(bodyJson)
                    request.readString()
                }
            LOG.info("HTTP 200 in ${System.currentTimeMillis() - start} ms")
            Resp(200, text)
        } catch (e: HttpRequests.HttpStatusException) {
            Resp(e.statusCode, e.message ?: "HTTP ${e.statusCode}")
        }
    }

    private fun describe(e: Exception): String = when (e) {
        is SocketTimeoutException -> "Request timed out. The server or proxy didn't respond in time."
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun describeHttp(status: Int, body: String): String = when (status) {
        401 -> "Unauthorized — Check your API key."
        403 -> "Forbidden — Check your access to this model."
        429 -> "Rate limited / Out of credits."
        else -> shorten(body)
    }

    private fun parse(body: String): ReviewResult = try {
        val root = JsonParser.parseString(body).asJsonObject
        val text = root.getAsJsonArray("choices")
            ?.firstOrNull()?.asJsonObject
            ?.getAsJsonObject("message")?.get("content")?.asString ?: "{}"
        val cleaned = text.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val obj = JsonParser.parseString(cleaned).asJsonObject
        val summary = obj.get("summary")?.asString ?: "No summary."
            val findings = obj.getAsJsonArray("findings")?.map {
                val o = it.asJsonObject
                Finding(
                    severity = o.get("severity")?.asString ?: "LOW",
                    line = o.get("line")?.asInt ?: 0,
                    title = o.get("title")?.asString ?: "Issue",
                    detail = o.get("detail")?.asString ?: "",
                    originalSnippet = o.get("originalSnippet")?.asString?.ifBlank { null },
                    suggestion = o.get("suggestion")?.asString?.ifBlank { null },
                )
            } ?: emptyList()
        ReviewResult(summary, findings)
    } catch (e: Exception) {
        LOG.warn("parse failed; raw=${shorten(body)}", e)
        ReviewResult("Could not parse review response: ${e.message}", emptyList())
    }

    private fun shorten(s: String) = if (s.length > 300) s.take(300) + "…" else s

    companion object {
        private val LOG = logger<NvidiaClient>()
        private const val BASE_URL = "https://integrate.api.nvidia.com/v1"
    }
}
