# Experimental native audio source

## Direct player resolver

`DirectPlayerAudioExtractor` expects the upstream service's player response, including `playabilityStatus`, `videoDetails`, and `streamingData.adaptiveFormats`. It sends a player POST with the video ID and a caller-supplied client context. It accepts only a directly usable AAC/M4A candidate, then checks a credential-free byte-range request. It does not need the metadata proxy described below.

The playback service selects one resolver mode. `SERVER_RESOLVED` uses v1. `NATIVE_METADATA` uses the configured metadata endpoint. `NATIVE_DIRECT` uses the direct player POST and v2 after a successful configuration check. An explicit direct selection never falls through to the metadata proxy. Direct extraction only runs after an applicable Muify grant. A missing grant, an unready or unusable native source, and an older backend all retain the server-resolved path.

Direct opt-in is available only in the benchmark build. For an authorized device trial, populate the following **public** environment variables with the upstream provider's approved values, then run:

```sh
./gradlew :app:assembleBenchmark \
  -Pmuify.audioResolverMode=NATIVE_DIRECT \
  -Pmuify.nativeDirectEnabled=true \
  -Pmuify.nativeDirectEndpoint="${APPROVED_PLAYER_ENDPOINT:?}" \
  -Pmuify.nativeDirectClientName="${APPROVED_CLIENT_NAME:?}" \
  -Pmuify.nativeDirectClientVersion="${APPROVED_CLIENT_VERSION:?}" \
  -Pmuify.nativeDirectCdnDomains="${APPROVED_CDN_DOMAINS:?}"
```

- `nativeDirectEndpoint` is the approved HTTPS player endpoint without a query, fragment, or embedded credentials.
- `nativeDirectClientName` and `nativeDirectClientVersion` supply the approved `context.client` identity. Optional `nativeDirectLanguage` and `nativeDirectRegion` set `hl` and `gl`.
- `nativeDirectCdnDomains` is a comma-separated allowlist of approved domains. Each entry includes subdomains at a DNS label boundary over HTTPS on port 443.
- Optional `nativeDirectClientNameHeader` and `nativeDirectClientVersionHeader` set the public `X-YouTube-Client-Name` and `X-YouTube-Client-Version` headers on the player request only. CDN requests omit them.
- `nativeDirectEnabled=true` and `audioResolverMode=NATIVE_DIRECT` must both be set. Ordinary builds keep the direct feature disabled. The server must also grant native extraction for the current account, session, and video.

Gradle properties and generated APK fields are public configuration. Keep cookies, tokens, API keys, and other credentials out of them. An upstream that requires private credentials needs a separately approved runtime authentication flow before it can be used. A player endpoint or client identity appearing in a reference project is not an authorization to use it.

Watch `adb logcat -s MuifyHybrid:I` for `AUDIO_RESOLVER_SELECTED`, `NATIVE_RESOLVER_FALLBACK`, `NATIVE_EXTRACTION_AUTHORIZED`, `NATIVE_RESOLVER_WON`, and the existing playback and handoff events.

## Existing configured metadata source

With neither resolver configured, Android uses v1 server-resolved playback. To use the existing metadata resolver, supply an HTTPS endpoint you operate or have explicit permission to use. Supplying the legacy endpoint alone still selects metadata mode for compatibility:

```sh
./gradlew :app:assembleBenchmark -Pmuify.audioResolverMode=NATIVE_METADATA -Pmuify.nativeAudioMetadataUrl=https://audio.example/lookup
```

The endpoint address is compiled into the APK. Keep credentials out of this property. Android contacts the endpoint only after Muify grants native extraction for the current video and session. Neither the metadata request nor the byte-range requests carry Muify cookies. The configured source is independent of the Muify preparation API.

The endpoint accepts `GET ?videoId=<id>` and returns an object containing the same `videoId` and an `audio` array of authorized audio-only representations. Each candidate supplies `formatId`, `container` (`m4a`), `codec` (`aac`), `mimeType` (`audio/mp4`), `url`, `contentLength` (integer bytes), and `expiresAtMs` (Unix milliseconds). Optional fields are `durationMs`, `bitrate`, `initializationRange`, `indexRange` (inclusive integer `start` and `end`), and `audioCharacteristics` (`codecIdentifier`, `sampleRateHz`, `channels`). URLs must use the configured HTTPS origin and support exact, credential-free HTTP ranges. Metadata needing credential headers, redirected requests, and ciphered URLs are ineligible.

The endpoint must identify the original representation Muify can independently resolve. The client checks canonical metadata and the existing SHA-256 manifest before transition. A matching format ID by itself has no evidentiary value. The default build contains no upstream endpoint, and Muify's grant neither supplies that endpoint nor grants access to otherwise restricted content.
