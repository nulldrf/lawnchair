package app.lawnchair.qsb.providers

import app.lawnchair.qsb.ThemingMethod
import com.android.launcher3.R

data object ChatGPT : QsbSearchProvider(
    id = "chatgpt",
    name = R.string.search_provider_chatgpt,
    icon = R.drawable.ic_chatgpt,
    themedIcon = R.drawable.ic_chatgpt_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "com.openai.chatgpt",
    website = "https://chatgpt.com/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object Claude : QsbSearchProvider(
    id = "claude",
    name = R.string.search_provider_claude,
    icon = R.drawable.ic_claude,
    themedIcon = R.drawable.ic_claude_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "com.anthropic.claude",
    website = "https://claude.ai/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object Gemini : QsbSearchProvider(
    id = "gemini",
    name = R.string.search_provider_gemini,
    icon = R.drawable.ic_gemini,
    themedIcon = R.drawable.ic_gemini_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "com.google.android.apps.bard",
    website = "https://gemini.google.com/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object Perplexity : QsbSearchProvider(
    id = "perplexity",
    name = R.string.search_provider_perplexity,
    icon = R.drawable.ic_perplexity,
    themedIcon = R.drawable.ic_perplexity_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "ai.perplexity.app.android",
    website = "https://www.perplexity.ai/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object DeepSeek : QsbSearchProvider(
    id = "deepseek",
    name = R.string.search_provider_deepseek,
    icon = R.drawable.ic_deepseek,
    themedIcon = R.drawable.ic_deepseek_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "com.deepseek.chat",
    website = "https://chat.deepseek.com/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object Grok : QsbSearchProvider(
    id = "grok",
    name = R.string.search_provider_grok,
    icon = R.drawable.ic_grok,
    themedIcon = R.drawable.ic_grok_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "ai.x.grok",
    website = "https://grok.com/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object Copilot : QsbSearchProvider(
    id = "copilot",
    name = R.string.search_provider_copilot,
    icon = R.drawable.ic_copilot,
    themedIcon = R.drawable.ic_copilot_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "com.microsoft.copilot",
    website = "https://copilot.microsoft.com/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)

data object Qwen : QsbSearchProvider(
    id = "qwen",
    name = R.string.search_provider_qwen,
    icon = R.drawable.ic_qwen,
    themedIcon = R.drawable.ic_qwen_tinted,
    themingMethod = ThemingMethod.TINT,
    packageName = "ai.qwenlm.chat.android",
    website = "https://chat.qwen.ai/",
    type = QsbSearchProviderType.APP_AND_WEBSITE,
    category = QsbSearchProviderCategory.AI_CHAT,
)
