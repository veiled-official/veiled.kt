package lol.veiled.kt

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import lol.veiled.kt.compat.VeiledKordCompat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.Deflater
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VeiledConformanceTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val rateLimitAttempts = AtomicInteger(0)
    private val lastAuditReasonHeader = AtomicReference<String?>(null)
    private val lastMultipartBody = AtomicReference<String?>(null)
    private val lastSoundVolume = AtomicReference<Double?>(null)

    @BeforeAll
    fun startLoopbackServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        baseUrl = "http://127.0.0.1:$port/api/v10"

        server.createContext("/api/v10/") { exchange ->
            try {
                handleApiRequest(exchange)
            } catch (e: Exception) {
                sendJson(exchange, 500, mapOf("message" to (e.message ?: "internal error")))
            }
        }
        server.start()
    }

    @AfterAll
    fun stopLoopbackServer() {
        server.stop(0)
    }

    private fun handleApiRequest(exchange: HttpExchange) {
        val method = exchange.requestMethod
        val path = exchange.requestURI.rawPath.removePrefix("/api/v10")
        val query = exchange.requestURI.rawQuery
        val auth = exchange.requestHeaders.getFirst("Authorization")
        if (auth != "Bot test-token") {
            sendJson(exchange, 401, mapOf("code" to 0, "message" to "401: Unauthorized"))
            return
        }

        exchange.requestHeaders.getFirst("X-Audit-Log-Reason")?.let {
            lastAuditReasonHeader.set(it)
        }

        val rawBody = exchange.requestBody.readAllBytes()
        val bodyText = String(rawBody, StandardCharsets.UTF_8)
        val contentType = exchange.requestHeaders.getFirst("Content-Type") ?: ""

        if (path.contains("99999999999999999999999999999")) {
            sendJson(
                exchange,
                400,
                mapOf(
                    "code" to 50035,
                    "message" to "Invalid Form Body: snowflake exceeds uint64 range",
                ),
            )
            return
        }

        if (method == "GET" && path == "/rate-limit-test") {
            val attempt = rateLimitAttempts.incrementAndGet()
            if (attempt == 1) {
                exchange.responseHeaders.add("Retry-After", "0.05")
                sendJson(
                    exchange,
                    429,
                    mapOf("message" to "You are being rate limited.", "retry_after" to 0.05),
                )
                return
            }
            sendJson(exchange, 200, mapOf("ok" to true, "attempt" to attempt))
            return
        }

        when {
            method == "GET" && path == "/users/@me" ->
                sendJson(exchange, 200, mapOf("id" to "100001", "username" to "veiled-kt-bot", "bot" to true))

            method == "PATCH" && path == "/users/@me" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(
                    exchange,
                    200,
                    mapOf("id" to "100001", "username" to req["username"], "avatar" to "a_hashed_avatar"),
                )
            }

            method == "GET" && path == "/guilds/200001" ->
                sendJson(exchange, 200, mapOf("id" to "200001", "name" to "Veiled Kotlin Guild"))

            method == "GET" && path == "/channels/300001" ->
                sendJson(exchange, 200, mapOf("id" to "300001", "type" to 0, "name" to "general"))

            method == "POST" && path == "/channels/300001/messages" -> {
                if (contentType.startsWith("multipart/form-data")) {
                    lastMultipartBody.set(bodyText)
                    sendJson(
                        exchange,
                        200,
                        mapOf("id" to "400002", "channel_id" to "300001", "attachments" to listOf(mapOf("filename" to "hello.txt"))),
                    )
                } else {
                    val req = VeiledJson.parseObject(bodyText)
                    val response = LinkedHashMap<String, Any?>()
                    response["id"] = "400001"
                    response["channel_id"] = "300001"
                    if (req.containsKey("content")) response["content"] = req["content"]
                    if (req.containsKey("poll")) response["poll"] = req["poll"]
                    sendJson(exchange, 200, response)
                }
            }

            method == "PATCH" && path == "/channels/300001/messages/400001" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "400001", "content" to req["content"]))
            }

            method == "DELETE" && path == "/channels/300001/messages/400001" ->
                sendNoContent(exchange)

            method == "GET" && path == "/channels/300001/polls/400001/answers/1" ->
                sendJson(exchange, 200, mapOf("users" to listOf(mapOf("id" to "100002", "username" to "voter"))))

            method == "POST" && path == "/channels/300001/polls/400001/expire" ->
                sendJson(exchange, 200, mapOf("id" to "400001", "poll" to mapOf("results" to mapOf("is_finalized" to true))))

            method == "POST" && path == "/applications/500001/commands" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "510001", "name" to req["name"]))
            }

            method == "PUT" && path == "/applications/500001/commands" -> {
                val req = VeiledJson.parseArray(bodyText)
                sendJson(exchange, 200, req)
            }

            method == "PUT" && path == "/applications/500001/guilds/200001/commands/510001/permissions" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "510001", "permissions" to req["permissions"]))
            }

            method == "PUT" && path == "/guilds/200001/members/600001" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 201, mapOf("nick" to req["nick"], "roles" to req["roles"]))
            }

            method == "PATCH" && path == "/guilds/200001/members/600001" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("nick" to req["nick"], "flags" to req["flags"]))
            }

            method == "POST" && path == "/guilds/200001/bulk-ban" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("banned_users" to req["user_ids"], "failed_users" to emptyList<Any>()))
            }

            method == "GET" && path == "/guilds/200001/prune" ->
                sendJson(exchange, 200, mapOf("pruned" to 3, "query" to query))

            method == "POST" && path == "/guilds/200001/prune" ->
                sendJson(exchange, 200, mapOf("pruned" to 3))

            method == "GET" && path == "/soundboard-default-sounds" ->
                sendJson(exchange, 200, listOf(mapOf("sound_id" to "1", "name" to "quack", "volume" to 1.0)))

            method == "GET" && path == "/guilds/200001/soundboard-sounds" ->
                sendJson(exchange, 200, mapOf("items" to listOf(mapOf("sound_id" to "700001", "name" to "airhorn", "volume" to 0.75))))

            method == "POST" && path == "/guilds/200001/soundboard-sounds" -> {
                val req = VeiledJson.parseObject(bodyText)
                val volume = (req["volume"] as? Number)?.toDouble()
                lastSoundVolume.set(volume)
                sendJson(exchange, 200, mapOf("sound_id" to "700001", "name" to req["name"], "volume" to volume))
            }

            method == "PATCH" && path == "/guilds/200001/soundboard-sounds/700001" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("sound_id" to "700001", "volume" to req["volume"]))
            }

            method == "DELETE" && path == "/guilds/200001/soundboard-sounds/700001" ->
                sendNoContent(exchange)

            method == "POST" && path == "/channels/300001/send-soundboard-sound" ->
                sendNoContent(exchange)

            method == "GET" && path == "/guilds/200001/auto-moderation/rules" ->
                sendJson(exchange, 200, listOf(mapOf("id" to "800001", "name" to "No Spam")))

            method == "POST" && path == "/guilds/200001/auto-moderation/rules" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "800001", "name" to req["name"]))
            }

            method == "PATCH" && path == "/guilds/200001/auto-moderation/rules/800001" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "800001", "enabled" to req["enabled"]))
            }

            method == "DELETE" && path == "/guilds/200001/auto-moderation/rules/800001" ->
                sendNoContent(exchange)

            method == "GET" && path == "/guilds/200001/audit-logs" ->
                sendJson(exchange, 200, mapOf("audit_log_entries" to listOf(mapOf("id" to "900001"))))

            method == "POST" && path == "/stage-instances" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("channel_id" to req["channel_id"], "topic" to req["topic"]))
            }

            method == "GET" && path == "/stage-instances/300002" ->
                sendJson(exchange, 200, mapOf("channel_id" to "300002", "topic" to "Town Hall"))

            method == "PATCH" && path == "/stage-instances/300002" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("channel_id" to "300002", "topic" to req["topic"]))
            }

            method == "DELETE" && path == "/stage-instances/300002" ->
                sendNoContent(exchange)

            method == "POST" && path == "/channels/300001/webhooks" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "950001", "token" to "wh-tok", "name" to req["name"]))
            }

            method == "GET" && path == "/webhooks/950001" ->
                sendJson(exchange, 200, mapOf("id" to "950001", "name" to "Alerts"))

            method == "PATCH" && path == "/webhooks/950001" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "950001", "name" to req["name"]))
            }

            method == "POST" && path == "/webhooks/950001/wh-tok" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "400099", "content" to req["content"]))
            }

            method == "DELETE" && path == "/webhooks/950001" ->
                sendNoContent(exchange)

            method == "PUT" && path == "/applications/500001/role-connections/metadata" -> {
                val req = VeiledJson.parseArray(bodyText)
                sendJson(exchange, 200, req)
            }

            method == "POST" && path == "/applications/500001/entitlements" -> {
                val req = VeiledJson.parseObject(bodyText)
                sendJson(exchange, 200, mapOf("id" to "990001", "sku_id" to req["sku_id"]))
            }

            method == "DELETE" && path == "/applications/500001/entitlements/990001" ->
                sendNoContent(exchange)

            else ->
                sendJson(exchange, 404, mapOf("message" to "Not Found: $method $path"))
        }
    }

    private fun sendJson(exchange: HttpExchange, status: Int, payload: Any?) {
        val bytes = VeiledJson.stringify(payload).toByteArray(StandardCharsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun sendNoContent(exchange: HttpExchange) {
        exchange.sendResponseHeaders(204, -1L)
        exchange.close()
    }

    @Test
    fun `REST v10 full endpoint coverage over loopback HttpServer`() {
        VeiledRestClient(token = "test-token", baseUrl = baseUrl).use { rest ->
            val me = rest.getCurrentUser()
            assertEquals("veiled-kt-bot", me["username"])
            val updatedMe = rest.modifyCurrentUser(
                username = "veiled-kt-renamed",
                avatarDataUri = "data:image/png;base64,iVBORw0KGgo=",
            )
            assertEquals("veiled-kt-renamed", updatedMe["username"])

            assertEquals("Veiled Kotlin Guild", rest.getGuild("200001")["name"])
            assertEquals("general", rest.getChannel("300001")["name"])

            val msg = rest.createMessage("300001", "Hello Kotlin 2.0!")
            assertEquals("400001", msg["id"])
            val uploaded = rest.createMessageWithFile(
                channelId = "300001",
                payload = mapOf("content" to "See attachment"),
                fileName = "hello.txt",
                contentType = "text/plain",
                fileBytes = "hello veiled".toByteArray(StandardCharsets.UTF_8),
            )
            assertEquals("400002", uploaded["id"])
            assertTrue(lastMultipartBody.get()?.contains("hello veiled") == true)

            val edited = rest.editMessage("300001", "400001", mapOf("content" to "Edited!"))
            assertEquals("Edited!", edited["content"])

            rest.deleteMessage("300001", "400001", reason = "Cleanup spam & noise")
            assertEquals("Cleanup%20spam%20%26%20noise", lastAuditReasonHeader.get())

            val pollMsg = rest.createPoll("300001", "Kotlin or Java?", listOf("Kotlin", "Java"), 24, false)
            assertNotNull(pollMsg["poll"])
            val voters = rest.getPollAnswerVoters("300001", "400001", 1)
            assertNotNull(voters["users"])
            val expired = rest.expirePoll("300001", "400001")
            assertNotNull(expired["poll"])

            val cmd = rest.createGlobalCommand("500001", mapOf("name" to "ping", "description" to "Ping!"))
            assertEquals("ping", cmd["name"])
            val overwritten = rest.bulkOverwriteGlobalCommands("500001", listOf(mapOf("name" to "ping")))
            assertEquals(1, overwritten.size)
            val perms = rest.editApplicationCommandPermissions(
                "500001",
                "200001",
                "510001",
                listOf(mapOf("id" to "200001", "type" to 1, "permission" to true)),
            )
            assertEquals("510001", perms["id"])

            val joined = rest.addGuildMember("200001", "600001", "oauth2-token", nick = "Newbie", roles = listOf("777"))
            assertEquals("Newbie", joined["nick"])
            val modified = rest.modifyGuildMember("200001", "600001", mapOf("nick" to "Mod", "flags" to 4), "Role sync")
            assertEquals(4L, modified["flags"])
            val banned = rest.bulkGuildBan("200001", listOf("600001", "600002"), 3600, "Raid cleanup")
            assertNotNull(banned["banned_users"])
            assertEquals(3L, rest.getGuildPruneCount("200001", 7)["pruned"])
            assertEquals(3L, rest.beginGuildPrune("200001", 7, "Monthly prune")["pruned"])

            assertEquals(1, rest.listDefaultSoundboardSounds().size)
            assertNotNull(rest.listGuildSoundboardSounds("200001")["items"])
            val sound = rest.createGuildSoundboardSound("200001", "airhorn", "data:audio/ogg;base64,T2dnUw==", 0.75, "Fun")
            assertEquals(0.75, lastSoundVolume.get())
            assertEquals(0.75, sound["volume"])
            val modSound = rest.modifyGuildSoundboardSound("200001", "700001", mapOf("volume" to 0.5), "Quieter")
            assertEquals(0.5, modSound["volume"])
            rest.sendSoundboardSound("300001", "700001", "200001")
            rest.deleteGuildSoundboardSound("200001", "700001", "Cleanup")

            assertEquals(1, rest.listAutoModerationRules("200001").size)
            assertEquals("No Spam", rest.createAutoModerationRule("200001", mapOf("name" to "No Spam"))["name"])
            assertEquals(false, rest.modifyAutoModerationRule("200001", "800001", mapOf("enabled" to false))["enabled"])
            rest.deleteAutoModerationRule("200001", "800001")

            assertNotNull(rest.getGuildAuditLog("200001")["audit_log_entries"])

            assertEquals("Town Hall", rest.createStageInstance("300002", "Town Hall", 2)["topic"])
            assertEquals("Town Hall", rest.getStageInstance("300002")["topic"])
            assertEquals("Q&A", rest.modifyStageInstance("300002", topic = "Q&A")["topic"])
            rest.deleteStageInstance("300002")

            val wh = rest.createWebhook("300001", "Alerts")
            assertEquals("950001", wh["id"])
            assertEquals("Alerts", rest.getWebhook("950001")["name"])
            assertEquals("Alerts v2", rest.modifyWebhook("950001", mapOf("name" to "Alerts v2"))["name"])
            assertEquals("Deploy ok", rest.executeWebhook("950001", "wh-tok", mapOf("content" to "Deploy ok"))["content"])
            rest.deleteWebhook("950001")

            val metadata = rest.updateApplicationRoleConnectionMetadata(
                "500001",
                listOf(mapOf("type" to 2, "key" to "rank", "name" to "Rank", "description" to "Player rank")),
            )
            assertEquals(1, metadata.size)
            val ent = rest.createTestEntitlement("500001", "sku-1", "200001", 1)
            assertEquals("990001", ent["id"])
            rest.deleteTestEntitlement("500001", "990001")
        }
    }

    @Test
    fun `automatic 429 Retry-After backoff succeeds on retry`() {
        rateLimitAttempts.set(0)
        VeiledRestClient(token = "test-token", baseUrl = baseUrl).use { rest ->
            val res = rest.requestObject("GET", "/rate-limit-test")
            assertEquals(true, res["ok"])
            assertEquals(2L, res["attempt"])
            assertEquals(2, rateLimitAttempts.get())
        }
    }

    @Test
    fun `oversized snowflake ID returns HTTP 400 VeiledApiException`() {
        VeiledRestClient(token = "test-token", baseUrl = baseUrl).use { rest ->
            val ex = assertFailsWith<VeiledApiException> {
                rest.getChannel("99999999999999999999999999999")
            }
            assertEquals(400, ex.statusCode)
            assertEquals(50035, ex.errorCode)
            assertTrue(ex.errorMessage.contains("snowflake", ignoreCase = true))
        }
    }

    @Test
    fun `native JDK 21 Ed25519 sign and verify`() {
        val kpg = KeyPairGenerator.getInstance("Ed25519")
        val kp = kpg.generateKeyPair()
        val rawPubKeyHex = VeiledInteractionVerifier.encodeHex(
            VeiledInteractionVerifier.extractRawPublicKey(kp.public),
        )

        val timestamp = "1735689600"
        val body = """{"type":1,"id":"12345"}"""

        val signer = Signature.getInstance("Ed25519")
        signer.initSign(kp.private)
        signer.update(timestamp.toByteArray(StandardCharsets.UTF_8))
        signer.update(body.toByteArray(StandardCharsets.UTF_8))
        val sigHex = VeiledInteractionVerifier.encodeHex(signer.sign())

        val verifier = VeiledInteractionVerifier(rawPubKeyHex)
        assertTrue(verifier.verify(sigHex, timestamp, body))
        assertFalse(verifier.verify(sigHex, timestamp, """{"type":2,"id":"12345"}"""))
        assertFalse(verifier.verify(sigHex, "1735689601", body))
        assertFalse(verifier.verify("not-valid-hex", timestamp, body))
        assertFalse(verifier.verify(null, timestamp, body))
    }

    @Test
    fun `zlib-stream multi-frame and fragmented inflation`() {
        val deflater = Deflater()
        ZlibStreamDecompressor().use { decompressor ->
            fun compressSyncFlush(payload: String): ByteArray {
                val input = payload.toByteArray(StandardCharsets.UTF_8)
                deflater.setInput(input)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(1024)
                while (true) {
                    val n = deflater.deflate(buf, 0, buf.size, Deflater.SYNC_FLUSH)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                return out.toByteArray()
            }

            val helloJson = """{"op":10,"d":{"heartbeat_interval":41250}}"""
            val frame1 = compressSyncFlush(helloJson)
            assertTrue(ZlibStreamDecompressor.hasSyncFlushSuffix(frame1))
            assertEquals(helloJson, decompressor.push(frame1))

            val readyJson = """{"op":0,"t":"READY","s":1,"d":{"session_id":"sess-kt-1"}}"""
            val frame2 = compressSyncFlush(readyJson)
            val splitAt = frame2.size / 2
            assertNull(decompressor.push(frame2.copyOfRange(0, splitAt)))
            assertEquals(readyJson, decompressor.push(frame2.copyOfRange(splitAt, frame2.size)))
        }
        deflater.end()
    }

    @Test
    fun `VeiledKordCompat rewrites Discord REST, Gateway, and CDN URLs`() {
        assertEquals("https://api.veiled.lol/api/v10", VeiledKordCompat.API_BASE)
        assertEquals(
            "wss://gateway.veiled.lol/?v=10&encoding=json&compress=zlib-stream",
            VeiledKordCompat.GATEWAY_URL,
        )
        assertEquals("https://cdn.veiled.lol", VeiledKordCompat.CDN_BASE)

        assertEquals(
            "https://api.veiled.lol/api/v10/users/@me",
            VeiledKordCompat.rewriteUrl("https://discord.com/api/v10/users/@me"),
        )
        assertEquals(
            "https://api.veiled.lol/api/v10/channels/123/messages",
            VeiledKordCompat.rewriteUrl("https://canary.discord.com/api/v9/channels/123/messages"),
        )
        assertEquals(
            "https://api.veiled.lol/api/v10/guilds/42",
            VeiledKordCompat.rewriteUrl("https://discordapp.com/api/v10/guilds/42"),
        )
        assertEquals(
            "wss://gateway.veiled.lol/?v=10&encoding=json&compress=zlib-stream",
            VeiledKordCompat.rewriteUrl("wss://gateway.discord.gg/?v=10&encoding=json&compress=zlib-stream"),
        )
        assertEquals(
            "wss://gateway.veiled.lol/?v=10&encoding=json",
            VeiledKordCompat.rewriteUrl("wss://gateway-us-east1-b.discord.gg/?v=10&encoding=json"),
        )
        assertEquals(
            "ws://127.0.0.1:4915/?v=10&encoding=json",
            VeiledKordCompat.rewriteUrl(
                "wss://gateway-us-east1-c.discord.gg/?v=10&encoding=json",
                gatewayBase = "ws://127.0.0.1:4915",
            ),
        )
        assertEquals(
            "https://cdn.veiled.lol/avatars/100/hash.png",
            VeiledKordCompat.rewriteUrl("https://cdn.discordapp.com/avatars/100/hash.png"),
        )
        assertEquals(
            "https://example.com/unchanged",
            VeiledKordCompat.rewriteUrl("https://example.com/unchanged"),
        )
    }
    @Test
    fun `gateway restores validated session before connection`() {
        VeiledGatewayClient("test-token", 1).use { gateway ->
            gateway.restoreSession("session", 42)
            assertEquals("session", gateway.sessionId)
            assertEquals(42L, gateway.sequence)
            org.junit.jupiter.api.assertThrows<IllegalArgumentException> { gateway.restoreSession("", -1) }
        }
    }

    @Test
    fun `live loopback WebSocket Gateway handshake HELLO IDENTIFY READY HEARTBEAT ACK zlib-stream and clean close`() {
        val wsGuid = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val receivedPayloads = CopyOnWriteArrayList<Map<String, Any?>>()
        val receivedCloseCode = AtomicInteger(-1)
        val serverDone = CountDownLatch(1)

        fun writeWsFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
            out.write(0x80 or (opcode and 0x0F))
            val len = payload.size
            when {
                len <= 125 -> out.write(len)
                len <= 65535 -> {
                    out.write(126)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(127)
                    val l = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        out.write(((l ushr shift) and 0xFFL).toInt())
                    }
                }
            }
            out.write(payload)
            out.flush()
        }

        fun sendZlibJson(out: OutputStream, deflater: Deflater, json: String) {
            deflater.setInput(json.toByteArray(StandardCharsets.UTF_8))
            val compressed = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            while (true) {
                val n = deflater.deflate(buf, 0, buf.size, Deflater.SYNC_FLUSH)
                if (n <= 0) break
                compressed.write(buf, 0, n)
            }
            writeWsFrame(out, 0x2, compressed.toByteArray())
        }

        fun readWsFrame(input: DataInputStream): Pair<Int, ByteArray> {
            val b1 = input.readUnsignedByte()
            val b2 = input.readUnsignedByte()
            val opcode = b1 and 0x0F
            val masked = (b2 and 0x80) != 0
            val len = when (val rawLen = b2 and 0x7F) {
                126 -> input.readUnsignedShort()
                127 -> input.readLong().toInt()
                else -> rawLen
            }
            val mask = if (masked) ByteArray(4).also { input.readFully(it) } else null
            val payload = ByteArray(len)
            if (len > 0) {
                input.readFully(payload)
            }
            if (mask != null) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                }
            }
            return Pair(opcode, payload)
        }

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { serverSocket ->
            val port = serverSocket.localPort
            val serverThread = Thread {
                val deflater = Deflater()
                try {
                    serverSocket.soTimeout = 5_000
                    serverSocket.accept().use { socket ->
                        socket.soTimeout = 5_000
                        val input = DataInputStream(socket.getInputStream())
                        val out = socket.getOutputStream()

                        val headerBuf = ByteArrayOutputStream()
                        var wsKey: String? = null
                        while (true) {
                            val b = input.read()
                            if (b == -1) break
                            headerBuf.write(b)
                            val str = headerBuf.toString(StandardCharsets.ISO_8859_1)
                            if (str.endsWith("\r\n\r\n")) {
                                for (line in str.split("\r\n")) {
                                    if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                                        wsKey = line.substringAfter(":").trim()
                                    }
                                }
                                break
                            }
                        }

                        val key = requireNotNull(wsKey) { "Missing Sec-WebSocket-Key header" }
                        val sha1 = MessageDigest.getInstance("SHA-1")
                            .digest((key + wsGuid).toByteArray(StandardCharsets.UTF_8))
                        val accept = Base64.getEncoder().encodeToString(sha1)
                        val upgrade = "HTTP/1.1 101 Switching Protocols\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: $accept\r\n\r\n"
                        out.write(upgrade.toByteArray(StandardCharsets.ISO_8859_1))
                        out.flush()

                        sendZlibJson(out, deflater, """{"op":10,"d":{"heartbeat_interval":45000}}""")

                        val (identOp, identBytes) = readWsFrame(input)
                        if (identOp == 0x1) {
                            receivedPayloads.add(VeiledJson.parseObject(String(identBytes, StandardCharsets.UTF_8)))
                        }

                        sendZlibJson(
                            out,
                            deflater,
                            """{"op":0,"s":1,"t":"READY","d":{"v":10,"session_id":"sess-kt-live-1","resume_gateway_url":"wss://gateway.veiled.lol"}}""",
                        )

                        val (hbOp, hbBytes) = readWsFrame(input)
                        if (hbOp == 0x1) {
                            receivedPayloads.add(VeiledJson.parseObject(String(hbBytes, StandardCharsets.UTF_8)))
                        }

                        sendZlibJson(out, deflater, """{"op":11}""")

                        val (closeOp, closeBytes) = readWsFrame(input)
                        if (closeOp == 0x8) {
                            val code = if (closeBytes.size >= 2) {
                                ((closeBytes[0].toInt() and 0xFF) shl 8) or (closeBytes[1].toInt() and 0xFF)
                            } else {
                                1000
                            }
                            receivedCloseCode.set(code)
                            writeWsFrame(out, 0x8, byteArrayOf((code ushr 8).toByte(), (code and 0xFF).toByte()))
                        }
                    }
                } finally {
                    deflater.end()
                    serverDone.countDown()
                }
            }
            serverThread.isDaemon = true
            serverThread.start()

            val readyLatch = CountDownLatch(1)
            val ackLatch = CountDownLatch(1)
            val readySession = AtomicReference<String?>(null)

            val wsUrl = "ws://127.0.0.1:$port/?v=10&encoding=json&compress=zlib-stream"
            VeiledGatewayClient("gw-kt-token", 513, wsUrl).use { gateway ->
                gateway.onDispatch { event, data ->
                    if (event == "READY") {
                        readySession.set(data["session_id"] as? String)
                        readyLatch.countDown()
                    }
                }
                gateway.onHeartbeatAck {
                    ackLatch.countDown()
                }

                gateway.connect().get(5, TimeUnit.SECONDS)
                assertTrue(readyLatch.await(5, TimeUnit.SECONDS), "Expected READY dispatch")
                assertEquals("sess-kt-live-1", readySession.get())
                assertEquals("sess-kt-live-1", gateway.sessionId)
                assertEquals(1L, gateway.sequence)
                assertEquals(45_000L, gateway.heartbeatIntervalMs)

                gateway.sendHeartbeat().get(5, TimeUnit.SECONDS)
                assertTrue(ackLatch.await(5, TimeUnit.SECONDS), "Expected HEARTBEAT_ACK")
                assertEquals(1, gateway.heartbeatAckCount)
            }

            assertTrue(serverDone.await(5, TimeUnit.SECONDS), "Loopback gateway server did not finish cleanly")
            assertEquals(2, receivedPayloads.size)
            assertEquals(2L, (receivedPayloads[0]["op"] as Number).toLong())
            assertEquals("gw-kt-token", (receivedPayloads[0]["d"] as Map<*, *>)["token"])
            assertEquals(1L, (receivedPayloads[1]["op"] as Number).toLong())
            assertEquals(1L, (receivedPayloads[1]["d"] as Number).toLong())
            assertEquals(1000, receivedCloseCode.get())
        }
    }
}
