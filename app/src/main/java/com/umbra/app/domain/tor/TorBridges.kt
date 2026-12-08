package com.umbra.app.domain.tor

/**
 * How the built-in Tor reaches the Tor network. [OFF] connects to public relays directly; every
 * other mode goes through bridges, which a network that blocks Tor's public relays can't list.
 */
enum class BridgeMode {
    OFF,

    /** Short-lived WebRTC proxies run by volunteers; works in most censored networks. */
    SNOWFLAKE,

    /** Tor's built-in obfs4 bridges: traffic that looks like random bytes. Well known, so often blocked. */
    OBFS4,

    /** Tunnels through a large CDN, so blocking it means blocking the CDN. Slow. */
    MEEK,

    /** Bridge lines the user pasted (obfs4, webtunnel, Snowflake or meek), e.g. from bridges.torproject.org. */
    CUSTOM;

    companion object {
        fun fromStored(value: String?): BridgeMode = entries.firstOrNull { it.name == value } ?: OFF
    }
}

/** Pluggable-transport names as Tor's `Bridge` and `ClientTransportPlugin` lines spell them. */
object BridgeTransport {
    const val OBFS4 = "obfs4"
    const val WEBTUNNEL = "webtunnel"
    const val SNOWFLAKE = "snowflake"
    const val MEEK = "meek_lite"

    val SUPPORTED = setOf(OBFS4, WEBTUNNEL, SNOWFLAKE, MEEK)
}

/**
 * The bridge lines Tor Browser ships built in (Tor Project's `builtin.json`, as served by
 * bridges.torproject.org/moat/circumvention/builtin). There are no built-in webtunnel bridges;
 * those are handed out one by one and go in as custom lines. The 192.0.2.x addresses are
 * placeholders: Snowflake and meek find their real peer through the broker or CDN.
 */
object BuiltInBridges {
    val OBFS4 = listOf(
        "obfs4 37.218.245.14:38224 D9A82D2F9C2F65A18407B1D2B764F130847F8B5D cert=bjRaMrr1BRiAW8IE9U5z27fQaYgOhX1UCmOpg2pFpoMvo6ZgQMzLsaTzzQNTlm7hNcb+Sg iat-mode=0",
        "obfs4 209.148.46.65:443 74FAD13168806246602538555B5521A0383A1875 cert=ssH+9rP8dG2NLDN2XuFw63hIO/9MNNinLmxQDpVa+7kTOa9/m+tGWT1SmSYpQ9uTBGa6Hw iat-mode=0",
        "obfs4 146.57.248.225:22 10A6CD36A537FCE513A322361547444B393989F0 cert=K1gDtDAIcUfeLqbstggjIw2rtgIKqdIhUlHp82XRqNSq/mtAjp1BIC9vHKJ2FAEpGssTPw iat-mode=0",
        "obfs4 45.145.95.6:27015 C5B7CD6946FF10C5B3E89691A7D3F2C122D2117C cert=TD7PbUO0/0k6xYHMPW3vJxICfkMZNdkRrb63Zhl5j9dW3iRGiCx0A7mPhe5T2EDzQ35+Zw iat-mode=0",
        "obfs4 51.222.13.177:80 5EDAC3B810E12B01F6FD8050D2FD3E277B289A08 cert=2uplIpLQ0q9+0qMFrK5pkaYRDOe460LL9WHBvatgkuRr/SL31wBOEupaMMJ6koRE6Ld0ew iat-mode=0",
        "obfs4 212.83.43.95:443 BFE712113A72899AD685764B211FACD30FF52C31 cert=ayq0XzCwhpdysn5o0EyDUbmSOx3X/oTEbzDMvczHOdBJKlvIdHHLJGkZARtT4dcBFArPPg iat-mode=1",
        "obfs4 212.83.43.74:443 39562501228A4D5E27FCA4C0C81A01EE23AE3EE4 cert=PBwr+S8JTVZo6MPdHnkTwXJPILWADLqfMGoVvhZClMq/Urndyd42BwX9YFJHZnBB3H0XCw iat-mode=1"
    )

    private const val SNOWFLAKE_ARGS =
        "url=https://1098762253.rsc.cdn77.org/ fronts=app.datapacket.com,www.datapacket.com " +
            "ice=stun:stun.epygi.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478," +
            "stun:stun.mixvoip.com:3478,stun:stun.telnyx.com:3478,stun:stun.hot-chilli.net:3478," +
            "stun:stun.fitauto.ru:3478,stun:stun.m-online.net:3478 utls-imitate=hellorandomizedalpn"

    val SNOWFLAKE = listOf(
        "snowflake 192.0.2.3:80 2B280B23E1107BB62ABFC40DDCC8824814F80A72 fingerprint=2B280B23E1107BB62ABFC40DDCC8824814F80A72 $SNOWFLAKE_ARGS",
        "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA $SNOWFLAKE_ARGS"
    )

    val MEEK = listOf(
        "meek_lite 192.0.2.20:80 url=https://1603026938.rsc.cdn77.org front=www.phpmyadmin.net utls=HelloRandomizedALPN"
    )
}

/** One bridge line, split into what Umbra needs to know about it. */
data class BridgeLine(
    val raw: String,
    val transport: String,
    val address: String,
    val fingerprint: String?
)

private val HOST_PORT = Regex("""^(\[[0-9a-fA-F:.]+]|[0-9]{1,3}(\.[0-9]{1,3}){3}):[0-9]{1,5}$""")
private val FINGERPRINT = Regex("^[0-9A-Fa-f]{40}$")

/**
 * Parses one bridge line as Tor Browser and bridges.torproject.org print it, with or without a
 * leading `Bridge`. Null when it isn't a line Umbra can run: Umbra only carries pluggable
 * transports, since a plain bridge address is exactly what a censor's blocklist matches.
 */
fun parseBridgeLine(line: String): BridgeLine? {
    val tokens = line.trim().removePrefix("Bridge ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.size < 2) return null
    val transport = tokens[0]
    if (transport !in BridgeTransport.SUPPORTED) return null
    val address = tokens[1]
    if (!HOST_PORT.matches(address)) return null
    val port = address.substringAfterLast(':').toInt()
    if (port !in 1..65535) return null
    return BridgeLine(
        raw = tokens.joinToString(" "),
        transport = transport,
        address = address,
        fingerprint = tokens.getOrNull(2)?.takeIf(FINGERPRINT::matches)?.uppercase()
    )
}

/** Bridge lines typed or pasted into one text box: blank lines are skipped, the rest checked. */
data class ParsedBridgeLines(val valid: List<BridgeLine>, val invalid: List<String>)

fun parseBridgeLines(text: String): ParsedBridgeLines {
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val parsed = lines.map { it to parseBridgeLine(it) }
    return ParsedBridgeLines(
        valid = parsed.mapNotNull { it.second }.distinctBy { it.raw },
        invalid = parsed.filter { it.second == null }.map { it.first }
    )
}

/** The bridge lines [settings] makes Tor use; empty means a direct connection. */
fun bridgeLinesFor(settings: TorSettings): List<BridgeLine> {
    val raw = when (settings.bridgeMode) {
        BridgeMode.OFF -> emptyList()
        BridgeMode.SNOWFLAKE -> BuiltInBridges.SNOWFLAKE
        BridgeMode.OBFS4 -> BuiltInBridges.OBFS4
        BridgeMode.MEEK -> BuiltInBridges.MEEK
        BridgeMode.CUSTOM -> settings.customBridges
    }
    return raw.mapNotNull(::parseBridgeLine)
}
