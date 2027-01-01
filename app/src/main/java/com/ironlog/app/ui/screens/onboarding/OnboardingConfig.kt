package com.ironlog.app.ui.screens.onboarding

object OnboardingConfig {

    enum class AiProvider(val key: String, val displayName: String, val baseUrl: String, val apiFormat: String) {
        GEMINI("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "openai"),
        OPENAI("openai", "OpenAI", "https://api.openai.com/v1", "openai"),
        CLAUDE("claude", "Claude", "https://api.anthropic.com", "anthropic"),
        DEEPSEEK("deepseek", "DeepSeek", "https://api.deepseek.com", "openai"),
        KIMI("kimi", "Kimi", "https://api.moonshot.ai/v1", "openai"),
        OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai"),
        CUSTOM("custom", "Custom", "", "openai"),
    }

    data class AiModelOption(
        val modelId: String,
        val displayName: String,
        val subtitle: String,
    )

    val geminiModels = listOf(
        AiModelOption("gemini-2.0-flash-lite", "Gemini 2.0 Flash-Lite", "Recommended free tier"),
        AiModelOption("gemini-2.0-flash", "Gemini 2.0 Flash", "Free, fast, 1M context"),
        AiModelOption("gemini-2.5-flash", "Gemini 2.5 Flash", "Fast, stronger reasoning"),
        AiModelOption("gemini-2.5-pro", "Gemini 2.5 Pro", "Best reasoning"),
    )

    val openAiModels = listOf(
        AiModelOption("gpt-4o-mini", "GPT-4o Mini", "Fast and cost-efficient"),
        AiModelOption("gpt-4o", "GPT-4o", "Most capable"),
    )

    val claudeModels = listOf(
        AiModelOption("claude-3-5-haiku-latest", "Claude 3.5 Haiku", "Fast plan drafting"),
        AiModelOption("claude-3-5-sonnet-latest", "Claude 3.5 Sonnet", "Stronger reasoning"),
    )

    val deepSeekModels = listOf(
        AiModelOption("deepseek-chat", "DeepSeek Chat", "Low-cost structured output"),
        AiModelOption("deepseek-reasoner", "DeepSeek Reasoner", "More deliberate planning"),
    )

    val kimiModels = listOf(
        AiModelOption("moonshot-v1-8k", "Kimi 8K", "Fast"),
        AiModelOption("moonshot-v1-32k", "Kimi 32K", "Longer plans"),
        AiModelOption("moonshot-v1-128k", "Kimi 128K", "Large context"),
    )

    val openRouterModels = listOf(
        AiModelOption("google/gemini-2.0-flash-001", "Gemini 2.0 Flash", "OpenRouter"),
        AiModelOption("anthropic/claude-3.5-sonnet", "Claude 3.5 Sonnet", "OpenRouter"),
        AiModelOption("openai/gpt-4o-mini", "GPT-4o Mini", "OpenRouter"),
    )

    fun modelsFor(provider: AiProvider): List<AiModelOption> = when (provider) {
        AiProvider.GEMINI -> geminiModels
        AiProvider.OPENAI -> openAiModels
        AiProvider.CLAUDE -> claudeModels
        AiProvider.DEEPSEEK -> deepSeekModels
        AiProvider.KIMI -> kimiModels
        AiProvider.OPENROUTER -> openRouterModels
        AiProvider.CUSTOM -> emptyList()
    }

    fun defaultModelFor(provider: AiProvider): String = when (provider) {
        AiProvider.GEMINI -> "gemini-2.0-flash-lite"
        AiProvider.OPENAI -> "gpt-4o-mini"
        AiProvider.CLAUDE -> "claude-3-5-haiku-latest"
        AiProvider.DEEPSEEK -> "deepseek-chat"
        AiProvider.KIMI -> "moonshot-v1-32k"
        AiProvider.OPENROUTER -> "google/gemini-2.0-flash-001"
        AiProvider.CUSTOM -> ""
    }

    fun providerFor(key: String): AiProvider =
        AiProvider.entries.firstOrNull { it.key == key.lowercase() || it.name == key.uppercase() } ?: AiProvider.GEMINI

    fun isKeyFormatValid(provider: AiProvider, key: String): Boolean = key.trim().length >= 12

    const val AI_STUDIO_URL = "https://aistudio.google.com/app/apikey"

    data class BaselineOption(
        val label: String,
        val description: String,
        val progressionStyle: String,
        val defaultGoalMode: String,
    )

    val baselineOptions = listOf(
        BaselineOption("Conservative", "Smaller progression steps; suitable for new or returning training", "LINEAR", "STRENGTH"),
        BaselineOption("Balanced", "Steady progression with room to adapt", "DOUBLE_PROGRESSION", "HYPERTROPHY"),
        BaselineOption("Aggressive", "Faster progression for experienced training", "UNDULATING", "GENERAL_FITNESS"),
    )

}
