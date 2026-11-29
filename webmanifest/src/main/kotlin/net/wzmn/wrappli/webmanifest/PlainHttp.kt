package net.wzmn.wrappli.webmanifest

/**
 * How much unencrypted (plain http) traffic an app's pages may use, besides their https pages:
 * none, only to addresses on the local network (a media server at home), or any.
 */
object PlainHttp {
    const val OFF = "off"
    const val LOCAL = "local"
    const val ALL = "all"

    /** From a config or record: `plainHttp`, or the earlier on/off `localHttp`. */
    fun fromJson(json: Map<*, *>): String = when (json["plainHttp"]) {
        LOCAL -> LOCAL
        ALL -> ALL
        OFF -> OFF
        else -> if (json["localHttp"] == true) LOCAL else OFF
    }
}
