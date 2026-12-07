package net.wzmn.wrappli.webmanifest

/**
 * User scripts (the Greasemonkey / Tampermonkey kind): a script with a `// ==UserScript==` header
 * that an app runs in its pages. Each app has its own list ([UserScript]), kept by Wrappli and
 * handed to the app; the app injects them. This part reads the header, says which pages a script
 * is for, and reads and writes the list. Pure JVM: used by Wrappli and by the apps.
 */
data class UserScriptMeta(
    val name: String,
    val namespace: String = "",
    val version: String = "",
    val description: String = "",
    val author: String = "",
    /** `@match` patterns (scheme://host/path) and `@include` globs or /regex/. */
    val matches: List<String> = emptyList(),
    val includes: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
    val excludeMatches: List<String> = emptyList(),
    /** [RUN_START], [RUN_END] or [RUN_IDLE] (the default, as in Tampermonkey). */
    val runAt: String = RUN_IDLE,
    /** Not in frames: only the page itself. */
    val noFrames: Boolean = false,
    /** Other scripts it needs first (libraries), fetched once when it is added or updated. */
    val requires: List<String> = emptyList(),
    val downloadUrl: String = "",
    val updateUrl: String = "",
    val grants: List<String> = emptyList(),
) {
    /** Name and namespace: the same script, a newer version of it, when both are equal. */
    val key: String get() = "$namespace\n$name"

    /** The address checked for a newer version: the header's, else where it was added from. */
    fun updateFrom(source: String?): String? =
        listOf(downloadUrl, updateUrl, source.orEmpty()).firstOrNull { it.startsWith("https://", ignoreCase = true) }

    companion object {
        const val RUN_START = "document-start"
        const val RUN_END = "document-end"
        const val RUN_IDLE = "document-idle"
    }
}

/** A script as an app keeps it: its code, the libraries it requires, on or off, where it came from. */
data class UserScript(
    val id: String,
    val code: String,
    /** `@require` code, in the header's order (address and text). */
    val requires: List<Pair<String, String>> = emptyList(),
    val enabled: Boolean = true,
    /** The https address it was added from; null when it came from a file. */
    val source: String? = null,
    val added: Long = 0,
    val updated: Long = 0,
) {
    val meta: UserScriptMeta by lazy { UserScripts.parseMeta(code) ?: UserScriptMeta(name = "") }
}

object UserScripts {
    /** Largest script, and all its libraries together (bytes of text). */
    const val MAX_CODE = 2 * 1024 * 1024
    const val MAX_REQUIRES = 4 * 1024 * 1024
    /** Most scripts in one app. */
    const val MAX_SCRIPTS = 50

    private val HEADER = Regex("""//\s*==UserScript==([\s\S]*?)//\s*==/UserScript==""")
    private val LINE = Regex("""^\s*//\s*@([\w:.-]+)(?:\s+(.*?))?\s*$""")

    /** True if [text] looks like a user script (its header near the top). */
    fun isUserScript(text: String): Boolean = parseMeta(text) != null

    /** The header, or null without one. Localized names (`@name:he`) are not used. */
    fun parseMeta(code: String): UserScriptMeta? {
        val m = HEADER.find(code.take(256 * 1024)) ?: return null
        val values = mutableMapOf<String, MutableList<String>>()
        for (line in m.groupValues[1].lines()) {
            val l = LINE.find(line) ?: continue
            values.getOrPut(l.groupValues[1].lowercase()) { mutableListOf() } += l.groupValues[2].trim()
        }
        fun one(k: String) = values[k]?.firstOrNull { it.isNotEmpty() }.orEmpty()
        fun all(k: String) = values[k].orEmpty().filter { it.isNotEmpty() }
        val name = one("name")
        if (name.isEmpty()) return null
        return UserScriptMeta(
            name = name.take(200),
            namespace = one("namespace").take(500),
            version = one("version").take(100),
            description = one("description").take(2000),
            author = one("author").take(200),
            matches = all("match"),
            includes = all("include"),
            excludes = all("exclude"),
            excludeMatches = all("exclude-match"),
            runAt = one("run-at").takeIf { it in setOf(UserScriptMeta.RUN_START, UserScriptMeta.RUN_END, UserScriptMeta.RUN_IDLE) }
                ?: UserScriptMeta.RUN_IDLE,
            noFrames = values.containsKey("noframes"),
            requires = all("require"),
            downloadUrl = one("downloadurl"),
            updateUrl = one("updateurl"),
            grants = all("grant"),
        )
    }

    /**
     * Regular expressions (written so Java and JavaScript read them the same) for the pages the
     * script is for, and for the pages it is not. No `@match` or `@include` at all: every page of
     * the app (the user put the script in this app on purpose).
     */
    fun includeRegexes(meta: UserScriptMeta): List<String> =
        meta.matches.mapNotNull(::matchPattern) + meta.includes.mapNotNull(::globOrRegex)

    fun excludeRegexes(meta: UserScriptMeta): List<String> =
        meta.excludeMatches.mapNotNull(::matchPattern) + meta.excludes.mapNotNull(::globOrRegex)

    /** Whether the script runs on [url] (checked like the apps do). */
    fun runsOn(meta: UserScriptMeta, url: String): Boolean {
        fun any(list: List<String>) = list.any { src -> runCatching { Regex(src).containsMatchIn(url) }.getOrDefault(false) }
        val inc = includeRegexes(meta)
        if ((meta.matches.isNotEmpty() || meta.includes.isNotEmpty()) && !any(inc)) return false
        return !any(excludeRegexes(meta))
    }

    /** The hosts named by the script's patterns, for showing (`*.example.com`, "all sites"…). */
    fun sitesOf(meta: UserScriptMeta): List<String> = (meta.matches + meta.includes).map { p ->
        if (p == "<all_urls>" || p == "*") "*"
        else Regex("""^[^:/]*://([^/]*)""").find(p)?.groupValues?.get(1)?.ifEmpty { "*" } ?: p
    }.distinct()

    /**
     * A `@match` pattern (Chrome's form: scheme://host/path, `*` in the scheme, at the start of
     * the host, and anywhere in the path). Tampermonkey is laxer: a pattern that is not in this
     * form is read as an `@include` glob.
     */
    fun matchPattern(p: String): String? {
        if (p == "<all_urls>") return "^(?:https?|file)://"
        val m = Regex("""^(\*|https?|file|wss?|ftp)://([^/]*)(/.*)?$""").find(p) ?: return globOrRegex(p)
        val scheme = if (m.groupValues[1] == "*") "https?" else esc(m.groupValues[1])
        val hostPat = m.groupValues[2]
        val host = when {
            hostPat == "*" || hostPat.isEmpty() -> "[^/]*"
            hostPat.startsWith("*.") -> "(?:[^/]*\\.)?" + esc(hostPat.removePrefix("*."))
            else -> esc(hostPat).replace("\\*", "[^/]*")
        }
        // Chrome ignores the port in a host pattern without one.
        val port = if (':' in hostPat) "" else "(?::\\d+)?"
        val path = m.groups[3]?.value ?: "/"
        return "^$scheme://$host$port" + path.split("*").joinToString(".*") { esc(it) } + "$"
    }

    /** An `@include`: a /regular expression/, or a glob where `*` is anything. */
    fun globOrRegex(p: String): String? {
        if (p.length > 2 && p.startsWith("/") && p.endsWith("/")) {
            val src = p.substring(1, p.length - 1)
            return src.takeIf { runCatching { Regex(it) }.isSuccess }
        }
        if (p == "*") return ".*"
        // ".tld" in Greasemonkey: any top-level domain.
        return "^" + p.split("*").joinToString(".*") { esc(it).replace("\\.tld", "\\.[a-z.]{2,}") } + "$"
    }

    /** Escapes every character that is special in a Java or JavaScript regular expression. */
    private fun esc(s: String): String = buildString {
        for (c in s) {
            if (c in "\\^$.|?*+()[]{}/-") append('\\')
            append(c)
        }
    }

    /** True if version [a] is newer than [b] (numbers compared as numbers: 1.10 > 1.9). */
    fun newer(a: String, b: String): Boolean {
        val pa = a.split('.', '-', '_')
        val pb = b.split('.', '-', '_')
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { "0" }
            val y = pb.getOrElse(i) { "0" }
            val nx = x.toLongOrNull()
            val ny = y.toLongOrNull()
            val c = if (nx != null && ny != null) nx.compareTo(ny) else x.compareTo(y)
            if (c != 0) return c > 0
        }
        return false
    }

    // ---- the list, as kept in a file ----

    fun read(text: String): List<UserScript> = runCatching {
        (Json.parseObject(text)["scripts"] as? List<*>).orEmpty().mapNotNull { o ->
            val m = o as? Map<*, *> ?: return@mapNotNull null
            UserScript(
                id = m["id"] as? String ?: return@mapNotNull null,
                code = m["code"] as? String ?: return@mapNotNull null,
                requires = (m["requires"] as? List<*>).orEmpty().mapNotNull { r ->
                    val rm = r as? Map<*, *> ?: return@mapNotNull null
                    (rm["url"] as? String ?: "") to (rm["code"] as? String ?: return@mapNotNull null)
                },
                enabled = m["enabled"] != false,
                source = m["source"] as? String,
                added = (m["added"] as? Number)?.toLong() ?: 0,
                updated = (m["updated"] as? Number)?.toLong() ?: 0,
            )
        }
    }.getOrDefault(emptyList())

    fun write(scripts: List<UserScript>): String = Json.write(mapOf("scripts" to scripts.map { s ->
        mapOf(
            "id" to s.id, "code" to s.code,
            "requires" to s.requires.map { (u, c) -> mapOf("url" to u, "code" to c) },
            "enabled" to s.enabled, "source" to s.source, "added" to s.added, "updated" to s.updated,
        )
    }))
}
