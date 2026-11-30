package net.wzmn.wrappli.manager

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

/** Ad and tracker blocking for all apps: the switch, the lists (RethinkDNS's), and page rules. */
@Composable
internal fun AdBlockScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { AdBlock.load(ctx) }
    val s by AdBlock.state.collectAsState()
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) { ListChoice(s) { choosing = false }; return }
    BackHandler(onBack = onBack)
    val uri = LocalUriHandler.current

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Ad blocking", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(UiIcons.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text("Block ads and trackers", style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                !s.enabled -> "Off. In all apps."
                                s.updatedAt == 0L -> "On, once the lists are downloaded"
                                else -> "On, in all apps"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = s.enabled, onCheckedChange = { AdBlock.setEnabled(ctx, it) })
                }
            }

            s.busy?.let { busy ->
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(busy, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            s.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

            SectionLabel("Lists")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        when (val n = s.chosen.size) {
                            0 -> "RethinkDNS's recommended lists"
                            1 -> "1 list from RethinkDNS"
                            else -> "$n lists from RethinkDNS"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (s.updatedAt > 0) "%,d addresses · updated %s".format(s.domains, ago(s.updatedAt)) else "Not downloaded yet",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val names = s.chosen.ifEmpty { s.catalog.filter { "recommended" in it.packs }.map { it.name }.toSet() }.sorted()
                    if (names.isNotEmpty()) Text(names.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                    if (s.stale && s.updatedAt > 0) Text("Your choice changed: tap Update now to use it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = s.busy == null, onClick = { choosing = true }) { Text("Choose lists…") }
                        Button(enabled = s.busy == null, onClick = { AdBlock.update(ctx) }) { Text("Update now") }
                    }
                }
            }

            Text(
                "The lists are the ones RethinkDNS offers: Wrappli reads RethinkDNS's public catalog and downloads each list from its authors. " +
                    "EasyList's page rules come along (with its list for your phone's language): they hide the empty boxes blocked ads leave, and ads the site serves itself. " +
                    "It does so only when you turn this on, choose lists or tap Update now, never on its own, so update now and then. " +
                    "Apps take a change the next time they open. If a site does not work right, turn blocking off for it in that app's menu.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            TextButton(onClick = { uri.openUri(AdBlock.CATALOG_PAGE) }, modifier = Modifier.padding(bottom = 24.dp)) { Text("RethinkDNS's catalog") }
        }
    }
}

private enum class Preset(val label: String, val packs: Set<String>) {
    RECOMMENDED("Recommended", setOf("recommended")),
    LIGHT("Light", setOf("liteprivacy")),
    AGGRESSIVE("Aggressive", setOf("liteprivacy", "aggressiveprivacy")),
    EXTREME("Extreme", setOf("liteprivacy", "aggressiveprivacy", "extremeprivacy")),
}

private val GROUPS = listOf("Privacy" to "Privacy", "Security" to "Security", "ParentalControl" to "Parental control")

/** RethinkDNS's catalog, by group, with its ready-made choices; the choice is kept on "Use". */
@Composable
private fun ListChoice(s: AdBlock.State, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (s.catalog.isEmpty()) AdBlock.fetchCatalog(ctx) }
    val recommended = remember(s.catalog) { s.catalog.filter { "recommended" in it.packs }.map { it.name }.toSet() }
    var picked by remember(s.catalog) { mutableStateOf(s.chosen.ifEmpty { recommended }) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(s.catalog, query) {
        val q = query.trim().lowercase()
        s.catalog.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.project.lowercase().contains(q) || it.packs.any { p -> p.contains(q) } }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar("Choose lists", onDone)
        if (s.catalog.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (s.busy != null) CircularProgressIndicator()
                Text(s.busy ?: s.error ?: "", style = MaterialTheme.typography.bodyMedium, color = if (s.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.busy == null) OutlinedButton(onClick = { AdBlock.fetchCatalog(ctx) }) { Text("Try again") }
            }
            return@Column
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text(
                    "RethinkDNS's ready-made choices, or pick lists one by one. More lists block more, and break more sites.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in Preset.entries) {
                        val set = s.catalog.filter { e -> e.packs.any { it in p.packs } }.map { it.name }.toSet()
                        FilterChip(selected = picked == set, onClick = { picked = set }, label = { Text("${p.label} (${set.size})") })
                    }
                }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search lists") })
            }
            for ((key, label) in GROUPS + listOf("" to "Other")) {
                val inGroup = shown.filter { if (key.isEmpty()) GROUPS.none { g -> g.first == it.group } else it.group == key }
                if (inGroup.isEmpty()) continue
                item(key = "h$key") {
                    val n = inGroup.count { it.name in picked }
                    SectionLabel(if (n > 0) "$label · $n chosen" else label)
                }
                items(inGroup, key = { it.name }) { e ->
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = if (e.name in picked) picked - e.name else picked + e.name }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = e.name in picked, onCheckedChange = { on -> picked = if (on) picked + e.name else picked - e.name })
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.bodyLarge)
                            val about = listOfNotNull(e.project.takeIf { it.isNotBlank() && !e.name.contains(it) }) + e.packs.map(::packLabel)
                            if (about.isNotEmpty()) Text(about.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Button(
            enabled = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            onClick = {
                AdBlock.setChosen(ctx, picked)
                if (s.enabled) AdBlock.update(ctx)
                onDone()
            },
        ) { Text(if (s.enabled) "Use ${picked.size} lists and download" else "Use ${picked.size} lists") }
    }
}

private fun packLabel(p: String) = when (p) {
    "liteprivacy" -> "light"
    "aggressiveprivacy" -> "aggressive"
    "extremeprivacy" -> "extreme"
    else -> p
}

private fun ago(t: Long) = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString().lowercase()
