package me.djyx.modularime.ai

import me.djyx.modularime.data.AiPreferences
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Bounded path discovery on the configured origin; never guesses a credential recipient. */
internal object FimEndpoints {
    fun candidates(config: CompletionClient.Config): List<String> {
        val base = AiPreferences.validateBaseUrl(config.baseUrl).toHttpUrl()
        val endpoint = AiTransport.endpoint(base, AiTransport.Mode.FIM)
        val prefix = endpoint.encodedPath.removeSuffix("/completions").trimEnd('/')
        val parent = if (prefix.endsWith("/v1") || prefix.endsWith("/beta")) prefix.substringBeforeLast('/') else prefix
        val paths = linkedSetOf(prefix, "$parent/v1", "$parent/beta", parent)
        val results = linkedSetOf<String>()
        // An explicit advanced override was supplied by the user, not inferred from a model.
        if (config.fimBaseUrl.isNotBlank()) {
            val override = AiPreferences.validateBaseUrl(config.fimBaseUrl).toHttpUrl()
            results += AiTransport.endpoint(override, AiTransport.Mode.FIM).toString()
        }
        for (path in paths) {
            val candidate = base.newBuilder().encodedPath("${path.trimEnd('/')}/completions").build()
            check(candidate.scheme == base.scheme && candidate.host == base.host && candidate.port == base.port)
            results += candidate.toString()
        }
        return results.take(4)
    }
}
