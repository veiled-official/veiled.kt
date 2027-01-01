package lol.veiled.kt.compat

public object VeiledKordCompat {

    public const val API_BASE: String = "https://api.veiled.lol/api/v10"

    public const val GATEWAY_URL: String = "wss://gateway.veiled.lol/?v=10&encoding=json&compress=zlib-stream"

    public const val CDN_BASE: String = "https://cdn.veiled.lol"

    private val DISCORD_API_PATTERN = Regex(
        """^https?://(?:(?:canary|ptb)\.)?discord(?:app)?\.com/api(?:/v\d+)?(?=/|\?|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val DISCORD_GATEWAY_PATTERN = Regex(
        """^wss?://gateway(?:-[a-z0-9-]+)?\.discord(?:app)?\.(?:gg|com)(?=/|\?|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val DISCORD_CDN_PATTERN = Regex(
        """^https?://(?:cdn\.discordapp\.com|media\.discordapp\.net)(?=/|\?|$)""",
        RegexOption.IGNORE_CASE,
    )

    @JvmOverloads
    public fun rewriteUrl(
        url: String,
        apiBase: String = API_BASE,
        gatewayBase: String = "wss://gateway.veiled.lol",
        cdnBase: String = CDN_BASE,
    ): String {
        val cleanApi = apiBase.trimEnd('/')
        val cleanGateway = gatewayBase.trimEnd('/')
        val cleanCdn = cdnBase.trimEnd('/')

        DISCORD_API_PATTERN.find(url)?.let { match ->
            return cleanApi + url.substring(match.range.last + 1)
        }
        DISCORD_GATEWAY_PATTERN.find(url)?.let { match ->
            return cleanGateway + url.substring(match.range.last + 1)
        }
        DISCORD_CDN_PATTERN.find(url)?.let { match ->
            return cleanCdn + url.substring(match.range.last + 1)
        }
        return url
    }
}
