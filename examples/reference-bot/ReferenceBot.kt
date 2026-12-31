import lol.veiled.kt.VeiledGatewayClient
import lol.veiled.kt.VeiledInteractionVerifier
import lol.veiled.kt.VeiledRestClient
import lol.veiled.kt.compat.VeiledKordCompat
import java.util.concurrent.CountDownLatch

public fun main() {
    val token = System.getenv("VEILED_BOT_TOKEN")
        ?: error("Set VEILED_BOT_TOKEN before starting ReferenceBot")
    val apiBase = System.getenv("VEILED_API_BASE") ?: VeiledRestClient.DEFAULT_BASE_URL
    val gatewayUrl = System.getenv("VEILED_GATEWAY_URL") ?: VeiledGatewayClient.DEFAULT_GATEWAY_URL
    val publicKeyHex = System.getenv("VEILED_PUBLIC_KEY")

    if (!publicKeyHex.isNullOrBlank()) {
        val verifier = VeiledInteractionVerifier(publicKeyHex)
        println("Ed25519 interaction verifier initialized (${verifier.javaClass.simpleName})")
    }

    println("Kord compat sample rewrite: ${VeiledKordCompat.rewriteUrl("https://discord.com/api/v10/users/@me")}")

    VeiledRestClient(token = token, baseUrl = apiBase).use { rest ->
        val me = rest.getCurrentUser()
        val botId = me["id"]?.toString() ?: "unknown"
        val username = me["username"]?.toString() ?: "unknown"
        println("Authenticated as $username ($botId)")

        val intents = (1 shl 0) or (1 shl 9) or (1 shl 15)
        VeiledGatewayClient(token = token, intents = intents, gatewayUrl = gatewayUrl).use { gateway ->
            val shutdownLatch = CountDownLatch(1)
            Runtime.getRuntime().addShutdownHook(Thread { shutdownLatch.countDown() })

            gateway.onDispatch { eventName, data ->
                when (eventName) {
                    "READY" -> println("Gateway READY — session=${gateway.sessionId}")
                    "MESSAGE_CREATE" -> {
                        val content = data["content"] as? String ?: return@onDispatch
                        val channelId = data["channel_id"]?.toString() ?: return@onDispatch
                        val author = data["author"] as? Map<*, *>
                        if (author?.get("bot") == true) return@onDispatch

                        when (content.trim()) {
                            "!ping" -> rest.createMessage(channelId, "Pong from veiled-kt!")
                            "!poll" -> rest.createPoll(
                                channelId = channelId,
                                question = "Favorite JVM language?",
                                answers = listOf("Kotlin 2.0", "Java 21"),
                                durationHours = 1,
                            )
                        }
                    }
                }
            }

            gateway.connect().join()
            println("Connected to Veiled Gateway at $gatewayUrl — press Ctrl+C to exit.")
            shutdownLatch.await()
        }
    }
}
