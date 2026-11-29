package net.wzmn.wrappli.apkengine

import java.net.IDN
import java.security.MessageDigest

/** Deterministic package names for generated apps: `<base>.w.h<hash of host>[.c<n>]`. */
object PackageNames {
    const val BASE = "net.wzmn.wrappli"
    private const val HASH_CHARS = 10
    private const val BASE32 = "abcdefghijklmnopqrstuvwxyz234567"

    /**
     * @param host the site's host name, as typed or from a URL.
     * @param clone 1 for the first app of a host; 2, 3, … for clones, which get a `.c<n>` suffix.
     */
    fun forHost(host: String, clone: Int = 1): String {
        require(clone >= 1) { "clone must be >= 1" }
        val name = "$BASE.w.h${hash(normalizeHost(host))}"
        return if (clone == 1) name else "$name.c$clone"
    }

    /** Lowercase, punycode for international names, no trailing dot. `www.` is kept: a different host is a different app. */
    fun normalizeHost(host: String): String {
        val trimmed = host.trim().trimEnd('.')
        require(trimmed.isNotEmpty()) { "empty host" }
        return IDN.toASCII(trimmed, IDN.ALLOW_UNASSIGNED).lowercase()
    }

    private fun hash(normalized: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.US_ASCII))
        return base32(digest).take(HASH_CHARS)
    }

    private fun base32(bytes: ByteArray): String {
        val out = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out.append(BASE32[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) out.append(BASE32[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }
}
