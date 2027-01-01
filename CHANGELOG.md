# Changelog

All notable changes to `veiled.kt` (`veiled-kt`) will be documented in this file.

## [1.0.0] - 2026-12-31

### Added
- **Zero-dependency Kotlin 2.3 (2.3.20) / JDK 21 SDK** (`lol.veiled.kt`) built on Kotlin stdlib and JDK 21 standard APIs (`java.net.http.HttpClient`, `java.net.http.WebSocket`, `java.util.zip.Inflater`, `java.security.Signature("Ed25519")`).
- `VeiledRestClient`: Full Veiled REST API v10 client (users/@me, data URI avatars, guilds, channels, messages CRUD + multipart uploads, polls, application commands + permissions v2, members + `guilds.join` + `flags` + bulk-ban + prune, soundboard CRUD + float volume + send, AutoMod CRUD, audit logs, stage instances, webhooks CRUD + execute, role-connections metadata, test entitlements), automatic `429 Retry-After` backoff, and URL-encoded `X-Audit-Log-Reason`.
- `VeiledGatewayClient`: Raw Gateway v10 WebSocket client (`?v=10&encoding=json&compress=zlib-stream`) with `zlib-stream` inflation, `HELLO`, `IDENTIFY`, `HEARTBEAT`/`HEARTBEAT_ACK`, `RESUME`, `REQUEST_GUILD_MEMBERS`, and `VOICE_STATE_UPDATE`.
- `VeiledInteractionVerifier`: Native JDK 21 Ed25519 verifier for `X-Signature-Ed25519` + `X-Signature-Timestamp` + raw request body.
- `compat.VeiledKordCompat`: Zero-code-change Kord / Ktor URL rewriter (`API_BASE`, `GATEWAY_URL`, `CDN_BASE`, `rewriteUrl`).
- `VeiledJson`: Minimal RFC 8259 JSON parser and serializer with zero external dependencies.
- Open-source Reference Bot (`examples/reference-bot/ReferenceBot.kt`).
- Automated JUnit 5 conformance test suite (`VeiledConformanceTest.kt`) with embedded `com.sun.net.httpserver.HttpServer` loopback server.
