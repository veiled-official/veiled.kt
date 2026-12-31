package lol.veiled.kt

public class VeiledApiException(
    public val statusCode: Int,
    public val errorCode: Int,
    public val errorMessage: String,
    public val rawBody: String,
) : RuntimeException(
    "Veiled API error HTTP $statusCode" +
        (if (errorCode != 0) " (code $errorCode)" else "") +
        ": $errorMessage",
)
