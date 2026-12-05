package net.wzmn.wrappli.manager

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import net.wzmn.wrappli.webmanifest.UserAgents
import net.wzmn.wrappli.webmanifest.PlainHttp
import net.wzmn.wrappli.webmanifest.CssColor
import net.wzmn.wrappli.webmanifest.LinkHandler

class MainActivity : ComponentActivity() {
    companion object {
        /** From an app's "Manage in Wrappli": open its edit screen. */
        const val ACTION_MANAGE = "net.wzmn.wrappli.action.MANAGE"
        const val EXTRA_PACKAGE = "net.wzmn.wrappli.extra.PACKAGE"
        const val EXTRA_URL = "net.wzmn.wrappli.extra.URL"
        /** The listener's notification: open the Notifications screen. */
        const val ACTION_NOTIFICATIONS = "net.wzmn.wrappli.action.NOTIFICATIONS"
    }

    private lateinit var controller: ManagerController

    /** Notices apps installed or removed outside the manager while it is on screen. */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = controller.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeSetting.load(applicationContext)
        controller = ManagerController(applicationContext, lifecycleScope)
        handleShare(intent)
        setContent {
            val context = LocalContext.current
            val dark = ThemeSetting.isDark()
            MaterialTheme(colorScheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) {
                Surface(Modifier.fillMaxSize()) {
                    LaunchedEffect(Unit) { Installer.events.collect(controller::onInstallEvent) }
                    val draft = controller.draft
                    val edit = controller.edit
                    if (controller.showNotifications) {
                        NotificationsScreen(controller) { controller.showNotifications = false }
                    } else if (controller.showAdBlock) {
                        AdBlockScreen { controller.showAdBlock = false }
                    } else if (draft != null) {
                        BackHandler { controller.cancelDraft() }
                        DraftScreen(controller, draft)
                    } else if (edit != null) {
                        val leave = {
                            val fromApp = controller.returnTo != null
                            controller.cancelEdit()
                            // Opened from the app's menu: back to the app.
                            if (fromApp) moveTaskToBack(true)
                        }
                        BackHandler(onBack = leave)
                        EditScreen(controller, edit, leave)
                    } else {
                        HomeScreen(controller)
                    }
                    controller.sharedLink?.let { SharedLinkDialog(controller, it) }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == ACTION_NOTIFICATIONS) { controller.showNotifications = true; return }
        if (intent?.action == ACTION_MANAGE) {
            intent.getStringExtra(EXTRA_PACKAGE)?.let { controller.startEditFromApp(it, intent.getStringExtra(EXTRA_URL)) }
            return
        }
        if (intent?.action != Intent.ACTION_SEND) return
        val url = UrlInput.extractFromShare(intent.getStringExtra(Intent.EXTRA_TEXT)) ?: return
        // What the sharing app says about the page: a title, and sometimes a preview picture
        // (Chrome's share sheet: the site's icon). Used only where the manager reads nothing better.
        val name = (intent.getStringExtra(Intent.EXTRA_TITLE) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT))
            ?.trim()?.takeIf { it.isNotEmpty() && UrlInput.extractFromShare(it) != it }
        val picture = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            ?: @Suppress("DEPRECATION") intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM) // the typed form is Android 13+
        controller.onShared(url, Shared(name, picture))
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(packageReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        controller.refresh()
        // An app removed or updated meanwhile may change whether the standard push names are needed.
        runCatching { LegacyPushNames.update(this) }
    }

    override fun onStop() {
        unregisterReceiver(packageReceiver)
        super.onStop()
    }
}

@Composable
private fun HomeScreen(c: ManagerController) {
    var url by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    // With no apps yet, the address field is the whole point of the screen.
    val showInput = adding || c.apps.isEmpty()
    if (adding && c.apps.isNotEmpty()) BackHandler { adding = false }
    // "Add app" from anywhere in a long list: the field is at the top, so go there and type.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(adding) {
        if (adding) {
            list.animateScrollToItem(0)
            runCatching { focus.requestFocus() }
        }
    }

    // Backup: a password first, then where to save (picking a place creates the file, so a
    // cancelled password must not come after it: it left an empty file). Restore: pick the file,
    // then its password.
    var askBackupPassword by remember { mutableStateOf(false) }
    var backupPassword by remember { mutableStateOf<CharArray?>(null) }
    var restoreFrom by remember { mutableStateOf<android.net.Uri?>(null) }
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = backupPassword
        backupPassword = null
        if (uri != null && pw != null) c.backup(uri, pw) else pw?.fill(' ')
    }
    val openFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreFrom = uri
    }
    val startBackup = { askBackupPassword = true }
    if (askBackupPassword) {
        PasswordDialog(
            true,
            onDismiss = { askBackupPassword = false },
            onDone = { pw ->
                askBackupPassword = false
                backupPassword = pw
                saveTo.launch("wrappli-backup-${java.time.LocalDate.now()}.wrappli")
            },
        )
    }
    restoreFrom?.let { uri ->
        PasswordDialog(
            false,
            onDismiss = { restoreFrom = null },
            onDone = { pw -> restoreFrom = null; c.restore(uri, pw) },
        )
    }

    val drag = remember { AppDrag() }
    // "Reorder apps" (⋮): every app card can be dragged until Done (or Back).
    var arranging by rememberSaveable { mutableStateOf(false) }
    if (arranging) BackHandler { arranging = false }
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxSize()) {
        val pushApps = livePushApps(c)
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
            state = list,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Wrappli", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                        var menu by remember { mutableStateOf(false) }
                        var themeDialog by remember { mutableStateOf(false) }
                        if (themeDialog) ThemeDialog { themeDialog = false }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(UiIcons.More, contentDescription = "More options") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Backup…") }, leadingIcon = { Icon(UiIcons.Save, null) },
                                    enabled = !c.busy, onClick = { menu = false; startBackup() })
                                DropdownMenuItem(text = { Text("Restore…") }, leadingIcon = { Icon(UiIcons.Restore, null) },
                                    enabled = !c.busy, onClick = { menu = false; openFrom.launch(arrayOf("*/*")) })
                                DropdownMenuItem(text = { Text("Notifications…") }, leadingIcon = { Icon(UiIcons.Bell, null) },
                                    onClick = { menu = false; c.showNotifications = true })
                                DropdownMenuItem(text = { Text("Ad blocking…") }, leadingIcon = { Icon(UiIcons.Shield, null) },
                                    onClick = { menu = false; c.showAdBlock = true })
                                DropdownMenuItem(text = { Text("Theme…") }, leadingIcon = { Icon(UiIcons.Theme, null) },
                                    onClick = { menu = false; themeDialog = true })
                                if (c.apps.size > 1) DropdownMenuItem(text = { Text("Reorder apps") }, leadingIcon = { Icon(UiIcons.DragHandle, null) },
                                    onClick = { menu = false; arranging = true })
                            }
                        }
                    }
                    if (showInput) {
                        Text("Turn a website into its own app. You can also share a link to Wrappli.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            value = url, onValueChange = { url = it }, label = { Text("Website address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().then(if (adding) Modifier.focusRequester(focus) else Modifier),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !c.busy && url.isNotBlank(), onClick = { c.startDraft(url); url = ""; adding = false }) {
                                Text("Continue")
                            }
                            if (c.apps.isNotEmpty()) TextButton(onClick = { adding = false; url = "" }) { Text("Cancel") }
                        }
                    }
                    StatusLine(c)
                }
            }

            if (c.missing.isNotEmpty()) {
                item(key = "missing") {
                    ActionCard(
                        if (c.missing.size == 1) "1 app in the list is not installed on this phone."
                        else "${c.missing.size} apps in the list are not installed on this phone.",
                        "Install all", enabled = !c.busy, onClick = c::installMissing,
                        secondary = "Not now", onSecondary = c::hideMissing,
                    )
                }
            }

            if (c.outdated.isNotEmpty()) {
                item(key = "outdated") {
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (c.outdated.size == 1) "1 app can be updated to the new version of Wrappli."
                                else "${c.outdated.size} apps can be updated to the new version of Wrappli.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(12.dp))
                            Button(enabled = !c.busy, onClick = { c.updateAll() }) { Text("Update all") }
                        }
                        // What the update brings: the notes the oldest of these apps has not got.
                        val notes = remember(c.outdated) { TemplateNotes.since(c.outdated.minOf { it.notesSeen }) }
                        if (notes.isNotEmpty()) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("What's new", style = MaterialTheme.typography.labelLarge)
                            // Many notes (an app several versions behind): they scroll, in at most
                            // half the screen, so the list of apps stays in view.
                            val maxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp / 2).dp
                            Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                for (n in notes) Text("• $n", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // Counted again whenever a registration changes ("Stop" on the Notifications screen).
            if (pushApps > 0) {
                item(key = "push") { NotificationsCard(c) }
            }

            if (c.pending.isNotEmpty()) {
                item { Text("Updates from your apps", style = MaterialTheme.typography.titleMedium) }
                items(c.pending, key = { "p:" + it.update.packageName }) { row -> PendingCard(c, row) }
            }

            if (c.apps.isNotEmpty()) {
                item {
                    if (arranging) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) {
                            Text("Reorder apps", style = MaterialTheme.typography.titleMedium)
                            Text("Drag the apps into the order you want.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(onClick = { arranging = false }) { Text("Done") }
                    } else Text("Your apps", style = MaterialTheme.typography.titleMedium)
                }
                items(c.apps, key = { it.record.packageName }) { row ->
                    val key = row.record.packageName
                    val dragging = drag.key == key
                    AppCard(
                        c, row, arranging,
                        Modifier
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer { if (dragging) { translationY = drag.offset; scaleX = 1.03f; scaleY = 1.03f; shadowElevation = 16f } }
                            .let { if (dragging) it else it.animateItem() }
                            .pointerInput(key, arranging) {
                                if (!arranging) return@pointerInput
                                detectDragGestures(
                                    onDragStart = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); drag.key = key; drag.offset = 0f },
                                    onDrag = { change, amount -> change.consume(); drag.by(amount.y, list, c) },
                                    onDragEnd = { drag.key = null; drag.offset = 0f; c.saveOrder() },
                                    onDragCancel = { drag.key = null; drag.offset = 0f; c.saveOrder() },
                                )
                            },
                    )
                }
                // Room so the last card is not hidden behind the add button.
                item { Box(Modifier.size(72.dp)) }
            }
        }
        if (!showInput && !arranging) {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(16.dp),
            ) { Text("+  Add app") }
        }
    }
}

/** Apps whose sites send notifications: how many, and whether Wrappli is listening. Opens the screen. */
@Composable
private fun livePushApps(c: ManagerController): Int {
    val ctx = LocalContext.current
    val changes by MozillaPush.changes.collectAsState()
    return remember(changes, c.pushApps) { MozillaPush.registrations(ctx).filter { it.endpoint != null }.map { it.app }.distinct().size }
}

@Composable
private fun NotificationsCard(c: ManagerController) {
    val apps = livePushApps(c)
    val ctx = LocalContext.current
    val connection by MozillaPush.connection.collectAsState()
    val on = MozillaPush.enabled(ctx)
    // Shown only when something needs the user: a card there all the time looked like messages
    // waiting (owner, 2026-11-30). The Notifications screen is in the ⋮ menu.
    val trouble = !on || !PushListenerService.mayRunInBackground(ctx) || connection == MozillaPush.Connection.OFF
    if (!trouble) return
    Card(
        Modifier.fillMaxWidth().clip(CardDefaults.shape).clickable { c.showNotifications = true },
        colors = CardDefaults.cardColors(containerColor = if (trouble) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(if (on) UiIcons.Bell else UiIcons.BellOff, contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(
                    if (apps == 1) "Notifications from 1 app" else "Notifications from $apps apps",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    when {
                        !on -> "Listening is off"
                        !PushListenerService.mayRunInBackground(ctx) -> "Android may stop listening. Tap to fix."
                        connection == MozillaPush.Connection.CONNECTED -> "Listening"
                        connection == MozillaPush.Connection.OFF -> "Not listening"
                        else -> "Connecting…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** A card with a sentence and one button. */
@Composable
private fun ActionCard(
    text: String, button: String, enabled: Boolean, onClick: () -> Unit,
    secondary: String? = null, onSecondary: () -> Unit = {},
) {
    Card(Modifier.fillMaxWidth()) {
        if (secondary == null) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Button(enabled = enabled, onClick = onClick) { Text(button) }
            }
        } else {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onSecondary) { Text(secondary) }
                    Button(enabled = enabled, onClick = onClick) { Text(button) }
                }
            }
        }
    }
}

/** Password for a new backup (typed twice) or for restoring one. */
@Composable
private fun PasswordDialog(isBackup: Boolean, onDismiss: () -> Unit, onDone: (CharArray) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val ok = if (isBackup) pw.length >= 8 && pw == again else pw.isNotEmpty()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isBackup) "Backup" else "Restore") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (isBackup) "The backup holds the key that signs your apps. Choose a password of at least 8 characters, " +
                        "and keep it: without it the backup cannot be opened. Sign-ins and site data are not in the backup."
                    else "The password chosen when the backup was made.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PasswordField("Password", pw) { pw = it }
                if (isBackup) {
                    PasswordField("Password again", again) { again = it }
                    if (again.isNotEmpty() && again != pw) Text("The passwords differ.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onDone(pw.toCharArray()) }) { Text(if (isBackup) "Save backup" else "Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A password field with an eye button that shows what was typed. */
@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (shown) androidx.compose.ui.text.input.VisualTransformation.None
            else androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(if (shown) UiIcons.Hide else UiIcons.Show, contentDescription = if (shown) "Hide password" else "Show password")
            }
        },
    )
}

@Composable
private fun StatusLine(c: ManagerController) {
    if (c.message.isNotEmpty()) Text(c.message, style = MaterialTheme.typography.bodyMedium)
    if (c.awaitingConfirmation) {
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { c.showConfirmation() }) { Text("Confirm install") }
    }
    c.justInstalled?.let { pkg ->
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { c.open(pkg) }) { Text("Open app") }
    }
}

/** A shared link an existing app can open: open it there (icon and name), or make a new app. */
@Composable
private fun SharedLinkDialog(c: ManagerController, s: SharedLink) {
    AlertDialog(
        onDismissRequest = { c.dismissShared() },
        title = { Text("Open this link") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(s.url, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                s.apps.forEach { (row, target) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { c.openShared(row.record.packageName, target) }.padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(row.icon, 40)
                        Spacer(Modifier.width(12.dp))
                        Text("Open in ${row.record.label}", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable { c.newAppFromShared() }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Text("+", style = MaterialTheme.typography.headlineMedium) }
                    Spacer(Modifier.width(12.dp))
                    Text("Make a new app from this link", style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { c.dismissShared() }) { Text("Cancel") } },
    )
}

@Composable
internal fun AppIcon(bitmap: android.graphics.Bitmap?, size: Int = 48) {
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size.dp))
    } else {
        Box(Modifier.size(size.dp).clip(CircleShape).background(Color(0xFF37474F)))
    }
}

/** Tapping the card opens the app; everything else is in its ⋮ menu. */
@Composable
private fun AppCard(c: ManagerController, row: AppRow, arranging: Boolean, modifier: Modifier = Modifier) {
    val r = row.record
    var menu by remember { mutableStateOf(false) }
    Card(
        modifier.fillMaxWidth().clip(CardDefaults.shape)
            .clickable(enabled = !arranging && (row.installed || !c.busy)) { if (row.installed) c.open(r.packageName) else c.reinstall(r) },
    ) {
        Row(
            Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(row.icon)
            Column(Modifier.weight(1f)) {
                Text(r.label, style = MaterialTheme.typography.titleMedium)
                if (row.installed) {
                    Text(android.net.Uri.parse(r.startUrl).host.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (c.installing == r.packageName) {
                    Text("Installing…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("Not installed · tap to install", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (arranging) Icon(UiIcons.DragHandle, contentDescription = "Drag to move", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
            else Box {
                IconButton(onClick = { menu = true }) { Icon(UiIcons.More, contentDescription = "More options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (row.installed) {
                        DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(UiIcons.Edit, null) },
                            enabled = !c.busy, onClick = { menu = false; c.startEdit(r) })
                        DropdownMenuItem(text = { Text("Make a copy") }, leadingIcon = { Icon(UiIcons.Copy, null) },
                            enabled = !c.busy, onClick = { menu = false; c.startCopy(r) })
                        if (c.homeScreenSupported) {
                            DropdownMenuItem(text = { Text("Add to home screen") }, leadingIcon = { Icon(UiIcons.Home, null) },
                                onClick = { menu = false; c.addToHomeScreen(r) })
                        }
                        DropdownMenuItem(text = { Text("Open links in this app") }, leadingIcon = { Icon(UiIcons.Link, null) },
                            onClick = { menu = false; c.openLinkSettings(r.packageName) })
                        DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(UiIcons.Delete, null) },
                            enabled = !c.busy, onClick = { menu = false; c.remove(r.packageName) })
                    } else {
                        DropdownMenuItem(text = { Text("Install") }, leadingIcon = { Icon(UiIcons.Download, null) },
                            enabled = !c.busy, onClick = { menu = false; c.reinstall(r) })
                        DropdownMenuItem(text = { Text("Forget") }, leadingIcon = { Icon(UiIcons.Delete, null) },
                            onClick = { menu = false; c.forget(r.packageName) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingCard(c: ManagerController, row: PendingRow) {
    val s = row.update.site
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(row.icon)
                Column(Modifier.weight(1f)) {
                    Text(row.record.label, style = MaterialTheme.typography.titleSmall)
                    val changes = row.changes
                    Text(
                        if (changes.isEmpty()) "The site sent its details." else "The site suggests " + changes.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !c.busy, onClick = { c.applyPending(row) }) { Text("Update app") }
                TextButton(onClick = { c.dismissPending(row) }) { Text("Ignore") }
            }
        }
    }
}

@Composable
private fun DraftScreen(c: ManagerController, d: Draft) {
    var iconScreen by rememberSaveable { mutableStateOf(false) }
    var draftPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    draftPage?.let { p ->
        SettingsFrame(p.title, onBack = { draftPage = null }, note = "Used when the app is installed. Later, change them in the app's Settings.") {
            SettingsGroup(p, d, Gate.ALL, forNewApp = true, host = android.net.Uri.parse(d.startUrl).host, changed = {})
        }
        return
    }
    if (iconScreen && d.iconPng != null) {
        IconScreen(d.preview, onBack = { iconScreen = false }) {
            val siteColors = listOfNotNull(d.siteTheme, d.backgroundColor)
            val logo = remember(d.iconPng) { d.iconPng?.let(Icons::logoColors).orEmpty() }
            ColorField("Icon background", d.iconBgHex.ifEmpty { CssColor.toHex(d.backgroundColor ?: Icons.DEFAULT_BACKGROUND) },
                { d.iconBgHex = it; c.updateDraftPreview(d) }, siteColors, logoColors = logo,
                icon = iconOnColor(d.iconPng, d.iconMaskable, d.iconShape, d.iconScale, d.backgroundColor, d.iconCutout, CssColor.parse(d.iconTintHex), d.iconTintMode))
            IconSizeSlider(d.iconScale, { d.iconScale = it }) { c.updateDraftPreview(d) }
            IconShapeChoice(d.iconShape) { d.iconShape = it; c.updateDraftPreview(d) }
            IconCutoutChoice(d.iconCutout, d.iconBgHex.isNotEmpty()) { d.iconCutout = it; c.updateDraftPreview(d) }
            val imageColors by produceState(emptyList<Int>(), d.iconPng, d.iconCutout, d.iconBgHex.isNotEmpty()) {
                value = d.iconPng?.let { png -> withContext(Dispatchers.Default) { Icons.imageColors(png, d.iconCutout, d.iconBgHex.isNotEmpty()) } }.orEmpty()
            }
            IconTintField(d.iconTintHex, d.iconTintMode, logo, imageColors, { t, m -> iconOnColor(d.iconPng, d.iconMaskable, d.iconShape, d.iconScale, CssColor.parse(d.iconBgHex) ?: d.backgroundColor, d.iconCutout, t, m) }, { d.iconTintMode = it; c.updateDraftPreview(d) }) { d.iconTintHex = it; c.updateDraftPreview(d) }
        }
        return
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("New app", onBack = { c.cancelDraft() })
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (d.fetching) {
                ReadingProgress(d)
                return@Column
            }
            if (d.redirectedAway && d.fetchError == null) {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "The site showed Wrappli a sign-in or browser-check page, so the name and icon may be that page's. " +
                            "The app will send the real ones once it gets past it.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            d.fetchError?.let {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        "Wrappli could not reach the site, maybe it needs a VPN or a sign-in. " +
                            "The app will send its real name and icon the first time you open it.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            IconAndName(d.preview, d.label, { d.label = it }, onIconClick = if (d.iconPng != null) ({ iconScreen = true }) else null)
            OutlinedTextField(
                value = d.startUrl, onValueChange = { d.startUrl = it }, label = { Text("Address") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            SectionLabel("Appearance")
            val siteColors = listOfNotNull(d.siteTheme, d.backgroundColor)
            val logo = remember(d.iconPng) { d.iconPng?.let(Icons::logoColors).orEmpty() }
            // Without its own color the app shows the background color there; show what the user sees.
            ColorField("App color", d.themeHex.ifEmpty { d.backgroundColor?.let(CssColor::toHex).orEmpty() }, { d.themeHex = it }, siteColors, logoColors = logo)
            if (d.iconPng != null) IconRow(d.preview) { iconScreen = true }
            // Everything else, folded away so a new app is not a wall of settings: the same groups
            // as the app's settings, as starting values.
            var more by rememberSaveable { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { more = !more }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("More settings", style = MaterialTheme.typography.bodyLarge)
                    Text("Site permissions, pulling down, theme, background play, links and more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (more) UiIcons.ExpandLess else UiIcons.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (more) {
                for (p in listOf(SettingsPage.BEHAVIOR, SettingsPage.LOOK, SettingsPage.MEDIA, SettingsPage.NOTIFICATIONS, SettingsPage.PRIVACY, SettingsPage.OPEN_LINKS, SettingsPage.ADVANCED)) {
                    NavRow(p.title, summary(p, d)) { draftPage = p }
                }
            }
        }
        if (!d.fetching) {
            Button(
                enabled = !c.busy && d.label.isNotBlank(),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                onClick = { c.createFromDraft() },
            ) { Text("Create app") }
        }
    }
}

/** The pages of an app's settings: the list, and one page per group. */
private enum class SettingsPage(val title: String) {
    MAIN("Settings"), DETAILS("App details"), BEHAVIOR("Behavior"), LOOK("Appearance"),
    MEDIA("Video and sound"), NOTIFICATIONS("Notifications"), PRIVACY("Privacy and permissions"), ADVANCED("Advanced"), ICON("Icon"), OPEN_LINKS("Link handling"),
}

/**
 * Whether the app takes a setting (or one value of it) without being built again; when it does
 * not, the setting shows "needs an update" and [onUpdate] rebuilds it.
 */
private class Gate(val supported: (key: String, value: String?) -> Boolean, val onUpdate: (() -> Unit)?) {
    companion object { val ALL = Gate({ _, _ -> true }, null) }
}

@Composable
private fun Gated(g: Gate, key: String, label: String, content: @Composable () -> Unit) {
    if (g.supported(key, null)) content() else NeedsUpdateRow(label, g.onUpdate)
}

@Composable
private fun NeedsUpdateRow(label: String, onUpdate: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Needs an update of the app", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onUpdate != null) TextButton(onClick = onUpdate) { Text("Update") }
    }
}

/** A line of the settings list: a group, with what is set in it now. */
@Composable
private fun NavRow(title: String, summary: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(UiIcons.Next, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One page of settings, with its own Back. */
@Composable
private fun SettingsFrame(
    title: String, onBack: () -> Unit, note: String? = null,
    menu: (@Composable (close: () -> Unit) -> Unit)? = null,
    bottom: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(title, onBack, menu)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
            Spacer(Modifier.height(16.dp))
        }
        bottom?.invoke()
    }
}

private fun pullLabel(v: String) = when (v) {
    PullAction.READER -> "Opens reader view"
    PullAction.NONE -> "Does nothing"
    else -> "Refreshes the page"
}

/** The ways an app's screen can look: header bar, floating menu button, full screen (with the button), with or without the navigation bar. */
private enum class ScreenKind { HEADER, BUTTON, FULL_NAV, FULL }

private fun screenOf(s: AppSettingsState) = when {
    s.fullScreen && s.keepNavigationBar -> ScreenKind.FULL_NAV
    s.fullScreen -> ScreenKind.FULL
    s.headerShown -> ScreenKind.HEADER
    else -> ScreenKind.BUTTON
}

private fun screenLabel(k: ScreenKind) = when (k) {
    ScreenKind.HEADER -> "Header bar"
    ScreenKind.BUTTON -> "Menu button"
    ScreenKind.FULL_NAV -> "Full screen with navigation bar"
    ScreenKind.FULL -> "Full screen"
}

private fun screenDetail(k: ScreenKind) = when (k) {
    ScreenKind.HEADER -> "The app's name and menu above the page"
    ScreenKind.BUTTON -> "A round menu button on the edge of the page"
    ScreenKind.FULL_NAV -> "The status bar hidden, the navigation bar kept, so the back gesture doesn't bring the bars back; the round menu button"
    ScreenKind.FULL -> "Android's bars hidden too (swipe from the edge to see them); the round menu button"
}

/**
 * Header bar, menu button or full screen: one choice. Full screen always comes with the menu
 * button, so the menu is never out of reach. Leaving full screen goes back to the header choice
 * made before.
 */
@Composable
private fun ScreenChoice(s: AppSettingsState, g: Gate, changed: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text("Screen", style = MaterialTheme.typography.bodyLarge)
        var missing = false
        Column(Modifier.selectableGroup().padding(start = 8.dp)) {
            for (k in ScreenKind.entries) {
                val ok = when (k) {
                    ScreenKind.FULL -> g.supported("fullScreen", null)
                    ScreenKind.FULL_NAV -> g.supported("keepNavigationBar", null)
                    else -> true
                }
                if (!ok) missing = true
                val selected = screenOf(s) == k
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .selectable(selected = selected, enabled = ok, role = androidx.compose.ui.semantics.Role.RadioButton) {
                            if (k == ScreenKind.FULL || k == ScreenKind.FULL_NAV) {
                                if (!s.fullScreen) { s.fullScreen = true; changed("fullScreen") }
                                val keep = k == ScreenKind.FULL_NAV
                                if (s.keepNavigationBar != keep) { s.keepNavigationBar = keep; changed("keepNavigationBar") }
                            } else {
                                if (s.fullScreen) { s.fullScreen = false; changed("fullScreen") }
                                val header = k == ScreenKind.HEADER
                                if (s.headerShown != header) { s.headerShown = header; changed("headerShown") }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null, enabled = ok)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(screenLabel(k), style = MaterialTheme.typography.bodyLarge,
                            color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(screenDetail(k), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (missing) NeedsUpdateRow("Full screen", g.onUpdate)
    }
}

private fun themeLabel(v: String) = when (v) { "light" -> "Light"; "dark" -> "Dark"; else -> "Like the phone" }

private val PERMISSION_KINDS = listOf("camera" to "Camera", "microphone" to "Microphone", "location" to "Location", "notifications" to "Notifications", "drm" to "Protected content (DRM)")

/** The kinds on the Privacy page: notifications have their own page. */
private val PRIVACY_KINDS = PERMISSION_KINDS.filter { it.first != "notifications" }

/** What each group's line in the list says. */
private fun summary(page: SettingsPage, s: AppSettingsState): String = when (page) {
    SettingsPage.DETAILS -> "Name, address and icon"
    SettingsPage.OPEN_LINKS -> openingLinksSummary(s)
    SettingsPage.BEHAVIOR -> "Pulling down: " + (if (s.pullOn) pullLabel(s.pullAction).lowercase() else "off") + " · " + screenLabel(screenOf(s)).lowercase()
    SettingsPage.LOOK -> "Theme: ${themeLabel(s.theme).lowercase()}" + if (s.darkenSites) " · darkens sites" else ""
    SettingsPage.MEDIA -> listOf(
        if (s.backgroundPlay) "Plays in the background" else "Stops in the background",
        if (s.pictureInPicture) "floating video" else "no floating video",
    ).joinToString(" · ")
    SettingsPage.PRIVACY -> {
        val blocked = PRIVACY_KINDS.filter { it.first in s.blockedPermissions }.map { it.second.lowercase() }
        (if (blocked.isEmpty()) "Sites ask before using the camera, location…" else "Blocked: " + blocked.joinToString(", ")) +
            (if (s.blockAds) " · blocks ads" else "") + (if (s.safeBrowsing) " · Safe Browsing" else "") + if (s.plainHttp != PlainHttp.OFF) " · allows http" else ""
    }
    SettingsPage.NOTIFICATIONS -> if ("notifications" in s.blockedPermissions) "Off: sites cannot ask" else "Sites may ask to send notifications"
    SettingsPage.ADVANCED -> "Desktop site, browser identity"
    else -> ""
}

/**
 * The settings of one group, for an app being made ([forNewApp]: starting values) or one that
 * exists. [changed] runs after each change, with the setting's key.
 */
@Composable
private fun SettingsGroup(
    page: SettingsPage, s: AppSettingsState, g: Gate, forNewApp: Boolean, host: String?,
    changed: (String) -> Unit, color: (@Composable () -> Unit)? = null, appId: String? = null,
    /** An app that exists: http is part of the app itself, so a change is confirmed and installs it again. */
    onPlainHttp: ((String) -> Unit)? = null,
) {
    when (page) {
        SettingsPage.BEHAVIOR -> {
            Gated(g, "pullAction", "Pull-down gesture") {
                Column(Modifier.fillMaxWidth()) {
                    // A neutral name, and the choices always in view: named after one action, a
                    // switch that is off looked like a feature the user did not want.
                    SwitchRow("Pull-down gesture", if (s.pullOn) "On: pulling the page down from its top " + pullLabel(s.pullAction).lowercase() else "Off: pulling the page down does nothing", s.pullOn) { s.pullOn = it; changed("pullOn") }
                    run {
                        Text("What pulling down does", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        var missing = false
                        Column(Modifier.selectableGroup().padding(start = 8.dp)) {
                            for (v in PullAction.ACTIONS) {
                                val ok = g.supported("pullAction", v)
                                if (!ok) missing = true
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .selectable(selected = s.pullAction == v, enabled = ok, role = androidx.compose.ui.semantics.Role.RadioButton) {
                                            // Choosing what it does means wanting it: on, too.
                                            s.pullAction = v; if (!s.pullOn) { s.pullOn = true }; changed("pullOn"); changed("pullAction")
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = s.pullAction == v, onClick = null, enabled = ok)
                                    Text(pullLabel(v), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp),
                                        color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (missing) NeedsUpdateRow("Greyed out", g.onUpdate)
                    }
                }
            }
            Gated(g, "headerShown", "Screen") { ScreenChoice(s, g, changed) }
            Gated(g, "showAddress", "Show the address") {
                SwitchRow("Show the address", "The header bar shows the page's address instead of its title", s.showAddress) { s.showAddress = it; changed("showAddress") }
            }
        }
        SettingsPage.LOOK -> {
            color?.invoke()
            Gated(g, "theme", "Theme") { AppThemeChoice(s.theme) { s.theme = it; changed("theme") } }
            Gated(g, "darkenSites", "Darken sites without a dark design") {
                SwitchRow("Darken sites without a dark design", "When the app is dark, sites with no dark look of their own are darkened", s.darkenSites) { s.darkenSites = it; changed("darkenSites") }
            }
        }
        SettingsPage.MEDIA -> {
            Gated(g, "backgroundPlay", "Keep playing in the background") {
                SwitchRow("Keep playing in the background", "Audio and video go on when you leave the app", s.backgroundPlay) { s.backgroundPlay = it; changed("backgroundPlay") }
            }
            Gated(g, "pictureInPicture", "Floating video window") {
                SwitchRow("Floating video window", "A video in full screen goes on in a small window when you leave the app", s.pictureInPicture) { s.pictureInPicture = it; changed("pictureInPicture") }
            }
        }
        SettingsPage.NOTIFICATIONS -> {
            Gated(g, "blockedPermissions", "Notifications") {
                val mayAsk = "notifications" !in s.blockedPermissions
                SwitchRow("Notifications", if (mayAsk) "A site that wants to send notifications asks you first" else "Off: no site in this app can ask, and subscriptions end", mayAsk) { on ->
                    s.blockedPermissions = if (on) s.blockedPermissions - "notifications" else s.blockedPermissions + "notifications"
                    changed("blockedPermissions")
                }
            }
        }
        SettingsPage.PRIVACY -> {
            SectionLabel("Site permissions")
            Gated(g, "blockedPermissions", "Site permissions") {
                Column {
                    Text(
                        "Nothing is allowed in advance: when a site needs one of these, the app asks you, for that site only. Turn a kind off and no site in this app can even ask." +
                            if (forNewApp) "" else " Your decisions for each site are listed below.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    for ((kind, label) in PRIVACY_KINDS) {
                        val mayAsk = kind !in s.blockedPermissions
                        SwitchRow(label, if (mayAsk) "Ask when a site needs it" else "Blocked: sites cannot ask", mayAsk) { on ->
                            s.blockedPermissions = if (on) s.blockedPermissions - kind else s.blockedPermissions + kind
                            changed("blockedPermissions")
                        }
                    }
                }
            }
            SectionLabel("Ads")
            Gated(g, "blockAds", "Block ads") {
                val ctx = LocalContext.current
                val on = remember { ctx.getSharedPreferences("adblock", android.content.Context.MODE_PRIVATE).getBoolean("enabled", false) }
                SwitchRow("Block ads", if (on) "With the lists chosen in Wrappli's Ad blocking" else "Ad blocking is off in Wrappli: turn it on in its menu, Ad blocking", s.blockAds) { s.blockAds = it; changed("blockAds") }
            }
            SectionLabel("Dangerous sites")
            Gated(g, "safeBrowsing", "Google Safe Browsing") {
                SwitchRow(
                    "Google Safe Browsing",
                    "Warns before sites known to be dangerous. The addresses you visit are checked with Google. Needs Google Play services on the phone.",
                    s.safeBrowsing,
                ) { s.safeBrowsing = it; changed("safeBrowsing") }
            }
            SectionLabel("Connections")
            PlainHttpChoice(s.plainHttp) { v -> if (onPlainHttp != null) onPlainHttp(v) else { s.plainHttp = v; changed("plainHttp") } }
        }
        SettingsPage.ADVANCED -> {
            if (!forNewApp) Gated(g, "desktop", "Desktop site") { DesktopSwitch(s.desktop) { s.desktop = it; changed("desktop") } }
            Gated(g, "userAgentMode", "User agent") {
                UserAgentChoice(s.userAgentMode, s.userAgentCustom, { s.userAgentMode = it; changed("userAgentMode") }, { s.userAgentCustom = it; changed("userAgentCustom") })
            }
            appId?.let { AppIdRow(it) }
        }
        SettingsPage.OPEN_LINKS -> {
            OpeningLinks(s, host, states = null, patterns = emptyList()) { changed("linkHandlers") }
        }
        else -> {}
    }
}

/**
 * What the app keeps itself, read from it ([AppSiteData]): text size and zoom (Appearance), what
 * was allowed for each site and the certificates trusted (Privacy), each with a way to undo.
 */
@Composable
private fun AppDataSection(page: SettingsPage, pkg: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<AppSiteData.Data?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(version) {
        data = withContext(Dispatchers.IO) { AppSiteData.load(ctx, pkg) }
        loaded = true
    }
    if (!loaded) return
    val d = data
    if (d == null) {
        Text("The app did not answer, so what it keeps itself cannot be shown.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    fun change(block: () -> Unit) = scope.launch { withContext(Dispatchers.IO) { block() }; version++ }
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    when (page) {
        SettingsPage.LOOK -> {
            SectionLabel("Text and zoom")
            var zoom by remember(d) { mutableFloatStateOf(d.textZoom.toFloat()) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Text size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Text("${Math.round(zoom)}%", style = MaterialTheme.typography.bodyMedium, color = dim)
            }
            Slider(
                value = zoom, onValueChange = { zoom = it }, valueRange = 50f..200f, steps = 14,
                onValueChangeFinished = { val z = Math.round(zoom); change { AppSiteData.setText(ctx, pkg, textZoom = z) } },
            )
            SwitchRow("Force allow zoom", "Pinch to zoom also on sites that turn it off", d.forceZoom) { on -> change { AppSiteData.setText(ctx, pkg, forceZoom = on) } }
        }
        SettingsPage.PRIVACY -> {
            SectionLabel("Per-site permission decisions")
            val decisions = d.permissions.filter { it.kind != "notifications" }
            if (decisions.isEmpty()) Text("No site has asked yet.", style = small, color = dim)
            for (p in decisions) {
                val kind = PERMISSION_KINDS.firstOrNull { it.first == p.kind }?.second ?: p.kind
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(android.net.Uri.parse(p.origin).host ?: p.origin, style = MaterialTheme.typography.bodyLarge)
                        Text("$kind: " + if (p.allowed) "allowed" else "not allowed", style = small, color = dim)
                    }
                    TextButton(onClick = {
                        change {
                            AppSiteData.forgetPermission(ctx, pkg, p.key)
                            if (p.kind == "notifications") MozillaPush.endSite(ctx, pkg, p.origin)
                        }
                    }) { Text("Forget") }
                }
            }
            SectionLabel("Trusted certificates")
            if (d.certs.isEmpty()) Text("None. A site whose certificate is not trusted asks first.", style = small, color = dim)
            val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
            for (c in d.certs) {
                val lines = buildList {
                    add(if (c.thisTimeOnly) "Until the app closes" else if (c.until > 0) "Until " + dates.format(java.util.Date(c.until)) else "Trusted")
                    if (c.issuer.isNotBlank()) add("issued by ${c.issuer}")
                }.joinToString(", ")
                val seen = when {
                    c.replaced -> "The site now shows a different certificate: this one can probably go."
                    c.lastSeen > 0 -> "Last shown " + android.text.format.DateUtils.getRelativeTimeSpanString(c.lastSeen, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)
                    else -> null
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(c.host, style = MaterialTheme.typography.bodyLarge)
                        Text(lines, style = small, color = dim)
                        seen?.let { Text(it, style = small, color = if (c.replaced) MaterialTheme.colorScheme.primary else dim) }
                    }
                    TextButton(onClick = { change { AppSiteData.forgetCert(ctx, pkg, c.host) } }) { Text("Stop trusting") }
                }
            }
        }
        else -> {}
    }
}

/**
 * The app's notifications as they are: the sites that send them (and when last), each site's
 * decision with a way to undo it, and, while no site sends any, the desktop-site tip.
 */
@Composable
private fun NotificationsStatus(r: AppRecord, gate: Gate) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pkg = r.packageName
    val pushChanges by MozillaPush.changes.collectAsState()
    var version by remember { mutableIntStateOf(0) }
    val subs = remember(pushChanges, version) { MozillaPush.registrations(ctx).filter { it.app == pkg } }
    var decisions by remember { mutableStateOf<List<AppSiteData.Permission>?>(null) }
    val canRead = gate.supported(SettingVersions.SITE_DATA, null)
    val canSet = gate.supported(SettingVersions.SET_PERMISSION, null)
    LaunchedEffect(version, pushChanges) {
        if (canRead) decisions = withContext(Dispatchers.IO) { AppSiteData.load(ctx, pkg) }?.permissions?.filter { it.kind == "notifications" }
    }
    fun change(block: () -> Unit) = scope.launch { withContext(Dispatchers.IO) { block() }; version++ }
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    fun host(origin: String) = android.net.Uri.parse(origin).host ?: origin
    // A subscription names its site by name ("Yahoo"); its scope is the address.
    fun subHost(r: MozillaPush.Registration) = r.scope?.let { android.net.Uri.parse(it).host } ?: r.site
    SectionLabel("Sites")
    val sites = (decisions.orEmpty().map { host(it.origin) } + subs.map(::subHost)).filter { it.isNotEmpty() }.distinct()
    if (sites.isEmpty()) Text("No site in this app has asked to send notifications.", style = small, color = dim)
    for (site in sites) {
        val perm = decisions?.firstOrNull { host(it.origin) == site }
        val sub = subs.firstOrNull { subHost(it) == site }
        val state = when {
            sub != null -> "Sends notifications" + (if (sub.lastMessage > 0) " · last " + android.text.format.DateUtils.getRelativeTimeSpanString(sub.lastMessage, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS) else " · none yet")
            perm?.allowed == true -> "Allowed · subscribes the next time the app opens"
            perm != null -> "Not allowed"
            else -> "Sends notifications"
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(site, style = MaterialTheme.typography.bodyLarge)
                Text(state, style = small, color = dim)
            }
            if (perm != null && perm.allowed && canSet) TextButton(onClick = { change { AppSiteData.setPermission(ctx, pkg, perm.key, false); MozillaPush.endSite(ctx, pkg, perm.origin) } }) { Text("Block") }
            if (perm != null && !perm.allowed && canSet) TextButton(onClick = { change { AppSiteData.setPermission(ctx, pkg, perm.key, true) } }) { Text("Allow") }
            if (perm != null) TextButton(onClick = { change { AppSiteData.forgetPermission(ctx, pkg, perm.key); MozillaPush.endSite(ctx, pkg, perm.origin) } }) { Text("Forget") }
            else if (sub != null) TextButton(onClick = { change { MozillaPush.stopApp(ctx, sub) } }) { Text("Stop") }
        }
    }
    if (subs.isNotEmpty() && !MozillaPush.enabled(ctx)) {
        Text("Wrappli is not listening for notifications now: turn it on in Wrappli's menu, Notifications.", style = small, color = MaterialTheme.colorScheme.error)
    }
    if (subs.isEmpty()) {
        SectionLabel("Site does not offer notifications?")
        Text(
            "Some sites offer notifications only on their desktop version. It is worth a try: turn on Desktop site " +
                "in the app's menu for a moment and wait a little. If the site then asks to send notifications, allow them, " +
                "and turn Desktop site off again. The notifications usually keep coming in the usual version of the site too.",
            style = small, color = dim,
        )
    }
}

private fun origin(url: String): String = android.net.Uri.parse(url).let { "${it.scheme}://${it.host?.lowercase()}:${it.port}" }

@Composable
internal fun EditScreen(c: ManagerController, e: EditState, onBack: () -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) c.setCustomIcon(e, uri)
    }
    val pickIcon = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    val r = e.record
    // A copy is made only on "Create copy"; an app that exists takes each change at once.
    val live = !e.isNewCopy
    val installed = live && c.apps.any { it.record.packageName == r.packageName && it.installed }
    val gate = if (!live) Gate.ALL else Gate({ k, v -> c.takesLive(e.record, k, v) }, { c.reinstall(e.record) })
    val changed: (String) -> Unit = { key -> if (live) { e.touched += key; c.applyLive(e) } }

    when (page) {
        SettingsPage.ICON -> {
            IconScreen(e.preview, onBack = { page = SettingsPage.DETAILS }, actions = {
                OutlinedButton(onClick = pickIcon) { Text("Choose image…") }
                if (e.iconIsOwn) OutlinedButton(onClick = { c.resetIcon(e) }) { Text("Site's icon") }
            }) {
                val siteColors = listOfNotNull(e.site.themeColor, e.site.backgroundColor, e.siteBackground)
                val logo = remember(e.iconPng) { e.iconPng?.let(Icons::logoColors).orEmpty() }
                // Show the color actually drawn behind the icon, default included.
                ColorField("Icon background", e.iconBgHex.ifEmpty { CssColor.toHex(e.siteBackground ?: Icons.DEFAULT_BACKGROUND) },
                    { e.iconBgHex = it; c.updateEditPreview(e) }, siteColors, logoColors = logo,
                    onReset = if (e.iconBgIsOwn) ({ c.resetIconBackground(e) }) else null,
                    icon = iconOnColor(e.iconPng, e.iconMaskable, e.iconShape, e.iconScale, e.siteBackground, e.iconCutout, CssColor.parse(e.iconTintHex), e.iconTintMode))
                IconSizeSlider(e.iconScale, { e.iconScale = it }) { c.updateEditPreview(e) }
                IconShapeChoice(e.iconShape) { e.iconShape = it; c.updateEditPreview(e) }
                IconCutoutChoice(e.iconCutout, e.iconBgHex.isNotEmpty()) { e.iconCutout = it; c.updateEditPreview(e) }
                val imageColors by produceState(emptyList<Int>(), e.iconPng, e.iconCutout, e.iconBgHex.isNotEmpty()) {
                    value = e.iconPng?.let { png -> withContext(Dispatchers.Default) { Icons.imageColors(png, e.iconCutout, e.iconBgHex.isNotEmpty()) } }.orEmpty()
                }
                IconTintField(e.iconTintHex, e.iconTintMode, logo, imageColors, { t, m -> iconOnColor(e.iconPng, e.iconMaskable, e.iconShape, e.iconScale, CssColor.parse(e.iconBgHex) ?: e.siteBackground, e.iconCutout, t, m) }, { e.iconTintMode = it; c.updateEditPreview(e) }) { e.iconTintHex = it; c.updateEditPreview(e) }
            }
        }
        SettingsPage.OPEN_LINKS -> {
            val ctx = LocalContext.current
            var states by remember { mutableStateOf(if (installed) LinkApproval.states(ctx, r.packageName) else null) }
            // Back from Android's page: read again.
            androidx.lifecycle.compose.LifecycleResumeEffect(r.packageName) {
                if (installed) states = LinkApproval.states(ctx, r.packageName)
                onPauseOrDispose { }
            }
            // Deep links are part of the app itself: saved with "Save", which installs it again.
            val dirty = live && e.linkHandlers != r.linkHandlers
            var confirmLeave by remember { mutableStateOf(false) }
            if (confirmLeave) {
                AlertDialog(
                    onDismissRequest = { confirmLeave = false },
                    title = { Text("Discard changes?") },
                    text = { Text("The deep links you changed were not saved.") },
                    confirmButton = { TextButton(onClick = { confirmLeave = false; e.linkHandlers = r.linkHandlers; page = SettingsPage.MAIN }) { Text("Discard") } },
                    dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } },
                )
            }
            SettingsFrame(
                SettingsPage.OPEN_LINKS.title, onBack = { if (dirty) confirmLeave = true else page = SettingsPage.MAIN },
                note = if (dirty) "Saving installs the app again, which keeps its data and sign-ins, and the app opens again." else null,
                bottom = if (live) ({
                    Button(enabled = !c.busy && dirty, modifier = Modifier.fillMaxWidth().padding(16.dp), onClick = { c.saveEdit() }) { Text("Save") }
                }) else null,
            ) {
                // The app's own record: addresses it found arrive while this page is open.
                val fresh = c.apps.firstOrNull { it.record.packageName == r.packageName }?.record ?: r
                if (fresh.extraHosts != e.extraHosts) e.extraHosts = fresh.extraHosts
                OpeningLinks(e, android.net.Uri.parse(e.startUrl).host, states, fresh.registeredPatterns) {}
                if (installed) {
                    Button(modifier = Modifier.fillMaxWidth(), onClick = { c.openLinkSettings(r.packageName) }) { Text("Turn on or off in Android") }
                    if (states != null && e.extraHosts.any { LinkApproval.of(states, it) == LinkApproval.State.NOT_IN_APP }) {
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = !c.busy, onClick = { c.reinstall(fresh) }) { Text("Update the app now") }
                    }
                }
            }
        }
        SettingsPage.DETAILS -> {
            // What Android reads from the app itself: changed together, with "Save", and the app
            // is built and installed again when needed (data and sign-ins kept).
            val dirty = e.label.trim() != r.label || e.startUrl.trim() != r.startUrl || e.iconChanged || e.iconMaskable != r.iconMaskable ||
                CssColor.parse(e.iconBgHex) != r.iconBackground || e.iconShape != r.iconShape || e.iconScale != r.iconScale ||
                e.iconCutout != r.iconCutout || CssColor.parse(e.iconTintHex) != r.iconTint || e.iconTintMode != r.iconTintMode ||
                e.linkHandlers != r.linkHandlers || e.plainHttp != r.plainHttp || (e.reset - Field.COLOR).isNotEmpty() ||
                e.askApp || e.newSiteIcon != null || e.site != r.site
            var confirmOrigin by remember { mutableStateOf(false) }
            // Back without saving is a discard: asked first when something changed.
            var confirmLeave by remember { mutableStateOf(false) }
            val leave = { if (live && dirty) confirmLeave = true else page = SettingsPage.MAIN }
            val save = { if (origin(e.startUrl.trim()) != origin(r.startUrl)) confirmOrigin = true else c.saveEdit() }
            SettingsFrame(
                SettingsPage.DETAILS.title, onBack = leave,
                note = if (live) "Android reads these from the app itself: saving them installs the app again, which keeps its data and sign-ins, and the app opens again." else null,
                menu = { close ->
                    DropdownMenuItem(text = { Text("Choose icon…") }, onClick = { close(); pickIcon() })
                    DropdownMenuItem(text = { Text("Reset to site") }, onClick = { close(); c.useSiteDetails(e) })
                    DropdownMenuItem(text = { Text("Read the site again") }, onClick = { close(); c.readSiteAgain(e) })
                },
                bottom = if (live) ({
                    Button(enabled = !c.busy && dirty && e.label.isNotBlank(), modifier = Modifier.fillMaxWidth().padding(16.dp), onClick = save) { Text("Save") }
                }) else null,
            ) {
                if (c.message.isNotEmpty()) Text(c.message, style = MaterialTheme.typography.bodyMedium)
                IconAndName(
                    e.preview, e.label, { e.label = it; e.reset -= Field.LABEL }, onIconClick = { page = SettingsPage.ICON },
                    onLabelReset = if (e.labelIsOwn) ({ c.resetLabel(e) }) else null,
                    onIconReset = if (e.iconIsOwn) ({ c.resetIcon(e) }) else null,
                )
                OutlinedTextField(
                    value = e.startUrl, onValueChange = { e.startUrl = it }, label = { Text("Address") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = if (live && origin(e.startUrl.trim()) != origin(r.startUrl)) {
                        { Text("Another site: you will be asked to confirm.") }
                    } else null,
                )
                IconRow(e.preview) { page = SettingsPage.ICON }
            }
            if (confirmOrigin) {
                AlertDialog(
                    onDismissRequest = { confirmOrigin = false },
                    title = { Text("Another site?") },
                    text = {
                        Text(
                            "The app keeps its data and sign-ins, but they belong to the old site. On the new one:\n\n" +
                                "• \"Open links in this app\" must be turned on again (Android allows it per site).\n" +
                                "• You sign in again.\n" +
                                "• Sites ask again for permissions, and certificates you trusted are asked about again.",
                        )
                    },
                    confirmButton = { TextButton(onClick = { confirmOrigin = false; c.saveEdit() }) { Text("Change") } },
                    dismissButton = { TextButton(onClick = { confirmOrigin = false }) { Text("Cancel") } },
                )
            }
            if (confirmLeave) {
                AlertDialog(
                    // Outside or Back: stay on the page, nothing lost.
                    onDismissRequest = { confirmLeave = false },
                    title = { Text("Discard changes?") },
                    text = { Text("The changes on this page were not saved.") },
                    confirmButton = { TextButton(onClick = { confirmLeave = false; c.discardDetails(e); page = SettingsPage.MAIN }) { Text("Discard") } },
                    dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } },
                )
            }
        }
        SettingsPage.MAIN -> {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TopBar(if (e.isNewCopy) "New copy" else "Settings", onBack = onBack)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        AppIcon(e.preview, 56)
                        Column(Modifier.weight(1f)) {
                            Text(if (e.isNewCopy) e.label else r.label, style = MaterialTheme.typography.titleLarge)
                            Text(android.net.Uri.parse(r.startUrl).host.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (c.message.isNotEmpty()) Text(c.message, style = MaterialTheme.typography.bodyMedium)
                    if (installed && !SettingVersions.supported(r.notesSeen, "theme")) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("This app was made with an older Wrappli. Update it to change its settings here.", style = MaterialTheme.typography.bodyMedium)
                                Button(enabled = !c.busy, onClick = { c.reinstall(r) }) { Text("Update the app") }
                            }
                        }
                    }
                    for (p in listOf(SettingsPage.DETAILS, SettingsPage.BEHAVIOR, SettingsPage.LOOK, SettingsPage.MEDIA, SettingsPage.NOTIFICATIONS, SettingsPage.PRIVACY, SettingsPage.OPEN_LINKS, SettingsPage.ADVANCED)) {
                        NavRow(p.title, summary(p, e)) { page = p }
                    }
                    if (installed) {
                        SectionLabel("On this phone")
                        if (c.homeScreenSupported) {
                            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { c.addToHomeScreen(r) }) { Text("Add to home screen") }
                        }
                        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { c.openLinkSettings(r.packageName) }) { Text("Open links in this app") }
                    }
                }
                if (e.isNewCopy) {
                    Button(
                        enabled = !c.busy && e.label.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        onClick = { c.saveEdit() },
                    ) { Text("Create copy") }
                }
            }
        }
        else -> {
            val p = page
            var newHttp by remember { mutableStateOf<String?>(null) }
            newHttp?.let { v ->
                AlertDialog(
                    onDismissRequest = { newHttp = null },
                    title = { Text("Install the app again?") },
                    text = { Text("This is part of the app itself: changing it installs the app again, which keeps its data and sign-ins, and the app opens again.") },
                    confirmButton = { TextButton(onClick = { newHttp = null; e.plainHttp = v; c.saveEdit() }) { Text("Change") } },
                    dismissButton = { TextButton(onClick = { newHttp = null }) { Text("Cancel") } },
                )
            }
            SettingsFrame(p.title, onBack = { page = SettingsPage.MAIN }) {
                SettingsGroup(
                    p, e, gate, forNewApp = !live, host = android.net.Uri.parse(e.startUrl).host, changed = changed,
                    color = {
                        val siteColors = listOfNotNull(e.site.themeColor, e.site.backgroundColor, e.siteBackground)
                        val logo = remember(e.iconPng) { e.iconPng?.let(Icons::logoColors).orEmpty() }
                        Gated(gate, "themeColor", "App color") {
                            ColorField("App color", e.themeHex.ifEmpty { e.siteBackground?.let(CssColor::toHex).orEmpty() }, { e.themeHex = it; e.reset -= Field.COLOR; changed("themeColor") }, siteColors, logoColors = logo,
                                onReset = if (e.colorIsOwn) ({ c.resetColor(e); changed("themeColor") }) else null)
                        }
                    },
                    appId = if (e.isNewCopy) null else r.packageName,
                    onPlainHttp = if (live) ({ v -> if (v != e.plainHttp) newHttp = v }) else null,
                )
                if (installed && p == SettingsPage.NOTIFICATIONS && "notifications" !in e.blockedPermissions) {
                    NotificationsStatus(r, gate)
                }
                if (installed && (p == SettingsPage.LOOK || p == SettingsPage.PRIVACY)) {
                    Gated(gate, SettingVersions.SITE_DATA, if (p == SettingsPage.LOOK) "Text size and zoom" else "Per-site permission decisions, trusted certificates") {
                        AppDataSection(p, r.packageName)
                    }
                }
            }
        }
    }
}

/** The app's Android ID (package name), with a copy button: password managers match apps by it. */
@Composable
private fun AppIdRow(id: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("App ID", style = MaterialTheme.typography.bodyLarge)
            Text(id, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("App ID", id))
            // Android 13 and later show their own note when something is copied.
            if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, "Copied", android.widget.Toast.LENGTH_SHORT).show()
        }) { Text("Copy") }
    }
}

/**
 * Reading a new site: a spinner, and for a step whose longest wait is known (a site's browser
 * check), a bar that fills up to it.
 */
@Composable
private fun ReadingProgress(d: Draft) {
    val step = d.step
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp))
            Text("Reading ${d.inputUrl}…")
        }
        val max = step?.maxMs
        if (step != null && max != null) {
            var now by remember(step) { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(step) { while (true) { kotlinx.coroutines.delay(100); now = System.currentTimeMillis() } }
            val elapsed = (now - d.stepSince).coerceIn(0, max)
            Text(step.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            androidx.compose.material3.LinearProgressIndicator(progress = { elapsed.toFloat() / max }, modifier = Modifier.fillMaxWidth())
            Text("At most ${(max - elapsed + 999) / 1000} s more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Back arrow, title, and an optional ⋮ menu whose items get a function that closes it. */
@Composable
internal fun TopBar(title: String, onBack: () -> Unit, menu: (@Composable (close: () -> Unit) -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(UiIcons.Back, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (menu != null) {
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }) { Icon(UiIcons.More, contentDescription = "More options") }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
            }
        }
    }
}

@Composable
private fun IconAndName(
    preview: android.graphics.Bitmap?, label: String, onLabel: (String) -> Unit, onIconClick: (() -> Unit)?,
    onLabelReset: (() -> Unit)? = null, onIconReset: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box {
            Box(if (onIconClick != null) Modifier.clip(CircleShape).clickable(onClick = onIconClick) else Modifier) {
                AppIcon(preview, 64)
            }
            // A small badge on the icon's corner: back to the site's icon.
            if (onIconReset != null) {
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 6.dp).size(28.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer).clickable(onClick = onIconReset),
                    contentAlignment = Alignment.Center,
                ) { Icon(UiIcons.Undo, contentDescription = "Back to the site's icon", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer) }
            }
        }
        OutlinedTextField(
            value = label, onValueChange = onLabel, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1f),
            trailingIcon = onLabelReset?.let { reset -> { IconButton(onClick = reset) { Icon(UiIcons.Undo, contentDescription = "Back to the site's name") } } },
        )
    }
}

/** The form's line for the icon: opens [IconScreen]. */
@Composable
private fun IconRow(preview: android.graphics.Bitmap?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(preview, 40)
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Icon", style = MaterialTheme.typography.bodyLarge)
            Text("Image, background, size and shape", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(UiIcons.Next, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Everything about the app's icon, on its own screen, with a large preview that follows each change. */
@Composable
private fun IconScreen(
    preview: android.graphics.Bitmap?, onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    controls: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Icon", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) { AppIcon(preview, 120) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), content = actions)
            controls()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun SwitchRow(label: String, supporting: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Room between the words and the switch.
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * Size of the picture inside the launcher icon, 50% to 250%. For logos drawn small inside a wide
 * margin of their own. The preview follows the slider; ↺ goes back to 100%.
 */
/** The icon prepared for the color picker; follows the form's icon, shape and size. */
@Composable
private fun iconOnColor(png: ByteArray?, maskable: Boolean, shape: String, scale: Float, automatic: Int?, cutout: String = IconCutout.UNSET, tint: Int? = null, tintMode: String = IconTintMode.FILL): IconOnColor? {
    val layers by produceState<Icons.PickerLayers?>(null, png, maskable, shape, scale, cutout, tint, tintMode) {
        value = png?.let { withContext(Dispatchers.Default) { Icons.pickerLayers(it, maskable, shape, scale, cutout = cutout, tint = tint, tintMode = tintMode) } }
    }
    val l = layers ?: return null
    return remember(l, automatic) { IconOnColor(l.plate.asImageBitmap(), l.image.asImageBitmap(), automatic ?: Icons.DEFAULT_BACKGROUND) }
}

@Composable
private fun IconSizeSlider(value: Float, onChange: (Float) -> Unit, onPreview: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Icon size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("${Math.round(value * 100)}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (Math.round(value * 100) != 100) {
                IconButton(onClick = { onChange(1f); onPreview() }) { Icon(UiIcons.Undo, contentDescription = "Back to 100%", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Slider(
            value = value, valueRange = Icons.MIN_SCALE..Icons.MAX_SCALE, steps = 39,
            onValueChange = { onChange(it); onPreview() }, onValueChangeFinished = onPreview,
        )
    }
}

/** Wrappli's look: like the phone, light or dark. */
@Composable
private fun ThemeDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Theme") },
        text = {
            Column {
                for ((v, label) in listOf(ThemeSetting.SYSTEM to "Like the phone", ThemeSetting.LIGHT to "Light", ThemeSetting.DARK to "Dark")) {
                    Row(
                        Modifier.fillMaxWidth().clickable { ThemeSetting.set(context, v); onDismiss() }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = ThemeSetting.value == v, onClick = { ThemeSetting.set(context, v); onDismiss() })
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Other kinds of links the app opens (`tg:`, `web+music:`…): each goes to an address on the site,
 * with `%s` where the link goes. Filled from the site's manifest; the user can add and remove.
 */
@Composable
private fun LinkTypes(list: List<LinkHandler>, host: String?, patterns: List<net.wzmn.wrappli.webmanifest.LinkPattern>, onChange: (List<LinkHandler>) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    SectionLabel("Deep links")
    Text(
        "Links of the site's own kind, not web addresses. Tapped anywhere on the phone, they open in this app.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // Learned from the pages of addresses added above, kept by Wrappli.
    for (p in patterns) {
        Column {
            Text("${p.scheme}:", style = MaterialTheme.typography.bodyLarge)
            Text("Learned from ${p.host}: opens its page", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    for (h in list) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text("${h.scheme}:", style = MaterialTheme.typography.bodyLarge)
                Text(h.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { onChange(list - h) }) { Icon(UiIcons.Delete, contentDescription = "Remove ${h.scheme}:") }
        }
    }
    if (list.size < LinkHandler.MAX) {
        OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { adding = true }) {
            Icon(UiIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add a deep link")
        }
    }
    if (adding) {
        var scheme by remember { mutableStateOf("") }
        var url by remember { mutableStateOf(host?.let { "https://$it/?link=%s" }.orEmpty()) }
        val s = scheme.trim().lowercase().removeSuffix(":").removeSuffix("//").removeSuffix(":")
        val origin = host?.let { "https://${it.lowercase()}" }
        val ok = LinkHandler.validScheme(s) && list.none { it.scheme == s } && LinkHandler.validUrl(url.trim(), origin)
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add a deep link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(scheme, { scheme = it }, label = { Text("Links that start with, e.g. tg") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(url, { url = it }, label = { Text("Open them at this address") }, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text("%s stands for the link that was tapped.") })
                }
            },
            confirmButton = { TextButton(enabled = ok, onClick = { onChange(list + LinkHandler(s, url.trim())); adding = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }
}

/** One line for "Link handling": how many addresses. */
private fun openingLinksSummary(s: AppSettingsState): String {
    val n = 1 + s.extraHosts.size
    return (if (n == 1) "This site's address" else "$n addresses") + (if (s.linkHandlers.isNotEmpty()) " · deep links" else "")
}

/** Whether Android opens an address's links in the app (on or off in its settings), or the app lacks it yet. */
@Composable
private fun LinkStateText(state: LinkApproval.State?) {
    val text = when (state) {
        LinkApproval.State.ON -> "On: opens in this app"
        LinkApproval.State.OFF -> "Off: opens in the browser"
        LinkApproval.State.NOT_IN_APP -> "Comes with the app's next update"
        null -> return
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (state == LinkApproval.State.ON) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Which links open in this app: the site's own address, its other addresses (t.me for Telegram:
 * found in the site's own code and confirmed by their own file) and app links (tg:…). Each
 * address shows whether it is on in Android ([states], null when unknown), where the user turns
 * it on or off: Wrappli has no switch of its own for it.
 */
@Composable
private fun OpeningLinks(
    s: AppSettingsState, host: String?, states: Map<String, LinkApproval.State>?,
    patterns: List<net.wzmn.wrappli.webmanifest.LinkPattern>, onChange: () -> Unit,
) {
    SectionLabel("Addresses")
    Text(
        "Links to these addresses can open in this app. Besides the site's own, Wrappli finds its other addresses by itself: each says, in a file of its own, that it belongs to the same app. Turn each on or off in Android's settings.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    for (h in listOfNotNull(host) + s.extraHosts) {
        Column {
            Text(h, style = MaterialTheme.typography.bodyLarge)
            LinkStateText(LinkApproval.of(states, h))
        }
    }
    LinkTypes(s.linkHandlers, host, patterns) { s.linkHandlers = it; onChange() }
}

/** The site sees a computer: for sites that hide features from phones. */
@Composable
private fun DesktopSwitch(value: Boolean, onChange: (Boolean) -> Unit) =
    SwitchRow("Desktop site", "The site sees a computer, not a phone", value, onChange)

/** The app's own light or dark look; sites with a dark design follow it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppThemeChoice(value: String, onChange: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Theme", style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((v, label) in listOf("system" to "Like the phone", "light" to "Light", "dark" to "Dark")) {
                FilterChip(selected = value == v, onClick = { onChange(v) }, label = { Text(label) })
            }
        }
    }
}

/**
 * How the app presents itself to sites (its user agent): as Chrome (the default), as Android's
 * WebView does by itself, or a string of the user's own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UserAgentChoice(mode: String, custom: String, onMode: (String) -> Unit, onCustom: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("User agent", style = MaterialTheme.typography.bodyLarge)
        Text(
            when (mode) {
                UserAgents.MODE_WEBVIEW -> "Android WebView's own, unchanged. Some sites then give a simpler version, or send links to their Android app."
                UserAgents.MODE_CUSTOM -> "Sent exactly as you write it."
                else -> "Chrome on Android, with the phone's WebView version. Recommended."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((v, label) in listOf(UserAgents.MODE_CHROME to "Chrome", UserAgents.MODE_WEBVIEW to "Android WebView", UserAgents.MODE_CUSTOM to "Custom")) {
                FilterChip(selected = mode == v, onClick = { onMode(v) }, label = { Text(label) })
            }
        }
        if (mode == UserAgents.MODE_CUSTOM) {
            OutlinedTextField(custom, onCustom, label = { Text("User agent") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
        }
    }
}

/**
 * Unencrypted (plain http) connections from the app's pages: blocked, to the local network only
 * (a media server at home), or anywhere.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlainHttpChoice(value: String, onChange: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Unencrypted connections (http)", style = MaterialTheme.typography.bodyLarge)
        Text(
            when (value) {
                PlainHttp.LOCAL -> "Allowed to addresses on the local network, like a media server at home. Blocked elsewhere."
                PlainHttp.ALL -> "Allowed everywhere. Anyone on the way can read or change them."
                else -> "Blocked."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((v, label) in listOf(PlainHttp.OFF to "Blocked", PlainHttp.LOCAL to "Local network only", PlainHttp.ALL to "Allowed")) {
                FilterChip(selected = value == v, onClick = { onChange(v) }, label = { Text(label) })
            }
        }
    }
}

/** Background shape of the launcher icon: the launcher's own, a circle, or a rounded square. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconCutoutChoice(value: String, backgroundChosen: Boolean, onChange: (String) -> Unit) {
    val now = IconCutout.effective(value, backgroundChosen)
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Icon image background removal", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Clears the background drawn inside the image, so the icon background shows. Where to look for its color:",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((m, label) in listOf(
                IconCutout.NONE to "Off", IconCutout.AUTO to "Automatic",
                IconCutout.EDGES to "All the edges", IconCutout.SIDES to "Middle of the sides",
            )) {
                FilterChip(selected = now == m, onClick = { onChange(m) }, label = { Text(label) })
            }
        }
    }
}

/**
 * "Icon image color overlay": a color blended into the image (after background removal). How it
 * blends is chosen in the color picker itself, with the icon as it comes out.
 */
@Composable
private fun IconTintField(hex: String, mode: String, logo: List<Int>, imageColors: List<Int>, preview: @Composable (Int?, String) -> IconOnColor?, onMode: (String) -> Unit, onChange: (String) -> Unit) {
    val modes = listOf(
        IconTintMode.FILL to ("Whole image" to "The image in the color, its shape kept."),
        IconTintMode.NOT_LIGHTEST to ("All but the lightest" to "Everything takes the color except the image's lightest color."),
        IconTintMode.NOT_DARKEST to ("All but the darkest" to "Everything takes the color except the image's darkest color."),
        IconTintMode.KEEP to ("All but one color" to "Everything takes the color except exactly the one color you pick below."),
        IconTintMode.MULTIPLY to ("Light parts" to "Light parts take the color, dark ones stay (Multiply)."),
        IconTintMode.SCREEN to ("Dark parts" to "Dark parts take the color, light ones stay (Screen)."),
        IconTintMode.OVERLAY to ("Overlay" to "The color mixed in, light and dark kept (Overlay)."),
        IconTintMode.COLOR to ("Color only" to "The color's hue, the image's own shading (Color)."),
    )
    ColorField(
        "Icon image color overlay", hex, onChange, suggestions = listOf(0xffffffff.toInt(), 0xff000000.toInt()), allowNone = true, logoColors = logo,
        onReset = if (hex.isNotEmpty()) ({ onChange("") }) else null,
        blend = BlendChoice(modes, mode.ifEmpty { IconTintMode.FILL }, onMode, preview, keepColors = imageColors),
    )
    Text(
        if (hex.isEmpty()) "Off: the image keeps its own colors."
        else "How it blends: " + (modes.firstOrNull { it.first == IconTintMode.base(mode) } ?: modes.first()).second.first +
            (IconTintMode.kept(mode)?.let { " (" + CssColor.toHex(it) + ")" } ?: ""),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun IconShapeChoice(value: String, onChange: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Icon shape", style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((shape, label) in listOf(IconShape.FULL to "Launcher's", IconShape.CIRCLE to "Circle", IconShape.ROUNDED to "Rounded square")) {
                FilterChip(selected = value == shape, onClick = { onChange(shape) }, label = { Text(label) })
            }
        }
    }
}

/**
 * An app card being dragged on the main screen (long press, then move): it follows the finger,
 * and passing over the middle of a neighbour swaps the two.
 */
private class AppDrag {
    var key by mutableStateOf<String?>(null)
    var offset by mutableFloatStateOf(0f)

    fun by(dy: Float, list: LazyListState, c: ManagerController) {
        offset += dy
        val k = key ?: return
        val items = list.layoutInfo.visibleItemsInfo
        val me = items.firstOrNull { it.key == k } ?: return
        val middle = me.offset + offset + me.size / 2f
        // Near the top or bottom edge the list scrolls along (cards fill it, so it cannot be
        // scrolled by hand while reordering).
        val edge = me.size / 2f
        val info = list.layoutInfo
        val scroll = when {
            middle > info.viewportEndOffset - edge -> dy.coerceAtLeast(0f) + 8f
            middle < info.viewportStartOffset + edge -> dy.coerceAtMost(0f) - 8f
            else -> 0f
        }
        if (scroll != 0f) offset += list.dispatchRawDelta(scroll)
        val target = items.firstOrNull { it.key != k && it.key is String && c.apps.any { a -> a.record.packageName == it.key } &&
            middle > it.offset && middle < it.offset + it.size } ?: return
        val from = c.apps.indexOfFirst { it.record.packageName == k }
        val to = c.apps.indexOfFirst { it.record.packageName == target.key }
        if (from < 0 || to < 0) return
        // The card is now laid out at the target's place: keep it under the finger.
        offset += me.offset - target.offset
        c.moveApp(from, to)
    }
}
