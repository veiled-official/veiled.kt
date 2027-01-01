# veiled.kt

[![CI](https://github.com/veiled-official/veiled.kt/actions/workflows/ci.yml/badge.svg)](https://github.com/veiled-official/veiled.kt/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Official **zero-dependency Kotlin 2.0 / JDK 21 SDK** for the [Veiled](https://veiled.lol) Bot API v10 and Raw Gateway v10.

Built exclusively on the Kotlin standard library and JDK 21 (`java.net.http.HttpClient`, `java.net.http.WebSocket`, `java.util.zip.Inflater`, `java.security.Signature("Ed25519")`). No Ktor, no Jackson, no Netty, no BouncyCastle required.

## Installation (Gradle Kotlin DSL)

The Maven Central coordinate is reserved for the registry release. Until it is published, download the JAR from the matching GitHub Release or build locally with `gradle publishToMavenLocal`.

```kotlin
dependencies {
    implementation("lol.veiled:veiled-kt:1.0.0")
}
```

## Quickstart

### REST API v10

```kotlin
import lol.veiled.kt.VeiledRestClient

VeiledRestClient(System.getenv("VEILED_BOT_TOKEN")).use { rest ->
    val me = rest.getCurrentUser()
    println("Logged in as ${me["username"]}")

    rest.createMessage("400001", "Hello from veiled.kt!")
}
```

### Raw Gateway v10 (`zlib-stream`)

```kotlin
import lol.veiled.kt.VeiledGatewayClient

val intents = (1 shl 0) or (1 shl 9) or (1 shl 15)
VeiledGatewayClient(System.getenv("VEILED_BOT_TOKEN"), intents).use { gw ->
    gw.onDispatch { event, data -> println("$event: $data") }
    gw.connect().join()
}
```

### Ed25519 Interaction Verification

```kotlin
import lol.veiled.kt.VeiledInteractionVerifier

val verifier = VeiledInteractionVerifier(publicKeyHex)
val valid = verifier.verify(signatureHeader, timestampHeader, rawRequestBody)
```

### Zero-Code-Change Kord Migration (`VeiledKordCompat`)

Rewrite outgoing Kord / Ktor HTTP & WebSocket URLs to Veiled in one line:

```kotlin
import lol.veiled.kt.compat.VeiledKordCompat

val rewritten = VeiledKordCompat.rewriteUrl("https://discord.com/api/v10/users/@me")
// -> https://api.veiled.lol/api/v10/users/@me
```

Constants exposed on `VeiledKordCompat`:
- `VeiledKordCompat.API_BASE` (`https://api.veiled.lol/api/v10`)
- `VeiledKordCompat.GATEWAY_URL` (`wss://gateway.veiled.lol/?v=10&encoding=json&compress=zlib-stream`)
- `VeiledKordCompat.CDN_BASE` (`https://cdn.veiled.lol`)

## Build & Test

```bash
gradle test check
```

Or with Docker (`gradle:8.10-jdk21`):

```bash
docker run --rm -v "$PWD:/src" -w /src gradle:8.10-jdk21 gradle test check
```

## License

MIT — see [LICENSE](LICENSE).

The optional `Deploy Guide` workflow runs only when the repository variable `GITHUB_PAGES_ENABLED` is set to `true`; enable GitHub Pages and that variable before expecting a Pages deployment.
