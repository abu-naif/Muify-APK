package com.example.muify

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** Selects exactly one configured resolver. A disabled or invalid mode uses protocol v1. */
internal class PlaybackAudioResolvers private constructor(
    val requested: Mode,
    val selected: Mode,
    val fallbackReason: String?,
    private val create: ((OkHttpClient, () -> Unit, (String, String) -> Unit) -> NativeAudioResolver)?
) {
    enum class Mode { SERVER_RESOLVED, NATIVE_METADATA, NATIVE_DIRECT }

    fun resolver(
        client: OkHttpClient,
        requestStarted: () -> Unit = {},
        event: (String, String) -> Unit = { _, _ -> }
    ): NativeAudioResolver? = create?.invoke(client, requestStarted, event)

    companion object {
        fun fromBuildConfig(): PlaybackAudioResolvers = fromValues(
            Mode.valueOf(BuildConfig.AUDIO_RESOLVER_MODE), BuildConfig.NATIVE_DIRECT_ENABLED,
            BuildConfig.NATIVE_DIRECT_CONFIGURATION, BuildConfig.NATIVE_AUDIO_METADATA_URL
        )

        fun fromValues(
            mode: Mode,
            directEnabled: Boolean,
            directConfiguration: String,
            metadataUrl: String,
            directAudioPort: Int = 443
        ): PlaybackAudioResolvers {
            fun fallback(reason: String?) = PlaybackAudioResolvers(mode, Mode.SERVER_RESOLVED, reason, null)
            return when (mode) {
                Mode.SERVER_RESOLVED -> fallback(null)
                Mode.NATIVE_METADATA -> {
                    val endpoint = HttpsAudioExtractor.configured(metadataUrl)
                        ?: return fallback("metadata_endpoint_missing_or_invalid")
                    PlaybackAudioResolvers(mode, mode, null) { client, requestStarted, event ->
                        val extractor = HttpsAudioExtractor(endpoint, client, requestStarted)
                        NativeAudioResolver(endpoint, extractor::resolve, event = event)
                    }
                }
                Mode.NATIVE_DIRECT -> {
                    if (!directEnabled) return fallback("direct_feature_disabled")
                    if (directConfiguration.isBlank()) return fallback("direct_public_configuration_missing_or_invalid")
                    val access = parseDirect(directConfiguration, directAudioPort)
                        ?: return fallback("direct_public_configuration_rejected")
                    PlaybackAudioResolvers(mode, mode, null) { client, requestStarted, event ->
                        DirectPlayerAudioExtractor(access, client, requestStarted = requestStarted).asNativeResolver(event)
                    }
                }
            }
        }

        internal fun parseDirect(raw: String, audioPort: Int = 443): DirectPlayerAudioExtractor.PlayerAccess? {
            val config = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
            val endpoint: HttpUrl = config.hybridText("endpoint")?.let(HttpsAudioExtractor::configured)
                ?: return null
            val context = config["context"] as? JsonObject ?: return null
            val client = context["client"] as? JsonObject ?: return null
            if (context.keys != setOf("client") || client.keys.any { it !in setOf("clientName", "clientVersion", "hl", "gl") } ||
                client.hybridText("clientName").isNullOrBlank() || client.hybridText("clientVersion").isNullOrBlank()
            ) return null
            val domains = (config["domains"] as? JsonArray)?.map {
                (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content ?: return null
            }?.takeIf { it.size in 1..8 } ?: return null
            val headerConfig = config["headers"] as? JsonObject ?: return null
            val headers = Headers.Builder()
            for (name in headerConfig.keys) {
                if (name !in setOf("X-YouTube-Client-Name", "X-YouTube-Client-Version")) return null
                val value = headerConfig.hybridText(name)?.takeIf { it.matches(Regex("[0-9]+(?:\\.[0-9]+){0,7}")) }
                    ?: return null
                headers.add(name, value)
            }
            return runCatching {
                DirectPlayerAudioExtractor.PlayerAccess(endpoint, context, domains.first(),
                    audioPort, headers.build(), additionalAudioDomains = domains.drop(1).toSet())
            }.getOrNull()
        }
    }
}
