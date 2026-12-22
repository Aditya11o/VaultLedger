package com.example.ai

import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * Central reversible switch for Firebase Cloud AI features (AI Smart Entry,
 * AI Financial Coach, and proactive budget-alert AI checks).
 *
 * Flip [IS_CLOUD_AI_AVAILABLE] back to `true` once Firebase App Check release
 * attestation succeeds cleanly. On-device ML Kit OCR is unaffected.
 */
object VaultAiFeatureConfig {
    const val IS_CLOUD_AI_AVAILABLE: Boolean = false

    const val TEMPORARILY_UNAVAILABLE_MESSAGE: String =
        "AI features are temporarily unavailable. Manual entry and analytics remain available."

    internal fun sanitizeCloudAiError(rawMessage: String?, fallback: String): String {
        if (rawMessage.isNullOrBlank()) return fallback
        return if (
            rawMessage.contains("App Check", ignoreCase = true) ||
            rawMessage.contains("attestation", ignoreCase = true) ||
            rawMessage.contains("token is invalid", ignoreCase = true)
        ) {
            TEMPORARILY_UNAVAILABLE_MESSAGE
        } else {
            fallback
        }
    }
}

data class NaturalLanguageEntryDraft(
    val entryKind: String, // "EXPENSE" or "INCOME"
    val titleOrMerchant: String,
    val amountDecimal: Double,
    val currencyCode: String,
    val suggestedCategoryName: String,
    val suggestedIncomeSource: String,
    val suggestedAccountName: String,
    val note: String
)

data class AiFinancialCoachReport(
    val healthScore: Int,
    val headline: String,
    val summary: String,
    val anomalyAlerts: List<String>,
    val savingsTips: List<String>,
    val budgetAction: String
)

data class FinancialCoachSnapshot(
    val monthLabel: String,
    val currencyCode: String,
    val totalIncomeFormatted: String,
    val totalExpenseFormatted: String,
    val netCashflowFormatted: String,
    val savingsRatePct: Int?,
    val monthlyBudgetFormatted: String,
    val topCategorySummaries: List<String>,
    val activeGoalsCount: Int,
    val upcomingBillsCount: Int
)

interface VaultAiAdvisor {
    suspend fun parseNaturalLanguageEntry(
        userText: String,
        homeCurrencyCode: String,
        categoryNames: List<String>,
        accountNames: List<String>
    ): Result<NaturalLanguageEntryDraft>

    suspend fun generateFinancialInsights(
        snapshot: FinancialCoachSnapshot
    ): Result<AiFinancialCoachReport>
}

/**
 * Gemini AI service powered exclusively by Firebase AI Logic (`Firebase.ai`),
 * requiring zero API keys and protected by Firebase App Check.
 *
 * Uses `gemini-4-hydrogen` (ThinkingLevel.LOW) as primary with automatic split-timeout failover
 * (25s primary -> 35s fallback) to `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL).
 */
class FirebaseVaultAiService : VaultAiAdvisor {

    companion object {
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
    }

    private val nlSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "entryKind" to Schema.enumeration(listOf("EXPENSE", "INCOME")),
                "titleOrMerchant" to Schema.string("Short merchant name or income title"),
                "amountDecimal" to Schema.double("Positive numeric amount in major units"),
                "currencyCode" to Schema.string("3-letter ISO currency code such as INR, USD, EUR"),
                "suggestedCategoryName" to Schema.string("Closest matching expense category name"),
                "suggestedIncomeSource" to Schema.enumeration(
                    listOf("salary", "freelance", "refund", "dividend", "gift", "other")
                ),
                "suggestedAccountName" to Schema.string("Matching account/wallet name or empty string"),
                "note" to Schema.string("Concise memo or context")
            )
        )
    }

    private val coachSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "healthScore" to Schema.integer("Financial health score from 0 to 100"),
                "headline" to Schema.string("Concise 1-sentence executive insight"),
                "summary" to Schema.string("2-sentence assessment of cashflow, budget pace, and savings rate"),
                "anomalyAlerts" to Schema.array(Schema.string("Specific spending spike or risk")),
                "savingsTips" to Schema.array(Schema.string("Actionable money-saving suggestion")),
                "budgetAction" to Schema.string("One concrete budget tweak for the rest of the month")
            )
        )
    }

    private val nlPrimaryModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                temperature = 0.1f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = nlSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = content {
                text(
                    "You are VaultLedger's structured financial transaction parser. " +
                        "Extract exact expense or income details from short user sentences. " +
                        "Never fabricate amounts. Default to the user's home currency if none is specified."
                )
            }
        )
    }

    private val nlFallbackModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                temperature = 0.1f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = nlSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    "Extract exact expense or income details into JSON. Default to the home currency if omitted."
                )
            }
        )
    }

    private val coachPrimaryModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = generationConfig {
                temperature = 0.35f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = coachSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = content {
                text(
                    "You are VaultLedger's senior personal finance advisor. " +
                        "Analyze the user's aggregated monthly cashflow and category totals. " +
                        "Be concise, specific, encouraging, and practical. Never invent numbers not given."
                )
            }
        )
    }

    private val coachFallbackModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                temperature = 0.35f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = coachSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(
                    "Analyze the aggregated monthly finance summary and return concise actionable JSON insights."
                )
            }
        )
    }

    private suspend fun collectStreamingJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String
    ): String {
        val primaryAttempt = runCatching {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                val sb = StringBuilder()
                primary.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim().also { require(it.isNotEmpty()) { "Empty AI response." } }
            }
        }
        primaryAttempt.onSuccess { return it }
        primaryAttempt.exceptionOrNull()?.let { err ->
            if (err is CancellationException) throw err
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) {
            val sb = StringBuilder()
            fallback.generateContentStream(prompt).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString().trim().also { require(it.isNotEmpty()) { "Empty AI fallback response." } }
        }
    }

    override suspend fun parseNaturalLanguageEntry(
        userText: String,
        homeCurrencyCode: String,
        categoryNames: List<String>,
        accountNames: List<String>
    ): Result<NaturalLanguageEntryDraft> {
        val clean = userText.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Enter a transaction sentence first."))

        return try {
            val prompt = buildString {
                appendLine("User entry: \"$clean\"")
                appendLine("Home currency: $homeCurrencyCode")
                appendLine("Available expense categories: ${categoryNames.joinToString(", ").ifBlank { "Dining & Coffee, Groceries, Transport, Bills & Utilities, Shopping" }}")
                appendLine("Available accounts/wallets: ${accountNames.joinToString(", ").ifBlank { "Bank Account, UPI Wallet, Cash, Credit Card" }}")
                appendLine("Return strict JSON matching the schema.")
            }
            val rawJson = collectStreamingJson(nlPrimaryModel, nlFallbackModel, prompt)
            val obj = JSONObject(rawJson)
            val amount = obj.optDouble("amountDecimal", 0.0)
            require(amount > 0.0 && amount.isFinite()) {
                "Could not detect a valid positive amount in your entry."
            }
            val draft = NaturalLanguageEntryDraft(
                entryKind = obj.optString("entryKind", "EXPENSE").uppercase(),
                titleOrMerchant = obj.optString("titleOrMerchant", "").trim().ifBlank { clean.take(40) },
                amountDecimal = amount,
                currencyCode = obj.optString("currencyCode", homeCurrencyCode).trim().uppercase()
                    .ifBlank { homeCurrencyCode },
                suggestedCategoryName = obj.optString("suggestedCategoryName", "").trim(),
                suggestedIncomeSource = obj.optString("suggestedIncomeSource", "other").trim().lowercase(),
                suggestedAccountName = obj.optString("suggestedAccountName", "").trim(),
                note = obj.optString("note", "").trim()
            )
            Result.success(draft)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun generateFinancialInsights(
        snapshot: FinancialCoachSnapshot
    ): Result<AiFinancialCoachReport> {
        return try {
            val prompt = buildString {
                appendLine("Analyze this monthly personal finance snapshot for ${snapshot.monthLabel}:")
                appendLine("- Currency: ${snapshot.currencyCode}")
                appendLine("- Total Income: ${snapshot.totalIncomeFormatted}")
                appendLine("- Total Spending: ${snapshot.totalExpenseFormatted}")
                appendLine("- Net Cashflow: ${snapshot.netCashflowFormatted}")
                appendLine("- Savings Rate: ${snapshot.savingsRatePct?.let { "$it%" } ?: "Not recorded yet"}")
                appendLine("- Monthly Budget Target: ${snapshot.monthlyBudgetFormatted}")
                appendLine("- Active Savings Goals: ${snapshot.activeGoalsCount}")
                appendLine("- Scheduled Recurring Bills: ${snapshot.upcomingBillsCount}")
                appendLine("- Category Breakdown:")
                if (snapshot.topCategorySummaries.isEmpty()) {
                    appendLine("  (No expenses logged this month yet)")
                } else {
                    snapshot.topCategorySummaries.forEach { appendLine("  * $it") }
                }
                appendLine("Return strict JSON matching the schema with 1-3 anomaly alerts and 2-3 specific savings tips.")
            }
            val rawJson = collectStreamingJson(coachPrimaryModel, coachFallbackModel, prompt)
            val obj = JSONObject(rawJson)
            val alertsArr = obj.optJSONArray("anomalyAlerts")
            val tipsArr = obj.optJSONArray("savingsTips")
            val alerts = buildList {
                if (alertsArr != null) {
                    for (i in 0 until alertsArr.length()) {
                        val s = alertsArr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            val tips = buildList {
                if (tipsArr != null) {
                    for (i in 0 until tipsArr.length()) {
                        val s = tipsArr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            Result.success(
                AiFinancialCoachReport(
                    healthScore = obj.optInt("healthScore", 70).coerceIn(0, 100),
                    headline = obj.optString("headline", "Monthly Financial Check-In").trim(),
                    summary = obj.optString("summary", "").trim(),
                    anomalyAlerts = alerts,
                    savingsTips = tips,
                    budgetAction = obj.optString("budgetAction", "").trim()
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
