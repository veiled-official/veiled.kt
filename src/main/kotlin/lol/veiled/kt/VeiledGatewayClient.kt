package lol.veiled.kt

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.DataFormatException
import java.util.zip.Inflater

public class ZlibStreamDecompressor : AutoCloseable {

    private val lock = Any()
    private val inflater = Inflater()
    private val pending = ByteArrayOutputStream()

    public fun push(chunk: ByteArray): String? {
        synchronized(lock) {
            pending.write(chunk)
            val data = pending.toByteArray()
            if (!hasSyncFlushSuffix(data)) {
                return null
            }
            pending.reset()
            return inflateComplete(data)
        }
    }

    public fun inflateComplete(compressed: ByteArray): String {
        synchronized(lock) {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(compressed.size * 2)
            val buffer = ByteArray(4096)
            try {
                while (!inflater.needsInput()) {
                    val count = inflater.inflate(buffer)
                    if (count > 0) {
                        out.write(buffer, 0, count)
                    } else if (inflater.finished() || inflater.needsDictionary()) {
                        break
                    } else {
                        break
                    }
                }
            } catch (e: DataFormatException) {
                throw IllegalStateException("Failed to inflate zlib-stream payload", e)
            }
            return out.toString(StandardCharsets.UTF_8)
        }
    }

    override fun close() {
        synchronized(lock) {
            inflater.end()
            pending.reset()
        }
    }

    public companion object {
        public fun hasSyncFlushSuffix(bytes: ByteArray): Boolean {
            if (bytes.size < 4) return false
            val n = bytes.size
            return bytes[n - 4] == 0x00.toByte() &&
                bytes[n - 3] == 0x00.toByte() &&
                bytes[n - 2] == 0xFF.toByte() &&
                bytes[n - 1] == 0xFF.toByte()
        }
    }
}

public class VeiledGatewayClient @JvmOverloads constructor(
    private val token: String,
    private val intents: Int,
    public val gatewayUrl: String = DEFAULT_GATEWAY_URL,
) : AutoCloseable {

    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .build()

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "veiled-kt-gateway-heartbeat").apply { isDaemon = true }
    }

    private val dispatchListeners = CopyOnWriteArrayList<(String, Map<String, Any?>) -> Unit>()
    private val heartbeatAckListeners = CopyOnWriteArrayList<() -> Unit>()

    private val webSocketRef = AtomicReference<WebSocket?>(null)
    private val heartbeatTaskRef = AtomicReference<ScheduledFuture<*>?>(null)
    private val sequenceRef = AtomicLong(-1L)
    private val sessionIdRef = AtomicReference<String?>(null)
    private val resumeGatewayUrlRef = AtomicReference<String?>(null)
    private val heartbeatIntervalMsRef = AtomicLong(0L)
    private val heartbeatAckCountRef = AtomicInteger(0)

    private val zlibDecompressor = ZlibStreamDecompressor()

    public val sequence: Long get() = sequenceRef.get()

    public val sessionId: String? get() = sessionIdRef.get()

    public val resumeGatewayUrl: String? get() = resumeGatewayUrlRef.get()

    public val heartbeatIntervalMs: Long get() = heartbeatIntervalMsRef.get()

    public val heartbeatAckCount: Int get() = heartbeatAckCountRef.get()

    public fun restoreSession(sessionId: String, sequence: Long) {
        require(sessionId.isNotBlank() && sequence >= 0)
        check(webSocketRef.get() == null) { "Restore session before connecting" }
        sessionIdRef.set(sessionId)
        sequenceRef.set(sequence)
    }

    public fun onDispatch(listener: (eventName: String, data: Map<String, Any?>) -> Unit) {
        dispatchListeners.add(listener)
    }

    public fun onHeartbeatAck(listener: () -> Unit) {
        heartbeatAckListeners.add(listener)
    }

    public fun connect(): CompletableFuture<WebSocket> =
        httpClient.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .buildAsync(URI.create(gatewayUrl), GatewayListener())
            .thenApply { ws ->
                webSocketRef.set(ws)
                ws
            }

    public fun sendIdentify(): CompletableFuture<WebSocket> {
        val data = mapOf(
            "token" to token,
            "intents" to intents,
            "properties" to mapOf(
                "os" to System.getProperty("os.name", "kotlin"),
                "browser" to "veiled-kt",
                "device" to "veiled-kt",
            ),
        )
        return sendGatewayPayload(OP_IDENTIFY, data)
    }

    public fun sendHeartbeat(): CompletableFuture<WebSocket> {
        val seq = sequenceRef.get()
        return sendGatewayPayload(OP_HEARTBEAT, if (seq >= 0) seq else null)
    }

    public fun sendResume(sessionId: String, sequence: Long): CompletableFuture<WebSocket> =
        sendGatewayPayload(
            OP_RESUME,
            mapOf(
                "token" to token,
                "session_id" to sessionId,
                "seq" to sequence,
            ),
        )

    public fun requestGuildMembers(
        guildId: String,
        query: String = "",
        limit: Int = 0,
    ): CompletableFuture<WebSocket> =
        sendGatewayPayload(
            OP_REQUEST_GUILD_MEMBERS,
            mapOf(
                "guild_id" to guildId,
                "query" to query,
                "limit" to limit,
            ),
        )

    public fun updateVoiceState(
        guildId: String,
        channelId: String?,
        selfMute: Boolean = false,
        selfDeaf: Boolean = false,
    ): CompletableFuture<WebSocket> =
        sendGatewayPayload(
            OP_VOICE_STATE_UPDATE,
            mapOf(
                "guild_id" to guildId,
                "channel_id" to channelId,
                "self_mute" to selfMute,
                "self_deaf" to selfDeaf,
            ),
        )

    private fun sendGatewayPayload(op: Int, data: Any?): CompletableFuture<WebSocket> {
        val ws = webSocketRef.get()
            ?: return CompletableFuture.failedFuture(IllegalStateException("Gateway WebSocket is not connected"))
        val frame = linkedMapOf<String, Any?>(
            "op" to op,
            "d" to data,
        )
        return ws.sendText(VeiledJson.stringify(frame), true)
    }

    @Suppress("UNCHECKED_CAST")
    private fun handleJsonPayload(json: String) {
        val payload = VeiledJson.parseObject(json)
        val op = (payload["op"] as? Number)?.toInt() ?: -1
        (payload["s"] as? Number)?.let { sequenceRef.set(it.toLong()) }

        when (op) {
            OP_HELLO -> {
                val dMap = payload["d"] as? Map<*, *>
                val interval = (dMap?.get("heartbeat_interval") as? Number)?.toLong() ?: 0L
                if (interval > 0L) {
                    heartbeatIntervalMsRef.set(interval)
                    startHeartbeatTimer(interval)
                }
                val session = sessionIdRef.get()
                if (session != null && sequenceRef.get() >= 0) {
                    sendResume(session, sequenceRef.get())
                } else {
                    sendIdentify()
                }
            }

            OP_HEARTBEAT -> sendHeartbeat()

            OP_HEARTBEAT_ACK -> {
                heartbeatAckCountRef.incrementAndGet()
                for (listener in heartbeatAckListeners) {
                    listener()
                }
            }

            OP_DISPATCH -> {
                val eventName = payload["t"] as? String ?: ""
                val data = (payload["d"] as? Map<*, *>) as? Map<String, Any?> ?: emptyMap()
                if (eventName == "READY") {
                    (data["session_id"] as? String)?.let { sessionIdRef.set(it) }
                    (data["resume_gateway_url"] as? String)?.let { resumeGatewayUrlRef.set(it) }
                }
                for (listener in dispatchListeners) {
                    listener(eventName, data)
                }
            }
        }
    }

    private fun startHeartbeatTimer(intervalMs: Long) {
        if (intervalMs <= 0L) return
        val next = scheduler.scheduleAtFixedRate(
            {
                try {
                    sendHeartbeat()
                } catch (_: RuntimeException) {
                }
            },
            intervalMs,
            intervalMs,
            TimeUnit.MILLISECONDS,
        )
        heartbeatTaskRef.getAndSet(next)?.cancel(false)
    }

    public fun closeForResume() {
        closeWithCode(4000)
    }

    override fun close() {
        closeWithCode(WebSocket.NORMAL_CLOSURE)
    }

    private fun closeWithCode(code: Int) {
        heartbeatTaskRef.getAndSet(null)?.cancel(true)
        webSocketRef.getAndSet(null)?.let { ws ->
            try {
                ws.sendClose(code, "closing").join()
            } catch (_: RuntimeException) {
                ws.abort()
            }
        }
        scheduler.shutdownNow()
        zlibDecompressor.close()
        httpClient.close()
    }

    private inner class GatewayListener : WebSocket.Listener {
        private val textBuffer = StringBuilder()

        override fun onOpen(webSocket: WebSocket) {
            webSocketRef.set(webSocket)
            webSocket.request(1)
        }

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            textBuffer.append(data)
            if (last) {
                val json = textBuffer.toString()
                textBuffer.setLength(0)
                handleJsonPayload(json)
            }
            webSocket.request(1)
            return null
        }

        override fun onBinary(webSocket: WebSocket, data: ByteBuffer, last: Boolean): CompletionStage<*>? {
            val chunk = ByteArray(data.remaining())
            data.get(chunk)
            val json = zlibDecompressor.push(chunk)
            if (json != null) {
                handleJsonPayload(json)
            }
            webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
            heartbeatTaskRef.getAndSet(null)?.cancel(false)
            return null
        }

        override fun onError(webSocket: WebSocket, error: Throwable) {
            heartbeatTaskRef.getAndSet(null)?.cancel(false)
        }
    }

    public companion object {
        public const val DEFAULT_GATEWAY_URL: String =
            "wss://gateway.veiled.lol/?v=10&encoding=json&compress=zlib-stream"

        public const val OP_DISPATCH: Int = 0
        public const val OP_HEARTBEAT: Int = 1
        public const val OP_IDENTIFY: Int = 2
        public const val OP_VOICE_STATE_UPDATE: Int = 4
        public const val OP_RESUME: Int = 6
        public const val OP_RECONNECT: Int = 7
        public const val OP_REQUEST_GUILD_MEMBERS: Int = 8
        public const val OP_INVALID_SESSION: Int = 9
        public const val OP_HELLO: Int = 10
        public const val OP_HEARTBEAT_ACK: Int = 11
    }
}
