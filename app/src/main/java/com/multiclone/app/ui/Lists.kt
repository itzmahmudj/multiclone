package com.multiclone.app.ui

import com.multiclone.app.R
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.multiclone.app.data.ListAccess
import com.multiclone.app.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun Counter(value: Int) {
    Tech(value.toString().padStart(2, '0'), Frost, 13, Modifier.matte(9)
        .padding(horizontal = 9.dp, vertical = 4.dp))
}

@Composable
fun Apps(s: Screen, vm: MultiViewModel, list: LazyListState, choose: (SourceApp) -> Unit) {
    if (s.listAccess != ListAccess.Available) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            Title(tr(R.string.apps))
            val reason = when (s.listAccess) {
                ListAccess.Request -> R.string.list_reason
                ListAccess.Settings -> R.string.list_instructions
                else -> R.string.list_restricted
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp).panel().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Mark(Glyph.Grid, Cyan, 28.dp)
                Title(tr(R.string.list_title), size = 21, lines = 5)
                Note(tr(reason))
                val request = s.listAccess == ListAccess.Request
                Action(tr(if (request) R.string.list_allow else R.string.list_settings),
                    if (request) Glyph.Key else Glyph.Settings, onClick = vm::openListAccess)
                if (!request) Action(tr(R.string.list_retry), Glyph.Refresh, primary = false, onClick = vm::refresh)
            }
        }
        return
    }
    var result by remember { mutableStateOf(s.apps) }
    LaunchedEffect(s.query, s.apps) {
        val phrase = s.query.trim()
        result = if (phrase.isEmpty()) s.apps else withContext(Dispatchers.Default) {
            s.apps.filter { it.name.contains(phrase, true) || it.pkg.contains(phrase, true) }
        }
    }
    LaunchedEffect(s.query, s.system) {
        if (s.query.isNotEmpty() || list.firstVisibleItemIndex >= result.size) list.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
            Title(tr(R.string.apps), Modifier.weight(1f, fill = false))
            Counter(result.size)
        }
        Spacer(Modifier.height(15.dp))
        Input(s.query, tr(R.string.search), Modifier.fillMaxWidth(), search = true, change = vm::query)
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to tr(R.string.user_apps), true to tr(R.string.all_apps)).forEach { (system, title) ->
                val selected = s.system == system
                Box(Modifier.weight(1f).press { if (!selected) vm.toggleSystem() }
                    .panel(13, if (selected) Cyan.copy(.11f) else Slate.copy(.7f),
                        if (selected) Cyan.copy(.38f) else Edge)
                    .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center) {
                    Text(title, fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                        color = if (selected) Cyan else Muted, lineHeight = 16.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (s.scanning && result.isEmpty()) item {
                Tech(tr(R.string.scanning), Cyan, 13, Modifier.padding(12.dp))
            } else if (result.isEmpty()) item {
                EmptyPane(Glyph.Search, if (s.query.isNotEmpty()) tr(R.string.no_results) else tr(R.string.empty),
                    if (s.query.isNotEmpty()) tr(R.string.check_name)
                    else tr(R.string.show_all))
            }
            items(result, key = { it.pkg }) { app ->
                val contact = remember { Contact() }
                Row(Modifier.fillMaxWidth().press(card = true, contact = contact) { choose(app) }.panel(19, relief = Relief.Flat).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    AppImage(app, app.pkg, modifier = Modifier.parallax(contact))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(app.name, fontFamily = Sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                            color = Frost, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Tech(app.pkg)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Tech(tr(R.string.version,app.version), Lilac, 11, Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(6.dp))
                            Tech(tr(R.string.size_dot, sizeText(app.bytes)), Frost)
                            if (app.parts > 1) Spacer(Modifier.width(6.dp))
                            if (app.parts > 1) Tech(tr(R.string.parts_dot, app.parts), Cyan, 10)
                        }
                    }
                    Mark(Glyph.Right, Muted, 17.dp)
                }
            }
        }
    }
}

data class CloneActions(
    val install: (Clone) -> Unit,
    val launch: (Clone) -> Unit,
    val export: (Clone) -> Unit,
    val folder: () -> Unit,
    val usage: () -> Unit,
    val security: () -> Unit,
    val share: (com.multiclone.app.data.Backup) -> Unit,
    val notifications: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Workspace(s: Screen, vm: MultiViewModel, list: LazyListState, actions: CloneActions) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Title(tr(R.string.workspace), Modifier.weight(1f, fill = false))
            Counter(s.clones.size)
        }
        Tech(tr(R.string.workspace_hint, s.clones.count { it.installed },sizeText(s.clones.sumOf { it.bytes })),
            Muted, 12, Modifier.padding(top = 8.dp, bottom = 9.dp), lines = 3)
        LazyColumn(Modifier.fillMaxSize(), list, verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 9.dp,bottom = 12.dp)) {
            if (s.updates.isNotEmpty()) item("updates") { UpdateBanner(s,vm) }
            if (s.clones.isEmpty()) item {
                EmptyPane(Glyph.Layers, tr(R.string.no_clones),
                    tr(R.string.no_clones_d),
                    tr(R.string.choose)) { vm.page(Page.Apps) }
            }
            items(s.clones, key = { it.pkg }) { clone ->
                val contact = remember { Contact() }
                Column(Modifier.fillMaxWidth().press(card = true, contact = contact) { vm.show(Panel.Manage(clone)) }.panel().padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        key(clone.revision?.lastUpdateTimestamp) {
                            AppImage(pkg = clone.pkg, edge = 50.dp, modifier = Modifier.parallax(contact))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Title(clone.title, size = 17, lines = 1)
                            Tech(clone.original)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val color = if (clone.installed) Cyan else Lilac
                                Box(Modifier.size(6.dp).background(color, CircleShape))
                                Spacer(Modifier.width(6.dp))
                                Tech(tr(if (clone.installed) R.string.installed else R.string.ready), color)
                                Spacer(Modifier.width(6.dp))
                                Tech(tr(R.string.size_dot, sizeText(clone.bytes)))
                            }
                        }
                        Tool(Glyph.More, tr(R.string.manage)) { vm.show(Panel.Manage(clone)) }
                    }
                    s.updates[clone.pkg]?.let { hint ->
                        Versions(hint)
                        Action(tr(R.string.update),Glyph.Refresh) { vm.safety(clone) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Action(if (clone.installed) tr(R.string.open) else tr(R.string.install),
                            if (clone.installed) Glyph.Play else Glyph.Download,
                            Modifier.weight(1f), primary = false, enabled = s.busy == null, tint = Cyan) {
                            if (clone.installed) actions.launch(clone) else actions.install(clone)
                        }
                        Tool(Glyph.Export, tr(R.string.export,clone.extension.uppercase()), Lilac,
                            modifier = Modifier.size(54.dp)) { if (s.busy == null) actions.export(clone) }
                    }
                }
            }
        }
    }
}
