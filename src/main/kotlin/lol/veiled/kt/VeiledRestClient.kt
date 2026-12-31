package lol.veiled.kt

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.UUID
import kotlin.math.ceil

public class VeiledRestClient @JvmOverloads constructor(
    private val token: String,
    baseUrl: String = DEFAULT_BASE_URL,
    maxRetries: Int = DEFAULT_MAX_RETRIES,
) : AutoCloseable {

    public val baseUrl: String = baseUrl.trimEnd('/')

    private val maxRetries: Int = maxRetries.coerceAtLeast(0)

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .apply {
            if (this@VeiledRestClient.baseUrl.startsWith("http://")) {
                version(HttpClient.Version.HTTP_1_1)
            }
        }
        .build()

    public fun getCurrentUser(): Map<String, Any?> =
        requestObject("GET", "/users/@me")

    public fun modifyCurrentUser(
        username: String? = null,
        avatarDataUri: String? = null,
    ): Map<String, Any?> {
        val body = LinkedHashMap<String, Any?>()
        if (username != null) body["username"] = username
        if (avatarDataUri != null) body["avatar"] = avatarDataUri
        return requestObject("PATCH", "/users/@me", body)
    }

    public fun getGuild(guildId: String): Map<String, Any?> =
        requestObject("GET", "/guilds/$guildId")

    public fun getChannel(channelId: String): Map<String, Any?> =
        requestObject("GET", "/channels/$channelId")

    public fun createMessage(channelId: String, content: String): Map<String, Any?> =
        createMessage(channelId, mapOf("content" to content))

    public fun createMessage(channelId: String, body: Map<String, Any?>): Map<String, Any?> =
        requestObject("POST", "/channels/$channelId/messages", body)

    public fun createMessageWithFile(
        channelId: String,
        payload: Map<String, Any?> = emptyMap(),
        fileName: String,
        contentType: String = "application/octet-stream",
        fileBytes: ByteArray,
    ): Map<String, Any?> {
        val boundary = "VeiledBoundary" + UUID.randomUUID().toString().replace("-", "")
        val out = ByteArrayOutputStream()
        val payloadJson = VeiledJson.stringify(payload)
        out.write("--$boundary\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write("Content-Disposition: form-data; name=\"payload_json\"\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write("Content-Type: application/json\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write(payloadJson.toByteArray(StandardCharsets.UTF_8))
        out.write("\r\n".toByteArray(StandardCharsets.UTF_8))

        out.write("--$boundary\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write(
            "Content-Disposition: form-data; name=\"files[0]\"; filename=\"$fileName\"\r\n"
                .toByteArray(StandardCharsets.UTF_8),
        )
        out.write("Content-Type: $contentType\r\n\r\n".toByteArray(StandardCharsets.UTF_8))
        out.write(fileBytes)
        out.write("\r\n--$boundary--\r\n".toByteArray(StandardCharsets.UTF_8))

        val res = sendRaw(
            method = "POST",
            path = "/channels/$channelId/messages",
            bodyBytes = out.toByteArray(),
            contentType = "multipart/form-data; boundary=$boundary",
            auditLogReason = null,
        )
        return asObject(res)
    }

    public fun editMessage(
        channelId: String,
        messageId: String,
        body: Map<String, Any?>,
    ): Map<String, Any?> =
        requestObject("PATCH", "/channels/$channelId/messages/$messageId", body)

    public fun deleteMessage(
        channelId: String,
        messageId: String,
        reason: String? = null,
    ) {
        request("DELETE", "/channels/$channelId/messages/$messageId", null, reason)
    }

    public fun createPoll(
        channelId: String,
        question: String,
        answers: List<String>,
        durationHours: Int = 24,
        allowMultiselect: Boolean = false,
    ): Map<String, Any?> {
        val answerObjects = answers.mapIndexed { index, text ->
            mapOf(
                "answer_id" to (index + 1),
                "poll_media" to mapOf("text" to text),
            )
        }
        val poll = mapOf(
            "question" to mapOf("text" to question),
            "answers" to answerObjects,
            "duration" to durationHours,
            "allow_multiselect" to allowMultiselect,
        )
        return createMessage(channelId, mapOf("poll" to poll))
    }

    public fun getPollAnswerVoters(
        channelId: String,
        messageId: String,
        answerId: Int,
    ): Map<String, Any?> =
        requestObject("GET", "/channels/$channelId/polls/$messageId/answers/$answerId")

    public fun expirePoll(channelId: String, messageId: String): Map<String, Any?> =
        requestObject("POST", "/channels/$channelId/polls/$messageId/expire", emptyMap<String, Any?>())

    public fun createGlobalCommand(
        applicationId: String,
        command: Map<String, Any?>,
    ): Map<String, Any?> =
        requestObject("POST", "/applications/$applicationId/commands", command)

    public fun bulkOverwriteGlobalCommands(
        applicationId: String,
        commands: List<Map<String, Any?>>,
    ): List<Any?> =
        requestArray("PUT", "/applications/$applicationId/commands", commands)

    public fun editApplicationCommandPermissions(
        applicationId: String,
        guildId: String,
        commandId: String,
        permissions: List<Map<String, Any?>>,
    ): Map<String, Any?> =
        requestObject(
            "PUT",
            "/applications/$applicationId/guilds/$guildId/commands/$commandId/permissions",
            mapOf("permissions" to permissions),
        )

    public fun addGuildMember(
        guildId: String,
        userId: String,
        accessToken: String,
        nick: String? = null,
        roles: List<String>? = null,
    ): Map<String, Any?> {
        val body = LinkedHashMap<String, Any?>()
        body["access_token"] = accessToken
        if (nick != null) body["nick"] = nick
        if (roles != null) body["roles"] = roles
        return requestObject("PUT", "/guilds/$guildId/members/$userId", body)
    }

    public fun modifyGuildMember(
        guildId: String,
        userId: String,
        body: Map<String, Any?>,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject("PATCH", "/guilds/$guildId/members/$userId", body, reason)

    public fun bulkGuildBan(
        guildId: String,
        userIds: List<String>,
        deleteMessageSeconds: Int = 0,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject(
            "POST",
            "/guilds/$guildId/bulk-ban",
            mapOf(
                "user_ids" to userIds,
                "delete_message_seconds" to deleteMessageSeconds,
            ),
            reason,
        )

    public fun getGuildPruneCount(guildId: String, days: Int = 7): Map<String, Any?> =
        requestObject("GET", "/guilds/$guildId/prune?days=$days")

    public fun beginGuildPrune(
        guildId: String,
        days: Int = 7,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject("POST", "/guilds/$guildId/prune", mapOf("days" to days), reason)

    public fun listDefaultSoundboardSounds(): List<Any?> =
        requestArray("GET", "/soundboard-default-sounds")

    public fun listGuildSoundboardSounds(guildId: String): Map<String, Any?> =
        requestObject("GET", "/guilds/$guildId/soundboard-sounds")

    public fun createGuildSoundboardSound(
        guildId: String,
        name: String,
        soundDataUri: String,
        volume: Double = 1.0,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject(
            "POST",
            "/guilds/$guildId/soundboard-sounds",
            mapOf(
                "name" to name,
                "sound" to soundDataUri,
                "volume" to volume,
            ),
            reason,
        )

    public fun modifyGuildSoundboardSound(
        guildId: String,
        soundId: String,
        body: Map<String, Any?>,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject("PATCH", "/guilds/$guildId/soundboard-sounds/$soundId", body, reason)

    public fun deleteGuildSoundboardSound(
        guildId: String,
        soundId: String,
        reason: String? = null,
    ) {
        request("DELETE", "/guilds/$guildId/soundboard-sounds/$soundId", null, reason)
    }

    public fun sendSoundboardSound(
        channelId: String,
        soundId: String,
        sourceGuildId: String? = null,
    ) {
        val body = LinkedHashMap<String, Any?>()
        body["sound_id"] = soundId
        if (sourceGuildId != null) body["source_guild_id"] = sourceGuildId
        request("POST", "/channels/$channelId/send-soundboard-sound", body, null)
    }

    public fun listAutoModerationRules(guildId: String): List<Any?> =
        requestArray("GET", "/guilds/$guildId/auto-moderation/rules")

    public fun createAutoModerationRule(
        guildId: String,
        body: Map<String, Any?>,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject("POST", "/guilds/$guildId/auto-moderation/rules", body, reason)

    public fun modifyAutoModerationRule(
        guildId: String,
        ruleId: String,
        body: Map<String, Any?>,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject("PATCH", "/guilds/$guildId/auto-moderation/rules/$ruleId", body, reason)

    public fun deleteAutoModerationRule(
        guildId: String,
        ruleId: String,
        reason: String? = null,
    ) {
        request("DELETE", "/guilds/$guildId/auto-moderation/rules/$ruleId", null, reason)
    }

    public fun getGuildAuditLog(guildId: String): Map<String, Any?> =
        requestObject("GET", "/guilds/$guildId/audit-logs")

    public fun createStageInstance(
        channelId: String,
        topic: String,
        privacyLevel: Int = 2,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject(
            "POST",
            "/stage-instances",
            mapOf(
                "channel_id" to channelId,
                "topic" to topic,
                "privacy_level" to privacyLevel,
            ),
            reason,
        )

    public fun getStageInstance(channelId: String): Map<String, Any?> =
        requestObject("GET", "/stage-instances/$channelId")

    public fun modifyStageInstance(
        channelId: String,
        topic: String? = null,
        privacyLevel: Int? = null,
        reason: String? = null,
    ): Map<String, Any?> {
        val body = LinkedHashMap<String, Any?>()
        if (topic != null) body["topic"] = topic
        if (privacyLevel != null) body["privacy_level"] = privacyLevel
        return requestObject("PATCH", "/stage-instances/$channelId", body, reason)
    }

    public fun deleteStageInstance(channelId: String, reason: String? = null) {
        request("DELETE", "/stage-instances/$channelId", null, reason)
    }

    public fun createWebhook(
        channelId: String,
        name: String,
        avatarDataUri: String? = null,
        reason: String? = null,
    ): Map<String, Any?> {
        val body = LinkedHashMap<String, Any?>()
        body["name"] = name
        if (avatarDataUri != null) body["avatar"] = avatarDataUri
        return requestObject("POST", "/channels/$channelId/webhooks", body, reason)
    }

    public fun getWebhook(webhookId: String): Map<String, Any?> =
        requestObject("GET", "/webhooks/$webhookId")

    public fun modifyWebhook(
        webhookId: String,
        body: Map<String, Any?>,
        reason: String? = null,
    ): Map<String, Any?> =
        requestObject("PATCH", "/webhooks/$webhookId", body, reason)

    public fun deleteWebhook(webhookId: String, reason: String? = null) {
        request("DELETE", "/webhooks/$webhookId", null, reason)
    }

    public fun executeWebhook(
        webhookId: String,
        webhookToken: String,
        body: Map<String, Any?>,
    ): Map<String, Any?> =
        requestObject("POST", "/webhooks/$webhookId/$webhookToken", body)

    public fun updateApplicationRoleConnectionMetadata(
        applicationId: String,
        records: List<Map<String, Any?>>,
    ): List<Any?> =
        requestArray("PUT", "/applications/$applicationId/role-connections/metadata", records)

    public fun createTestEntitlement(
        applicationId: String,
        skuId: String,
        ownerId: String,
        ownerType: Int,
    ): Map<String, Any?> =
        requestObject(
            "POST",
            "/applications/$applicationId/entitlements",
            mapOf(
                "sku_id" to skuId,
                "owner_id" to ownerId,
                "owner_type" to ownerType,
            ),
        )

    public fun deleteTestEntitlement(applicationId: String, entitlementId: String) {
        request("DELETE", "/applications/$applicationId/entitlements/$entitlementId")
    }

    public fun request(
        method: String,
        path: String,
        jsonBody: Any? = null,
        auditLogReason: String? = null,
    ): Any? {
        val bodyBytes = jsonBody?.let { VeiledJson.stringify(it).toByteArray(StandardCharsets.UTF_8) }
        val contentType = if (bodyBytes != null) "application/json" else null
        return sendRaw(method, path, bodyBytes, contentType, auditLogReason)
    }

    public fun requestObject(
        method: String,
        path: String,
        jsonBody: Any? = null,
        auditLogReason: String? = null,
    ): Map<String, Any?> = asObject(request(method, path, jsonBody, auditLogReason))

    public fun requestArray(
        method: String,
        path: String,
        jsonBody: Any? = null,
        auditLogReason: String? = null,
    ): List<Any?> = asArray(request(method, path, jsonBody, auditLogReason))

    private fun sendRaw(
        method: String,
        path: String,
        bodyBytes: ByteArray?,
        contentType: String?,
        auditLogReason: String?,
    ): Any? {
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        val uri = URI.create(baseUrl + normalizedPath)

        for (attempt in 0..maxRetries) {
            val reqBuilder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bot $token")
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")

            if (contentType != null) {
                reqBuilder.header("Content-Type", contentType)
            }
            if (!auditLogReason.isNullOrBlank()) {
                val encoded = URLEncoder.encode(auditLogReason, StandardCharsets.UTF_8).replace("+", "%20")
                reqBuilder.header("X-Audit-Log-Reason", encoded)
            }

            val publisher = if (bodyBytes == null) {
                HttpRequest.BodyPublishers.noBody()
            } else {
                HttpRequest.BodyPublishers.ofByteArray(bodyBytes)
            }
            reqBuilder.method(method, publisher)

            val response = try {
                httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("HTTP request interrupted: $method $path", e)
            } catch (e: IOException) {
                throw IllegalStateException("HTTP request failed: $method $path", e)
            }

            val status = response.statusCode()
            val respBody = response.body() ?: ""

            if (status == 429 && attempt < maxRetries) {
                val retryAfterSec = extractRetryAfterSeconds(response, respBody)
                val sleepMs = ceil(retryAfterSec * 1000.0).toLong().coerceAtLeast(10L)
                try {
                    Thread.sleep(sleepMs)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IllegalStateException("Rate-limit backoff interrupted", e)
                }
                continue
            }

            if (status == 204 || (status in 200..299 && respBody.isBlank())) {
                return null
            }

            if (status in 200..299) {
                return VeiledJson.parse(respBody)
            }

            var errorCode = 0
            var errorMessage = respBody.ifBlank { "HTTP $status" }
            if (respBody.isNotBlank()) {
                try {
                    val parsed = VeiledJson.parse(respBody)
                    if (parsed is Map<*, *>) {
                        (parsed["message"] as? String)?.let { errorMessage = it }
                        (parsed["code"] as? Number)?.let { errorCode = it.toInt() }
                    }
                } catch (_: RuntimeException) {
                }
            }
            throw VeiledApiException(status, errorCode, errorMessage, respBody)
        }

        throw VeiledApiException(429, 0, "Exhausted rate-limit retries for $method $path", "")
    }

    override fun close() {
        httpClient.close()
    }

    public companion object {
        public const val DEFAULT_BASE_URL: String = "https://api.veiled.lol/api/v10"

        private const val USER_AGENT: String = "VeiledKotlin/1.0.0 (+https://veiled.lol)"
        private const val DEFAULT_MAX_RETRIES: Int = 5

        private fun extractRetryAfterSeconds(response: HttpResponse<String>, respBody: String): Double {
            val headerVal = response.headers().firstValue("retry-after")
            if (headerVal.isPresent) {
                headerVal.get().trim().toDoubleOrNull()?.let { return it }
            }
            if (respBody.isNotBlank()) {
                try {
                    val parsed = VeiledJson.parse(respBody)
                    if (parsed is Map<*, *>) {
                        (parsed["retry_after"] as? Number)?.let { return it.toDouble() }
                    }
                } catch (_: RuntimeException) {
                }
            }
            return 0.25
        }

        @Suppress("UNCHECKED_CAST")
        private fun asObject(value: Any?): Map<String, Any?> = when (value) {
            null -> emptyMap()
            is Map<*, *> -> value as Map<String, Any?>
            else -> throw IllegalStateException(
                "Expected JSON object response, got: ${value::class.simpleName}",
            )
        }

        private fun asArray(value: Any?): List<Any?> = when (value) {
            null -> emptyList()
            is List<*> -> value
            else -> throw IllegalStateException(
                "Expected JSON array response, got: ${value::class.simpleName}",
            )
        }
    }
}
