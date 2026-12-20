package io.github.anugrah55.muk

import android.content.SharedPreferences
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class Provider(
    val id: String, val name: String, val base: String, val model: String,
    val rpm: Int, val rpd: Int, val vision: Boolean, val keyPage: String = "",
    val note: String = "", val custom: Boolean = false
) {
    val host get() = base.toHttpUrlOrNull()?.host.orEmpty().trimEnd('.')
    val endpoint get() = base.trimEnd('/') + "/chat/completions"
    val secretId get() = "provider/$id/" + base.trimEnd('/')
    fun valid(): Boolean {
        val url = base.toHttpUrlOrNull() ?: return false
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.query != null || url.fragment != null || rpm < 1 || rpd < 1 || model.isBlank()) return false
        if (custom && Catalog.defaults.any { it.host == host }) return false
        if (host == "openrouter.ai" && model != "openrouter/free" && !model.endsWith(":free")) return false
        return name.isNotBlank() && model.none { it.isWhitespace() }
    }
}

object Catalog {
    val defaults = listOf(
        Provider("groq", "Groq", "https://api.groq.com/openai/v1", "qwen/qwen3.8-27b",
            10, 100, true, "https://console.groq.com/keys",
            "Recommended for text. Also accepts images. Groq says it does not train its own models on requests. It may retain requests for reliability or abuse checks for up to 30 days, or longer if required by law."),
        Provider("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
            "gemini-3.5-flash-lite", 5, 20, true, "https://aistudio.google.com/api-keys",
            "Optional vision provider for eligible adult developers using public, non-personal data for professional projects. Google may train on free requests and humans may review them. Do not send private data. Free use is unavailable for apps offered in the EEA, UK or Switzerland. Check your project limits in AI Studio."),
        Provider("router", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/free",
            20, 50, true, "https://openrouter.ai/settings/keys",
            "Only the free router or :free models. Hosts may have different training and review rules. .muk asks for hosts that decline data collection. Safety screening still applies.")
    )
}

interface ProviderSource {
    fun active(): List<Provider>
    fun key(p: Provider): String?
}

class Providers(private val prefs: SharedPreferences, private val vault: Vault) : ProviderSource {
    fun all(): List<Provider> {
        val extra = prefs.getStringSet("providers", emptySet()).orEmpty().sorted().map {
            Provider(it, "", "", "", 2, 10, false, custom = true)
        }
        return (Catalog.defaults + extra).map { p ->
            val prefix = p.id + "."
            p.copy(
                name = if (p.custom) prefs.getString(prefix + "name", p.name)!! else p.name,
                base = if (p.custom) prefs.getString(prefix + "base", p.base)!! else p.base,
                model = prefs.getString(prefix + "model", p.model)!!,
                rpm = prefs.getInt(prefix + "rpm", p.rpm), rpd = prefs.getInt(prefix + "rpd", p.rpd),
                vision = prefs.getBoolean(prefix + "vision", p.vision)
            )
        }
    }
    override fun active() = all().filter { it.valid() && vault.contains(it.secretId) }
    fun hasKey(p: Provider) = vault.contains(p.secretId)
    override fun key(p: Provider) = vault.read(p.secretId)

    @Synchronized fun save(p: Provider, newKey: String) {
        require(p.valid() && newKey.trim().none { it.isISOControl() || it.isWhitespace() })
        val old = all().find { it.id == p.id }
        if (newKey.isNotBlank()) vault.put(p.secretId, newKey.trim())
        check(hasKey(p))
        if (old != null && old.secretId != p.secretId) vault.remove(old.secretId)
        val prefix = p.id + "."
        prefs.edit().apply {
            if (p.custom) putStringSet("providers", prefs.getStringSet("providers", emptySet()).orEmpty() + p.id)
            putString(prefix + "name", p.name).putString(prefix + "base", p.base)
            putString(prefix + "model", p.model).putInt(prefix + "rpm", p.rpm)
            putInt(prefix + "rpd", p.rpd).putBoolean(prefix + "vision", p.vision)
        }.apply()
    }

    @Synchronized fun remove(p: Provider) {
        vault.remove(p.secretId)
        prefs.edit().apply {
            if (p.custom) putStringSet("providers", prefs.getStringSet("providers", emptySet()).orEmpty() - p.id)
            prefs.all.keys.filter { it.startsWith(p.id + ".") }.forEach { remove(it) }
        }.apply()
    }
}
