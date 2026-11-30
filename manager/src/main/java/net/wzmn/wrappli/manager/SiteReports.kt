package net.wzmn.wrappli.manager

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import net.wzmn.wrappli.webmanifest.SiteMetadata

/**
 * Reports the apps send about their sites ([ShellLinkProvider] "report"), passed on inside the
 * manager so that "Read the site again" can use what the app itself read, signed in and on its
 * own network, instead of what the manager sees.
 */
object SiteReports {
    class Report(
        val packageName: String,
        val metadata: SiteMetadata,
        val iconPng: ByteArray?,
        val iconUrl: String?,
        val iconMaskable: Boolean,
    )

    private val flow = MutableSharedFlow<Report>(extraBufferCapacity = 8)
    val reports: SharedFlow<Report> = flow

    fun publish(r: Report) { flow.tryEmit(r) }

    /** The app's receiver that reads the site in the background (shell `ReadSiteReceiver`). */
    const val READ_SITE_RECEIVER = "net.wzmn.wrappli.shell.ReadSiteReceiver"
    /** Settings changed that the app takes without a new APK (`ReadSiteReceiver`). */
    const val ACTION_CONFIG = "net.wzmn.wrappli.shell.action.CONFIG"
    const val ACTION_READ_SITE = "net.wzmn.wrappli.shell.action.READ_SITE"
}
