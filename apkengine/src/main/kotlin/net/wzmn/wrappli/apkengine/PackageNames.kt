package net.wzmn.wrappli.apkengine

import java.net.IDN
import java.security.MessageDigest

/**
 * Deterministic package names for generated apps: the site's host reversed, then a short hash of
 * it, then `.c<n>` for copies: `x.y.example.com` → `<base>.com.example.y.x.h<hash>[.c<n>]`.
 * Readable, so password managers can match an app to the site's saved sign-in.
 *
 * The hash keeps names apart that the readable part cannot: package names allow only letters,
 * digits and `_`, each part starting with a letter, so `-` becomes `_` and a part that does not
 * start with a letter gets an `n` in front.
 */
object PackageNames {
    const val BASE = "net.wzmn.wrappli"
    private const val HASH_CHARS = 6
    /** 223 (Android's limit) - "net.wzmn.wrappli." - ".h<hash>" - ".c99", with room to spare. */
    private const val MAX_READABLE = 180
    private const val BASE32 = "abcdefghijklmnopqrstuvwxyz234567"

    /** A generated app: this form, or the earlier `<base>.w.h<10 characters>`. */
    private val APP = Regex("""^${Regex.escape(BASE)}\.(w\.h[a-z2-7]{10}|([a-z][a-z0-9_]*\.)+h[a-z2-7]{$HASH_CHARS})(\.c\d+)?$""")

    /**
     * @param host the site's host name, as typed or from a URL.
     * @param clone 1 for the first app of a host; 2, 3, … for clones, which get a `.c<n>` suffix.
     */
    fun forHost(host: String, clone: Int = 1): String {
        require(clone >= 1) { "clone must be >= 1" }
        val normalized = normalizeHost(host)
        val labels = normalized.split('.').filter { it.isNotEmpty() }.reversed().map { label ->
            val l = label.replace(Regex("[^a-z0-9_]"), "_")
            if (l.first() in 'a'..'z') l else "n$l"
        }
        // Android refuses package names over 223 characters; a host may have 253. Leave out the
        // innermost subdomains until it fits (the hash still tells the hosts apart).
        var keep = labels.size
        while (keep > 1 && labels.take(keep).joinToString(".").length > MAX_READABLE) keep--
        val readable = labels.take(keep).joinToString(".").take(MAX_READABLE)
        val name = "$BASE.$readable.h${hash(normalized)}"
        return if (clone == 1) name else "$name.c$clone"
    }

    /** Whether [pkg] is a generated app's name (of either form), not Wrappli or another app. */
    fun isApp(pkg: String): Boolean = APP.matches(pkg)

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
