package net.wzmn.wrappli.manager

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Wrappli's push notifications at a glance: the listener (on or off, and how it is doing), the
 * apps whose sites send notifications, with when each last did, and "Stop" for one of them.
 */
@Composable
internal fun NotificationsScreen(c: ManagerController, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val connection by MozillaPush.connection.collectAsState()
    val changes by MozillaPush.changes.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var resumed by remember { mutableLongStateOf(0L) }
    LifecycleResumeEffect(Unit) { resumed = System.currentTimeMillis(); onPauseOrDispose { } }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val enabled = remember(changes, resumed) { MozillaPush.enabled(ctx) }
    val background = remember(changes, resumed) { PushListenerService.mayRunInBackground(ctx) }
    // One row per app (an app may have more than one registration: several sites, or old ones).
    val perApp = remember(changes, resumed) {
        MozillaPush.registrations(ctx).filter { it.endpoint != null }.groupBy { it.app }
            .map { (app, list) -> AppPush(app, list.firstNotNullOfOrNull { it.site.ifEmpty { null } } ?: "", list.maxOf { it.since }, list.maxOf { it.lastMessage }) }
            .sortedByDescending { maxOf(it.lastMessage, it.since) }
    }
    val apps = c.apps.associateBy { it.record.packageName }
    var stopping by remember { mutableStateOf<AppPush?>(null) }

    // Every site that ever asked to send notifications, in each app, with what was decided: kept
    // by the apps themselves ([AppSiteData]), so read from each (apps new enough to answer).
    val scope = rememberCoroutineScope()
    var decisionsVersion by remember { mutableIntStateOf(0) }
    var decisions by remember { mutableStateOf<List<Decision>>(emptyList()) }
    LaunchedEffect(changes, resumed, decisionsVersion, c.apps) {
        val installed = c.apps.filter { it.installed && SettingVersions.supported(it.record.notesSeen, SettingVersions.SITE_DATA) }
        decisions = withContext(Dispatchers.IO) {
            installed.flatMap { row ->
                AppSiteData.load(ctx, row.record.packageName)?.permissions.orEmpty()
                    .filter { it.kind == "notifications" }
                    .map { Decision(row, it) }
            }
        }
    }
    fun decide(d: Decision, block: () -> Unit) = scope.launch { withContext(Dispatchers.IO) { block() }; decisionsVersion++ }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Notifications", onBack)
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(if (enabled) UiIcons.Bell else UiIcons.BellOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text("Listen for notifications", style = MaterialTheme.typography.titleMedium)
                            Text(
                                statusLine(enabled, perApp.isNotEmpty(), connection),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = enabled, onCheckedChange = { MozillaPush.setEnabled(ctx, it) })
                    }
                    if (enabled && !background) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Android may stop listening: Wrappli is not allowed to run in the background.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                @Suppress("BatteryLife")
                                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                            }) { Text("Allow") }
                        }
                    }
                }
            }

            item { SectionLabel("Apps that send notifications") }
            if (perApp.isEmpty()) {
                item {
                    Text(
                        "None yet. When a site in one of your apps offers notifications and you allow them, it appears here.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(perApp, key = { it.app }) { r ->
                val row = apps[r.app]
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(
                        Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIcon(row?.icon, 40)
                        Column(Modifier.weight(1f)) {
                            Text(row?.record?.label ?: r.site.ifEmpty { r.app }, style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    r.lastMessage > 0 -> "Last notification ${ago(r.lastMessage, now)}"
                                    r.since > 0 -> "Allowed ${ago(r.since, now)} · nothing yet"
                                    else -> "Nothing yet"
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { stopping = r }) { Text("Stop") }
                    }
                }
            }

            if (decisions.isNotEmpty()) {
                item { SectionLabel("Sites that asked") }
                items(decisions, key = { it.row.record.packageName + "|" + it.permission.key }) { d ->
                    val pkg = d.row.record.packageName
                    val receiving = d.permission.allowed && pkg in perApp.map { it.app }
                    val canSet = SettingVersions.supported(d.row.record.notesSeen, SettingVersions.SET_PERMISSION)
                    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.padding(start = 12.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AppIcon(d.row.icon, 40)
                                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(d.row.record.label, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        (Uri.parse(d.permission.origin).host ?: d.permission.origin) + " · " + when {
                                            receiving -> "Receiving notifications"
                                            d.permission.allowed -> "Allowed"
                                            else -> "Blocked"
                                        },
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                if (canSet) {
                                    TextButton(enabled = !d.permission.allowed, onClick = { decide(d) { AppSiteData.setPermission(ctx, pkg, d.permission.key, true) } }) { Text("Allow") }
                                    TextButton(enabled = d.permission.allowed, onClick = { decide(d) { AppSiteData.setPermission(ctx, pkg, d.permission.key, false) } }) { Text("Block") }
                                }
                                TextButton(onClick = { decide(d) { AppSiteData.forgetPermission(ctx, pkg, d.permission.key) } }) { Text("Forget") }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    "Wrappli keeps one connection to Mozilla's push server, the one Firefox uses, for all your apps. " +
                        "Each message is encrypted for the app on this phone; the server only passes it on. " +
                        "Turning listening off keeps the apps' permissions: messages wait on the server for a while and arrive when it is on again.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
                )
            }
        }
    }

    stopping?.let { r ->
        val label = apps[r.app]?.record?.label ?: r.site.ifEmpty { "this app" }
        AlertDialog(
            onDismissRequest = { stopping = null },
            icon = { Icon(UiIcons.BellOff, contentDescription = null) },
            title = { Text("Stop notifications from $label?") },
            text = { Text("Its notifications stop, and the site loses its permission to send them. To get them again, turn them on in the site: the app will ask you.") },
            confirmButton = { TextButton(onClick = { MozillaPush.stopApp(ctx, r.app); stopping = null }) { Text("Stop") } },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text("Cancel") } },
        )
    }
}

private class AppPush(val app: String, val site: String, val since: Long, val lastMessage: Long)

private fun statusLine(enabled: Boolean, anyApp: Boolean, connection: MozillaPush.Connection): String = when {
    !enabled -> "Off. Sites cannot reach your apps."
    !anyApp -> "On. Starts listening when a site is allowed to notify you."
    connection == MozillaPush.Connection.CONNECTED -> "On and connected."
    connection == MozillaPush.Connection.WAITING -> "On. No connection right now; trying again." + (MozillaPush.lastError?.let { " ($it)" } ?: "")
    else -> "On. Connecting…"
}

private fun ago(time: Long, now: Long): String =
    if (now - time < 60_000) "just now"
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString().lowercase()

/** A site's notification permission in one app, as the app keeps it. */
private class Decision(val row: AppRow, val permission: AppSiteData.Permission)
