package net.wzmn.wrappli.manager

import android.content.Context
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
    var acting by remember { mutableStateOf<SiteRow?>(null) }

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

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(stringResource(R.string.scr_notif_title), onBack)
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(if (enabled) UiIcons.Bell else UiIcons.BellOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.scr_notif_listen), style = MaterialTheme.typography.titleMedium)
                            Text(
                                statusLine(ctx, enabled, perApp.isNotEmpty(), connection),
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
                                stringResource(R.string.scr_notif_battery_warning),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                @Suppress("BatteryLife")
                                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                            }) { Text(stringResource(R.string.scr_notif_allow)) }
                        }
                    }
                }
            }

            // One line per site: what the app decided for it, with its subscription here. Apps
            // too old to say (no decisions to read) show by their subscription alone.
            val byApp = perApp.associateBy { it.app }
            val decided = decisions.map { it.row.record.packageName }.toSet()
            val rows = (decisions.map { d -> SiteRow(d.row.record.packageName, d.row, d.permission, byApp[d.row.record.packageName].takeIf { d.permission.allowed }) } +
                perApp.filter { it.app !in decided }.map { SiteRow(it.app, apps[it.app], null, it) })
                .sortedWith(compareByDescending<SiteRow> { it.push != null }.thenByDescending { it.permission?.allowed != false }.thenByDescending { it.push?.let { p -> maxOf(p.lastMessage, p.since) } ?: 0 })
            item { SectionLabel(stringResource(R.string.scr_notif_sites)) }
            if (rows.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.scr_notif_none),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(rows, key = { it.app + "|" + (it.permission?.key ?: "") }) { r ->
                val label = r.row?.record?.label ?: r.push?.site?.ifEmpty { null } ?: r.app
                val host = r.permission?.let { Uri.parse(it.origin).host } ?: r.push?.site?.ifEmpty { null }
                val p = r.push
                val state = when {
                    p != null && p.lastMessage > 0 -> stringResource(R.string.scr_notif_state_last, ago(ctx, p.lastMessage, now))
                    p != null -> stringResource(R.string.scr_notif_state_nothing)
                    r.permission?.allowed == true -> stringResource(R.string.scr_notif_state_allowed)
                    else -> stringResource(R.string.scr_notif_state_blocked)
                }
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(
                        Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppIcon(r.row?.icon, 40)
                        Column(Modifier.weight(1f).padding(end = 4.dp)) {
                            Text(label, style = MaterialTheme.typography.titleMedium)
                            Text(listOfNotNull(host, state).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { acting = r }) { Text(stringResource(if (p != null) R.string.scr_notif_stop else R.string.scr_notif_change)) }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.scr_notif_footer),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
                )
            }
        }
    }

    acting?.let { r ->
        val label = r.row?.record?.label ?: r.push?.site?.ifEmpty { null } ?: stringResource(R.string.scr_notif_this_app)
        val pkg = r.app
        val perm = r.permission
        val canSet = r.row != null && SettingVersions.supported(r.row.record.notesSeen, SettingVersions.SET_PERMISSION)
        val close = { acting = null }
        fun act(block: () -> Unit) { scope.launch { withContext(Dispatchers.IO) { block() }; decisionsVersion++ }; close() }
        AlertDialog(
            onDismissRequest = close,
            icon = { Icon(if (r.push != null) UiIcons.BellOff else UiIcons.Bell, contentDescription = null) },
            title = { Text(if (r.push != null) stringResource(R.string.scr_notif_dialog_stop_title, label) else stringResource(R.string.scr_notif_dialog_title, label)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Each choice says what happens, so "Stop" is not a guess between the two.
                    if (perm != null && perm.allowed && canSet) Choice(stringResource(R.string.scr_notif_block), stringResource(R.string.scr_notif_block_what)) {
                        act { AppSiteData.setPermission(ctx, pkg, perm.key, false); MozillaPush.endSite(ctx, pkg, perm.origin) }
                    }
                    if (perm != null && !perm.allowed && canSet) Choice(stringResource(R.string.scr_notif_allow), stringResource(R.string.scr_notif_allow_what)) {
                        act { AppSiteData.setPermission(ctx, pkg, perm.key, true) }
                    }
                    if (perm != null) Choice(
                        stringResource(R.string.scr_notif_forget),
                        stringResource(if (r.push != null) R.string.scr_notif_forget_what_subscribed else R.string.scr_notif_forget_what),
                    ) { act { AppSiteData.forgetPermission(ctx, pkg, perm.key); MozillaPush.endSite(ctx, pkg, perm.origin) } }
                    // An app too old to be asked about its decisions: only its subscription ends.
                    val old = r.row == null || !SettingVersions.supported(r.row.record.notesSeen, SettingVersions.SITE_DATA)
                    if (perm == null) Choice(stringResource(R.string.scr_notif_stop), stringResource(if (old) R.string.scr_notif_stop_what_old else R.string.scr_notif_stop_what)) {
                        act { MozillaPush.stopApp(ctx, pkg) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.scr_cancel)) } },
        )
    }
}

private class AppPush(val app: String, val site: String, val since: Long, val lastMessage: Long)

private fun statusLine(ctx: Context, enabled: Boolean, anyApp: Boolean, connection: MozillaPush.Connection): String = when {
    !enabled -> ctx.getString(R.string.scr_notif_status_off)
    !anyApp -> ctx.getString(R.string.scr_notif_status_idle)
    connection == MozillaPush.Connection.CONNECTED -> ctx.getString(R.string.scr_notif_status_connected)
    connection == MozillaPush.Connection.WAITING -> ctx.getString(R.string.scr_notif_status_waiting) + (MozillaPush.lastError?.let { " ($it)" } ?: "")
    else -> ctx.getString(R.string.scr_notif_status_connecting)
}

private fun ago(ctx: Context, time: Long, now: Long): String =
    if (now - time < 60_000) ctx.getString(R.string.scr_notif_just_now)
    else DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString().lowercase()

/** A site's notification permission in one app, as the app keeps it. */
private class Decision(val row: AppRow, val permission: AppSiteData.Permission)

/** A line of the list: a site in an app, its permission there (null: the app is too old to say) and its subscription. */
private class SiteRow(val app: String, val row: AppRow?, val permission: AppSiteData.Permission?, val push: AppPush?)

/** A choice in the dialog: what it is, and in a line what it does. */
@Composable
private fun Choice(title: String, what: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
