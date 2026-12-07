# Android playback experiments

## Regular app race

Build with `./gradlew :app:assembleDebug`. The APK is at
`app/build/outputs/apk/debug/app-debug.apk`.

When a catalog selection starts a race, Android checks its offline files and complete
playback cache and sends the authenticated Muify preparation request. Partial cache
entries are excluded because the current cache metadata cannot verify an identical
representation for continuation. NewPipe starts lookup, the byte-range check, and
buffering independently of the Muify preparation response. It can compete even
when Muify does not return a session or track ID.

Media3 preloads two seconds of playable audio per candidate, or until the end of
a short track. The session player receives the winning preloaded source before
the losing candidates are released. A NewPipe winner continues using its
direct source and reports failures in the terminal so the user can retry. A
server-selected hybrid stream can switch to verified original bytes as part of
its existing session. A later permanent conversion does not replace a winner.

The full player terminal logs candidate progress for the current attempt.

## Phone Only comparison

This separate package is `com.example.muify.phoneonly`. Its launcher uses
`DirectPlayerAudioExtractor` and a range-checked progressive source without starting
Muify’s login screen, playback service, or preparation API. Supply approved public
upstream configuration to build an APK that can resolve audio:

```sh
./gradlew :app:assemblePhoneOnly \
  -Pmuify.nativeDirectEndpoint="${APPROVED_PLAYER_ENDPOINT:?}" \
  -Pmuify.nativeDirectClientName="${APPROVED_CLIENT_NAME:?}" \
  -Pmuify.nativeDirectClientVersion="${APPROVED_CLIENT_VERSION:?}" \
  -Pmuify.nativeDirectCdnDomains="${APPROVED_CDN_DOMAINS:?}"
```

The output is `app/build/outputs/apk/phoneOnly/app-phoneOnly.apk`. The endpoint must
be HTTPS and have no query, fragment, or embedded credentials. The CDN property is
a comma-separated domain allowlist. Keep API keys, tokens, and cookies out of the
Gradle properties and APK. The experiment reports missing configuration if these
values are absent.
