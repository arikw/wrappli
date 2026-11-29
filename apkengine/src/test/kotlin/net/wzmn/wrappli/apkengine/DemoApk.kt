package net.wzmn.wrappli.apkengine

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Not a test: writes a demo app to look at on a phone, when WRAPPLI_DEMO_OUT is set.
 * Package `net.wzmn.wrappli.demo`, so it never clashes with real apps. Signed with a fresh key.
 */
class DemoApk {
    @Test fun writeDemo() {
        val out = System.getenv("WRAPPLI_DEMO_OUT")
        assumeTrue(out != null)
        val config = System.getenv("WRAPPLI_DEMO_CONFIG")
            ?: """{"name":"Demo","startUrl":"https://example.org/","scope":"https://example.org/","menuStyle":"header"}"""
        val template = File(System.getProperty("wrappli.templateApk"))
        ApkEngine.build(template, ShellSpec("net.wzmn.wrappli.demo", "Demo", 1, config.toByteArray(), "example.org", cleartext = "\"plainHttp\"" in config), SigningKey.generate(), File(out))
    }
}
